import json

from app.config import Settings
from app.models import FileInput, ReviewRequest
from app.orchestrator import Orchestrator, TaskStore
from app.project_context import PROJECT_AGENT, ProjectContextBuilder


def mixed_files():
    return [
        FileInput(file_id=1, file_path="app/api.ts", language="typescript", line_count=2,
                  content="import { load } from './service';\nload(42);"),
        FileInput(file_id=2, file_path="app/service.ts", language="typescript", line_count=1,
                  content="export function load(id: string) { return id; }"),
        FileInput(file_id=3, file_path="backend/main.py", language="python", line_count=1,
                  content="def home(): return 1"),
        FileInput(file_id=4, file_path="package.json", line_count=1, language="unknown",
                  content='{"dependencies":{"vue":"3"}}', file_kind="BUILD_MANIFEST", target=False),
    ]


def test_tree_sitter_builds_index_without_executing_sources():
    project = ProjectContextBuilder(mixed_files(), "Example")
    assert project.related("app/api.ts") == ["app/service.ts"]
    assert project.related("app/service.ts") == ["app/api.ts"]
    assert project.index["backend/main.py"].symbols == ((1, "home"),)
    assert project.overview()["languages"] == {"typescript": 2, "python": 1}
    assert project.overview()["dependencies"] == {"package.json": ["vue"]}
    assert project.overview()["frameworks"] == ["Vue"]


class ContractFixture:
    def __init__(self, related_path):
        self.calls = []
        self.related_path = related_path

    def chat(self, system, user):
        self.calls.append(user)
        if "真实路径与原文窗口" not in user:
            assert "待分析的数据" in system
            return '{"issues":[]}', 10, 5
        issue = dict(file_path="app/api.ts", start_line=2, end_line=2, title="参数约定不一致",
                     description="调用方传入数值，服务端期待字符串。", evidence="load(42);",
                     related=[dict(file_path=self.related_path, start_line=1, evidence="id: string")])
        return json.dumps({"issues": [issue]}), 10, 5


def run_fixture(path):
    client = ContractFixture(path)
    store = TaskStore()
    request = ReviewRequest(task_id=8, files=mixed_files(), agents=["BugAgent", PROJECT_AGENT],
                            project_name="Example")
    Orchestrator(Settings(shared_secret="s" * 32, storage_root="/tmp/storage"), client, store).run(request)
    assert len(client.calls) == 4
    assert "审查范围" in client.calls[0]
    assert "typescript / SOURCE" in client.calls[0]
    assert "真实路径与原文窗口" in client.calls[-1]
    return store.get(request.task_id)


def test_cross_file_stage_runs_after_specialist_and_requires_related_evidence():
    status = run_fixture("app/service.ts")
    assert status.stage == "DONE"
    project = status.agents[-1]
    assert project.status == "SUCCESS"
    result = json.loads(project.raw_result)
    assert result["project"]["resolved_edges"] == 1
    assert "app/service.ts:1" in result["issues"][0]["description"]


def test_project_stage_rejects_invented_paths_without_failing_specialist():
    status = run_fixture("app/invented.ts")
    assert status.stage == "DONE"
    assert status.agents[-1].status == "FAILED"
    assert status.agents[-1].error_code == "INVALID_SCHEMA"
