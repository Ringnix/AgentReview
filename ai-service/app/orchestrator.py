"""编排器：预处理、并行调度、状态暂存。

职责边界（详细设计 §6.3）：Python 只负责多 Agent 并行调度 + 模型调用 + 产出原始结果。
不做融合、不写库、不回调——融合与落库全部在 Java 侧。
"""

from __future__ import annotations

import json
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from threading import Lock

from loguru import logger

from app.agents import AGENT_ORDER, AGENTS, USER_PROMPT_TEMPLATE, get_role
from app.config import Settings
from app.llm import LlmClient, LlmError, configured_client, read_issue_list
from app.models import AgentResult, FileInput, ReviewRequest, TaskStatus


class TaskStore:
    """任务状态与结果的内存存储。Java 通过轮询取走。

    已知限制：Python 进程重启会丢失运行中任务，由 Java 侧轮询超时兜底。
    """

    def __init__(self) -> None:
        self._tasks: dict[int, TaskStatus] = {}
        self._lock = Lock()

    def put(self, status: TaskStatus) -> None:
        with self._lock:
            self._tasks[status.task_id] = status

    def get(self, task_id: int) -> TaskStatus | None:
        with self._lock:
            return self._tasks.get(task_id)

    def remove(self, task_id: int) -> None:
        with self._lock:
            self._tasks.pop(task_id, None)

    def finish(self, status: TaskStatus) -> None:
        with self._lock:
            if status.task_id in self._tasks:
                self._tasks[status.task_id] = status

    def update_agent(self, task_id: int, result: AgentResult) -> None:
        with self._lock:
            status = self._tasks.get(task_id)
            if status is None:
                return
            for index, existing in enumerate(status.agents):
                if existing.agent_name == result.agent_name:
                    status.agents[index] = result
                    return
            status.agents.append(result)


def build_numbered_code(content: str, start: int, end: int) -> str:
    """生成带行号前缀的代码块。行号从 1 开始，与文件真实行号一致。"""
    lines = content.split("\n")
    selected = lines[start - 1: end]
    return "\n".join(f"{start + i} | {line}" for i, line in enumerate(selected))


def split_ranges(total_lines: int, max_chars: int, content: str) -> list[tuple[int, int]]:
    """按字符上限分块，块间保留 5 行重叠以保留上下文。"""
    if len(content) <= max_chars:
        return [(1, total_lines)]

    ranges: list[tuple[int, int]] = []
    start = 1
    while start <= total_lines:
        end = start
        size = 0
        while end <= total_lines and size < max_chars:
            size += len(content.split("\n")[end - 1]) + 1
            end += 1
        ranges.append((start, min(end - 1, total_lines)))
        if end > total_lines:
            break
        start = max(end - 5, start + 1)
    return ranges


class Orchestrator:
    """任务主流程。"""

    def __init__(self, settings: Settings, client: LlmClient, store: TaskStore) -> None:
        self._settings = settings
        self._client = client
        self._store = store

    def prepare(self, request: ReviewRequest) -> None:
        self._store.put(TaskStatus(task_id=request.task_id, stage="PENDING"))

    def run(self, request: ReviewRequest, prepared: bool = False) -> None:
        started = time.monotonic()
        # 已知 Agent 按固定顺序，未知 Agent 保留并标记为失败，不静默替换
        known = [name for name in AGENT_ORDER if name in request.agents]
        unknown = [name for name in request.agents if name not in AGENTS]
        agents = known + unknown
        if not agents:
            agents = list(AGENT_ORDER)

        initial = TaskStatus(
            task_id=request.task_id,
            stage="RUNNING",
            agents=[
                AgentResult(agent_name=name, status="PENDING")
                for name in agents
            ],
        )
        if not prepared:
            self.prepare(request)
        self._store.finish(initial)

        results: list[AgentResult] = []
        with ThreadPoolExecutor(max_workers=min(len(agents), 4)) as pool:
            futures = {
                pool.submit(self._run_agent, request, name): name
                for name in agents
            }
            for future in as_completed(futures):
                result = future.result()
                results.append(result)
                self._store.update_agent(request.task_id, result)

        duration = int((time.monotonic() - started) * 1000)
        failed = [r for r in results if r.status == "FAILED"]
        stage = "FAILED" if len(failed) == len(results) and results else "DONE"

        self._store.finish(TaskStatus(
            task_id=request.task_id,
            stage=stage,
            duration_ms=duration,
            error_code="ALL_AGENTS_FAILED" if stage == "FAILED" else None,
            error_message="全部 Agent 执行失败" if stage == "FAILED" else None,
            agents=sorted(results, key=lambda r: agents.index(r.agent_name)),
        ))

    def _run_agent(self, request: ReviewRequest, agent_name: str) -> AgentResult:
        role = get_role(agent_name)
        if role is None:
            return AgentResult(
                agent_name=agent_name,
                status="FAILED",
                attempt_count=1,
                error_code="UNKNOWN_AGENT",
                error_message=f"未知的 Agent：{agent_name}",
            )

        started = time.monotonic()
        issues: list = []
        prompt_tokens = 0
        completion_tokens = 0

        custom = None
        try:
            if request.review_model:
                api_key = request._api_key.get_secret_value() if request._api_key else None
                custom = configured_client(self._settings, request.review_model, api_key)
            client = custom or self._client
            for file in request.files:
                for start, end in split_ranges(
                        max(file.line_count, 1),
                        self._settings.max_input_chars,
                        file.content):
                    if self._store.get(request.task_id) is None:
                        return AgentResult(agent_name=agent_name, status="SKIPPED")
                    user_prompt = USER_PROMPT_TEMPLATE.format(
                        agent_scope=role.scope,
                        agent_category=role.category,
                        file_path=file.file_path,
                        line_count=file.line_count,
                        start_line=start,
                        end_line=end,
                        numbered_code=build_numbered_code(file.content, start, end),
                    )
                    content, pt, ct = client.chat(role.system_prompt, user_prompt)
                    if not content.strip():
                        raise LlmError("PARSE_EMPTY", "模型返回空内容")
                    issues.extend(read_issue_list(content))
                    prompt_tokens += pt or 0
                    completion_tokens += ct or 0

            duration = int((time.monotonic() - started) * 1000)
            return AgentResult(
                agent_name=agent_name,
                status="SUCCESS",
                attempt_count=1,
                duration_ms=duration,
                prompt_tokens=prompt_tokens,
                completion_tokens=completion_tokens,
                raw_result=json.dumps({"issues": issues}, ensure_ascii=False),
            )
        except LlmError as exc:
            duration = int((time.monotonic() - started) * 1000)
            logger.warning("Agent {} 模型调用失败：{} {}", agent_name, exc.code, exc.message)
            return AgentResult(
                agent_name=agent_name,
                status="FAILED",
                attempt_count=1,
                duration_ms=duration,
                error_code=exc.code,
                error_message=exc.message,
            )
        except Exception as exc:  # noqa: BLE001 - 单个 Agent 失败不影响其他
            duration = int((time.monotonic() - started) * 1000)
            logger.error("Agent {} 执行异常：{}", agent_name, type(exc).__name__)
            return AgentResult(
                agent_name=agent_name,
                status="FAILED",
                attempt_count=1,
                duration_ms=duration,
                error_code="AGENT_ERROR",
                error_message=type(exc).__name__,
            )
        finally:
            if custom:
                custom.close()
