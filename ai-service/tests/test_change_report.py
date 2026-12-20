import json

import pytest

from app.agents import CHANGE_AGENT_ORDER as AGENT_ORDER
from app.change_report import ChangePacket, ChangeReportJobs, summarize, verified_findings
from app.config import Settings
from app.errors import LlmError
from app.models import ReviewRequest
from app.orchestrator import Orchestrator, TaskStore


def test_existing_graph_runs_change_specialists_and_merges_grounded_findings():
    evidence = {"revision": "target", "commit": "abc", "path": "service.py", "line": 3, "text": "return 42"}
    packet = ChangePacket({
        "base": "def", "target": "abc", "changed_files": 1, "sampled_files": 1,
        "sampling_limited": False, "evidence": {"E1": evidence},
    }, {"E1": evidence})

    class FixtureModel:
        def chat(self, system, user):
            assert json.loads(user)["evidence"]["E1"] == evidence
            risk = "HIGH" if AGENT_ORDER[0] in system else "LOW"
            ids = ["E999"] if AGENT_ORDER[-1] in system else ["E1"]
            return json.dumps({"findings": [{
                "risk": risk, "title": "返回值变化", "reason": "调用方可能仍按旧值判断", "evidence_ids": ids,
            }]}), 0, 0

    store = TaskStore()
    orchestrator = Orchestrator(Settings(shared_secret="fixture", storage_root="fixture"), FixtureModel(), store)
    request = ReviewRequest(task_id=-1, files=[], agents=list(AGENT_ORDER))
    request._change_packet = packet
    report = summarize(packet, orchestrator.run_change(request))
    assert report["risk"] == "HIGH"
    assert report["findings"] == [{
        "risk": "HIGH", "title": "返回值变化", "reason": "调用方可能仍按旧值判断",
        "evidence": [evidence], "sources": list(AGENT_ORDER[:-1]),
    }]
    assert report["agents"][-1]["error"] == "INVALID_EVIDENCE"
    assert store.get(request.task_id) is None


def test_rejects_fabricated_evidence_and_limits_concurrent_jobs():
    with pytest.raises(LlmError, match="源码证据"):
        verified_findings(
            '{"findings":[{"risk":"HIGH","title":"t","reason":"r","evidence_ids":["fake"]}]}',
            ChangePacket({}, {}),
        )
    jobs = ChangeReportJobs()
    assert jobs.start(10, "first")
    assert jobs.get(10, "first") == {"status": "RUNNING"}
    assert jobs.get(11, "first") is None
    assert not jobs.start(10, "first")
    assert jobs.start(11, "second")
    assert not jobs.start(12, "third")
