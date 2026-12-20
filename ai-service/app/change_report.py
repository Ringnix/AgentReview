"""Build and verify evidence for the change report using immutable Git revisions."""

from dataclasses import dataclass
import json
from pathlib import Path
from threading import Lock

from loguru import logger
from pydantic import BaseModel, Field, ValidationError, field_validator
from typing import Literal

from app.agents import CHANGE_AGENT_ORDER
from app.errors import LlmError
from app.git_changes import change_snapshot, changed_lines, impact_snapshot
from app.models import ReviewRequest, TaskStatus
from app.output import decode_json

MAX_FILES = 8
LINES_PER_SIDE = 4
MAX_RUNNING = 2
MAX_JOBS = 32
RISK_ORDER = {"LOW": 1, "MEDIUM": 2, "HIGH": 3, "CRITICAL": 4}


@dataclass(frozen=True)
class ChangePacket:
    details: dict
    evidence: dict[str, dict]

    def prompt_json(self) -> str:
        return json.dumps(self.details, ensure_ascii=False)


class Finding(BaseModel):
    risk: Literal["LOW", "MEDIUM", "HIGH", "CRITICAL"]
    title: str = Field(min_length=1, max_length=160)
    reason: str = Field(min_length=1, max_length=800)
    evidence_ids: list[str] = Field(min_length=1, max_length=4)

    @field_validator("title", "reason")
    @classmethod
    def nonblank(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("blank finding")
        return value.strip()


def build_packet(repo: Path, base: str, target: str) -> ChangePacket:
    snapshot = change_snapshot(repo, base, target)
    changes = snapshot["changes"]
    if not changes or len(changes) > 500:
        raise ValueError("请选择有文件差异且变更不超过 500 个文件的提交")
    impact = impact_snapshot(repo, snapshot, 2, include_ranked_context=True)
    evidence = {}
    sampled_files = 0
    truncated = False
    for index, change in enumerate(changes[:MAX_FILES]):
        delta = changed_lines(repo, snapshot, index)
        truncated |= delta["truncated"]
        counts = {"base": 0, "target": 0}
        for line in delta["lines"]:
            if not line["text"].strip():
                continue
            removed = line["old_line"] is not None
            side = "base" if removed else "target"
            if counts[side] >= LINES_PER_SIDE or len(line["text"]) > 350:
                truncated = True
                continue
            counts[side] += 1
            evidence[f"E{len(evidence) + 1}"] = {
                "revision": side,
                "commit": snapshot[f"{side}_commit"],
                "path": change["old_path"] if removed else change["new_path"],
                "line": line["old_line"] if removed else line["new_line"],
                "text": line["text"],
                "symbol": line.get("symbol"),
            }
        if any(counts.values()):
            sampled_files += 1
    return ChangePacket({
        "base": snapshot["base_commit"],
        "target": snapshot["target_commit"],
        "changed_files": len(changes),
        "sampled_files": sampled_files,
        "sampling_limited": truncated or len(changes) > MAX_FILES or sampled_files < len(changes),
        "impact": [{
            "revision": side["revision"],
            "paths": side["candidates"][:8],
            "test_candidates": side["recommended_tests"][:8],
            "path_count": len(side["candidates"]),
            "test_count": len(side["recommended_tests"]),
        } for side in impact],
        "ranked_base_context": impact[0]["ranked_context"],
        "evidence": evidence,
    }, evidence)


def verified_findings(content: str, packet: ChangePacket) -> list[dict]:
    payload = decode_json(content)
    entries = payload.get("findings") if isinstance(payload, dict) else None
    if not isinstance(entries, list) or len(entries) > 3:
        raise LlmError("INVALID_SCHEMA", "风险结论格式无效")
    findings = []
    for entry in entries:
        try:
            finding = Finding.model_validate(entry)
        except ValidationError:
            continue
        if any(key not in packet.evidence for key in finding.evidence_ids):
            continue
        findings.append(finding.model_dump(exclude={"evidence_ids"}) | {
            "evidence": [packet.evidence[key] for key in dict.fromkeys(finding.evidence_ids)],
        })
    if entries and not findings:
        raise LlmError("INVALID_EVIDENCE", "风险结论没有通过源码证据校验")
    return findings


def summarize(packet: ChangePacket, status: TaskStatus) -> dict:
    grouped = {}
    agents = []
    for result in status.agents:
        agents.append({"name": result.agent_name, "status": result.status, "error": result.error_code})
        if result.status == "SUCCESS" and result.raw_result:
            for item in json.loads(result.raw_result)["findings"]:
                locations = tuple(sorted((e["commit"], e["path"], e["line"]) for e in item["evidence"]))
                key = (item["title"], locations)
                previous = grouped.get(key)
                sources = [result.agent_name] if previous is None else list(dict.fromkeys(
                    [*previous["sources"], result.agent_name]
                ))
                if previous is not None and RISK_ORDER[previous["risk"]] >= RISK_ORDER[item["risk"]]:
                    item = previous
                grouped[key] = item | {"sources": sources}
    findings = sorted(grouped.values(), key=lambda item: RISK_ORDER[item["risk"]], reverse=True)
    return {
        "base": packet.details["base"],
        "target": packet.details["target"],
        "changed_files": packet.details["changed_files"],
        "sampled_files": packet.details["sampled_files"],
        "sampling_limited": packet.details["sampling_limited"],
        "risk": findings[0]["risk"] if findings else "UNDETERMINED",
        "reason": "取通过证据校验的发现中的最高风险等级" if findings else "当前样本没有通过证据核验的风险发现",
        "agents": agents,
        "findings": findings,
    }


class ChangeReportJobs:
    """Bounded handoff of report results to the backend."""

    def __init__(self):
        self._lock = Lock()
        self._jobs: dict[str, tuple[int, dict]] = {}

    def start(self, owner: int, key: str) -> bool:
        with self._lock:
            if key in self._jobs or sum(job["status"] == "RUNNING" for _, job in self._jobs.values()) >= MAX_RUNNING:
                return False
            if len(self._jobs) >= MAX_JOBS:
                oldest = next(key for key, (_, job) in self._jobs.items() if job["status"] != "RUNNING")
                del self._jobs[oldest]
            self._jobs[key] = (owner, {"status": "RUNNING"})
            return True

    def get(self, owner: int, key: str) -> dict | None:
        with self._lock:
            entry = self._jobs.get(key)
            return entry[1] if entry and entry[0] == owner else None

    def run(self, key, owner, repo, base, target, model, api_key, orchestrator) -> None:
        outcome = {"status": "FAILED", "message": "报告生成失败，请核对提交范围和模型配置"}
        try:
            packet = build_packet(repo, base, target)
            if not packet.evidence:
                outcome["message"] = "选定范围没有可核验的文本变更"
            else:
                request = ReviewRequest(task_id=-int(key, 16), agents=list(CHANGE_AGENT_ORDER), files=[], review_model=model)
                request._api_key = api_key
                request._change_packet = packet
                outcome = {"status": "DONE", "report": summarize(packet, orchestrator.run_change(request))}
        except Exception as error:
            logger.warning("变更报告执行失败 error={}", type(error).__name__)
        finally:
            with self._lock:
                self._jobs[key] = (owner, outcome)
