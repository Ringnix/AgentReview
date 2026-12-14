"""编排器测试。使用 Mock 模型，不调用网络。"""

import json
from threading import Event, Thread

from app.config import Settings
from app.llm import MockLlmClient
from app.models import FileInput, ReviewRequest
from app.orchestrator import Orchestrator, TaskStore, build_numbered_code, split_ranges


def test_task_routes_to_its_selected_model(monkeypatch):
    from unittest.mock import Mock

    custom = Mock()
    custom.chat.return_value = ('{"issues":[]}', 2, 1)
    factory = Mock(return_value=custom)
    monkeypatch.setattr("app.orchestrator.configured_client", factory)
    settings, store = make_settings(), TaskStore()
    fallback = Mock()
    request = make_request()
    request.agents = ["BugAgent"]
    request.review_model = "DEEPSEEK:deepseek-flash"
    Orchestrator(settings, fallback, store).run(request)
    factory.assert_called_once_with(settings, request.review_model, None)
    fallback.chat.assert_not_called()
    custom.close.assert_called_once()
    assert store.get(request.task_id).agents[0].status == "SUCCESS"


def test_multiple_files_produce_one_json_document():
    store = TaskStore()
    model = MockLlmClient({"issues": [{"title": "sample"}]})
    orchestrator = Orchestrator(make_settings(), model, store)
    request = make_request()
    request.files.append(FileInput(file_id=2, file_path="B.java", content="class B {}", line_count=1))
    request.agents = ["BugAgent"]
    orchestrator.run(request)
    result = store.get(request.task_id).agents[0]
    assert json.loads(result.raw_result)["issues"] == [{"title": "sample"}, {"title": "sample"}]


def test_cancel_stops_later_chunks_and_prevents_result_from_reappearing():
    entered = Event()
    release = Event()
    calls = []

    class BlockingModel:
        def chat(self, system_prompt, user_prompt):
            calls.append(user_prompt)
            entered.set()
            assert release.wait(5)
            return '{"issues":[]}', 1, 1

    store = TaskStore()
    orchestrator = Orchestrator(make_settings(), BlockingModel(), store)
    request = make_request()
    request.files.append(FileInput(file_id=2, file_path="B.java", content="class B {}", line_count=1))
    request.agents = ["BugAgent"]
    worker = Thread(target=orchestrator.run, args=(request,))
    worker.start()
    try:
        assert entered.wait(5)
        store.remove(request.task_id)
    finally:
        release.set()
        worker.join(5)
    assert not worker.is_alive()
    assert len(calls) == 1
    assert store.get(request.task_id) is None


def make_settings() -> Settings:
    return Settings(
        shared_secret="s" * 32,
        storage_root="/tmp/storage",
        glm_api_key=None,
        max_input_chars=60000,
    )


def make_request(code: str = "public class A {}") -> ReviewRequest:
    return ReviewRequest(
        task_id=1,
        files=[FileInput(file_id=1, file_path="A.java", content=code,
                         line_count=len(code.split("\n")))],
        agents=["BugAgent", "SecurityAgent"],
    )


def test_numbered_code_should_prefix_line_numbers():
    code = "line1\nline2\nline3"

    result = build_numbered_code(code, 1, 3)

    assert result.startswith("1 | line1")
    assert "2 | line2" in result
    assert "3 | line3" in result


def test_numbered_code_should_respect_range():
    code = "a\nb\nc\nd"

    result = build_numbered_code(code, 2, 3)

    assert "2 | b" in result
    assert "3 | c" in result
    assert "1 | a" not in result


def test_split_ranges_should_return_single_range_for_small_file():
    assert split_ranges(10, 60000, "x" * 100) == [(1, 10)]


def test_split_ranges_should_split_large_content():
    content = "\n".join("x" * 200 for _ in range(100))

    ranges = split_ranges(100, 1000, content)

    assert len(ranges) > 1
    assert ranges[0][0] == 1
    assert ranges[-1][1] == 100


def test_run_should_complete_with_mock_client():
    store = TaskStore()
    orchestrator = Orchestrator(make_settings(), MockLlmClient(), store)

    orchestrator.run(make_request())

    status = store.get(1)
    assert status is not None
    assert status.stage == "DONE"
    assert len(status.agents) == 2
    assert all(a.status == "SUCCESS" for a in status.agents)
    assert all(a.raw_result for a in status.agents)


def test_run_should_mark_agent_success_with_token_usage():
    store = TaskStore()
    orchestrator = Orchestrator(make_settings(), MockLlmClient(), store)

    orchestrator.run(make_request())

    agent = store.get(1).agents[0]
    assert agent.prompt_tokens == 10
    assert agent.completion_tokens == 20
    assert agent.duration_ms is not None
    assert agent.attempt_count == 1


def test_run_should_mark_unknown_agent_failed():
    store = TaskStore()
    orchestrator = Orchestrator(make_settings(), MockLlmClient(), store)

    orchestrator.run(ReviewRequest(
        task_id=2,
        files=[FileInput(file_id=1, file_path="A.java", content="class A {}", line_count=1)],
        agents=["NotAnAgent"],
    ))

    status = store.get(2)
    assert status.stage == "FAILED"
    assert status.error_code == "ALL_AGENTS_FAILED"
    assert status.agents[0].error_code == "UNKNOWN_AGENT"


def test_run_should_mark_parse_empty_when_model_returns_blank():
    class BlankClient:
        def chat(self, system_prompt, user_prompt):
            return "   ", 1, 1

    store = TaskStore()
    orchestrator = Orchestrator(make_settings(), BlankClient(), store)

    orchestrator.run(make_request())

    status = store.get(1)
    assert status.stage == "FAILED"
    assert status.agents[0].error_code == "PARSE_EMPTY"


def test_partial_failure_should_keep_task_done():
    class FlakyClient:
        def __init__(self):
            self.calls = 0

        def chat(self, system_prompt, user_prompt):
            self.calls += 1
            if "SecurityAgent" in system_prompt:
                raise RuntimeError("boom")
            return json.dumps({"issues": []}), 1, 1

    store = TaskStore()
    orchestrator = Orchestrator(make_settings(), FlakyClient(), store)

    orchestrator.run(make_request())

    status = store.get(1)
    assert status.stage == "DONE"
    statuses = {a.agent_name: a.status for a in status.agents}
    assert statuses["BugAgent"] == "SUCCESS"
    assert statuses["SecurityAgent"] == "FAILED"


def test_store_should_update_existing_agent():
    store = TaskStore()
    from app.models import AgentResult, TaskStatus

    store.put(TaskStatus(task_id=1, stage="RUNNING",
                         agents=[AgentResult(agent_name="BugAgent", status="PENDING")]))
    store.update_agent(1, AgentResult(agent_name="BugAgent", status="SUCCESS"))

    assert store.get(1).agents[0].status == "SUCCESS"
    assert len(store.get(1).agents) == 1


def test_store_should_remove_task():
    store = TaskStore()
    from app.models import TaskStatus

    store.put(TaskStatus(task_id=1, stage="RUNNING"))
    store.remove(1)

    assert store.get(1) is None
import json
