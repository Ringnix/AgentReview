"""运行阶段 6 对照实验，输出原始预测供人工和固定标签核对。"""

import argparse
import json
import time
from datetime import datetime
from uuid import uuid4

import httpx

from app.agents import COMMON_CONSTRAINTS, REVIEW_PROMPT
from app.config import get_settings
from app.llm import LangChainLlmClient, LlmError
from app.orchestrator import build_numbered_code
from app.output import read_issue_batch


SAMPLES = {
    "ReviewSample.java": """package samples;

public final class ReviewSample {
    public int count(String[] values) {
        int total = 0;
        for (int i = 0; i <= values.length; i++) {
            total += values[i].length();
        }
        return total;
    }

    public String join(String[] values) {
        String result = "";
        for (String value : values) {
            result += value;
        }
        return result;
    }

    public boolean positive(int value) {
        if (value > 0) {
            return true;
        } else {
            return false;
        }
    }
}
""",
    "ControlSample.java": """package samples;

public final class ControlSample {
    public boolean positive(int value) {
        return value > 0;
    }
}
""",
}

LABELS = [
    {"file": "ReviewSample.java", "lines": [6, 7], "category": "BUG",
     "reason": "循环边界包含数组长度，必然访问越界下标（非空数组引用）。"},
    {"file": "ReviewSample.java", "lines": [14, 15], "category": "PERFORMANCE",
     "reason": "循环内反复拼接累积字符串，多次复制已有字符。"},
    {"file": "ReviewSample.java", "lines": [21, 24], "category": "QUALITY",
     "reason": "条件分支分别返回 true 和 false，可直接返回条件。"},
]


def request(client, method, path, **kwargs):
    response = client.request(method, f"/api{path}", **kwargs)
    response.raise_for_status()
    body = response.json()
    if body["code"]:
        raise RuntimeError(f"{method} {path}: {body['code']} {body['message']}")
    return body.get("data")


def full_system(client, project, submission, mode):
    start = time.monotonic()
    data = request(client, "POST", "/review-tasks", json={
        "projectId": project, "submissionId": submission, "reviewMode": mode,
    })
    task_id = data["taskId"]
    base = f"/review-tasks/{task_id}"
    while time.monotonic() - start < 180:
        task = request(client, "GET", base)
        if task["status"] in {"COMPLETED", "FAILED", "CANCELLED"}:
            break
        time.sleep(0.5)
    else:
        raise TimeoutError(f"task {task_id}")
    duration = round(time.monotonic() - start, 3)
    issues = request(client, "GET", base + "/issues", params={"pageSize": 100})["records"]
    report = request(client, "GET", f"/reports/{task_id}") if task["status"] == "COMPLETED" else None
    return {"task_id": task_id, "status": task["status"], "seconds": duration,
            "agents": task["agents"], "issues": issues, "report": report}


def cancel_retry_smoke(client, project, submission):
    task_id = request(client, "POST", "/review-tasks", json={
        "projectId": project, "submissionId": submission, "reviewMode": "AI",
    })["taskId"]
    path = f"/review-tasks/{task_id}"
    deadline = time.monotonic() + 180
    cancelled_agents = None
    while time.monotonic() < deadline:
        task = request(client, "GET", path)
        status = task["status"]
        if cancelled_agents is None and status == "REVIEWING":
            request(client, "POST", path + "/cancel")
            cancelled = request(client, "GET", path)
            assert cancelled["status"] == "CANCELLED"
            cancelled_agents = [agent["status"] for agent in cancelled["agents"]]
            request(client, "POST", path + "/retry")
        elif status == "COMPLETED" and cancelled_agents is not None:
            report = request(client, "GET", f"/reports/{task_id}")
            export = client.get(f"/api/reports/{task_id}/export", params={"format": "md"})
            export.raise_for_status()
            assert "text/markdown" in export.headers["content-type"]
            return {"task_id": task_id, "cancelled_agents": cancelled_agents,
                    "status_after_retry": status, "agents_after_retry": task["agents"],
                    "issue_count": report["statistics"]["total"], "markdown_exported": True}
        elif status in {"FAILED", "CANCELLED", "COMPLETED"}:
            raise RuntimeError(f"task {task_id}: unexpected status {status}")
        time.sleep(0.2)
    raise TimeoutError(f"task {task_id}")


def single_agent(model, filename, code):
    scope = "同时审查功能缺陷、安全、性能与代码质量"
    lines = len(code.split("\n"))
    system, user = REVIEW_PROMPT.format_messages(
        system_prompt=f"你是 Java 代码审查专家。{scope}。\n{COMMON_CONSTRAINTS}",
        agent_scope=scope, agent_category="BUG|SECURITY|PERFORMANCE|QUALITY",
        file_path=filename, line_count=lines, start_line=1, end_line=lines,
        numbered_code=build_numbered_code(code, 1, lines),
    )
    start = time.monotonic()
    try:
        output, input_tokens, output_tokens = model.chat(system.content, user.content)
        batch = read_issue_batch(output)
        if batch.rejected and not batch.issues:
            raise LlmError("INVALID_SCHEMA", "模型输出没有通过校验的问题条目")
        return {"status": "SUCCESS", "seconds": round(time.monotonic() - start, 3),
                "prompt_tokens": input_tokens, "completion_tokens": output_tokens,
                "issues": batch.issues, "rejected_issue_count": batch.rejected}
    except LlmError as exc:
        return {"status": "FAILED", "seconds": round(time.monotonic() - start, 3),
                "error": exc.code, "issues": []}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", default="http://127.0.0.1:8080")
    parser.add_argument("--output", required=True)
    parser.add_argument("--smoke-cancel-retry", action="store_true")
    args = parser.parse_args()
    settings = get_settings()
    if not settings.ai_mode_available:
        parser.error("需要配置 GLM_API_KEY")
    model = LangChainLlmClient(settings)
    summary = {
        "run_at": datetime.now().astimezone().isoformat(), "model": settings.glm_model,
        "temperature": settings.temperature, "max_tokens": settings.max_tokens,
        "labels": LABELS, "samples": {},
    }
    with httpx.Client(base_url=args.base_url) as client:
        credentials = {"username": f"exp{uuid4().hex[:14]}", "password": uuid4().hex[:20] + "Z!"}
        request(client, "POST", "/auth/register", json=credentials)
        login = request(client, "POST", "/auth/login", json=credentials)
        client.headers["Authorization"] = f"Bearer {login['token']}"
        project = request(client, "POST", "/projects", json={"name": "阶段 6 对照实验"})["id"]
        for filename, code in SAMPLES.items():
            submission = request(client, "POST", "/submissions/snippet", json={
                "projectId": project, "fileName": filename, "code": code,
            })["submissionId"]
            if args.smoke_cancel_retry:
                with open(args.output, "w", encoding="utf-8") as output:
                    json.dump(cancel_retry_smoke(client, project, submission), output, indent=2)
                return
            summary["samples"][filename] = {
                "RULE": full_system(client, project, submission, "RULE"),
                "MULTI": full_system(client, project, submission, "AI"),
                "SINGLE": single_agent(model, filename, code),
            }
            with open(args.output, "w", encoding="utf-8") as output:
                json.dump(summary, output, indent=2, ensure_ascii=False)


if __name__ == "__main__":
    main()
