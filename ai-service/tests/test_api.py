"""内部接口测试。"""

from fastapi.testclient import TestClient

from app import api
from app.config import Settings
from app.llm import MockLlmClient
from app.main import app
from app.orchestrator import Orchestrator, TaskStore

SECRET = "s" * 32


def setup_module():
    settings = Settings(shared_secret=SECRET, storage_root="/tmp/storage", glm_api_key=None)
    store = TaskStore()
    api.configure(settings, store, Orchestrator(settings, MockLlmClient(), store))


client = TestClient(app)


def test_health_should_not_require_secret():
    response = client.get("/internal/health")

    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "UP"
    assert "api_key" not in body
    assert "apiKey" not in body


def test_submit_should_reject_without_secret():
    response = client.post("/internal/reviews", json={"task_id": 1, "files": [], "agents": []})

    assert response.status_code == 401


def test_submit_should_reject_wrong_secret():
    response = client.post("/internal/reviews",
                           headers={"X-Shared-Secret": "wrong"},
                           json={"task_id": 1, "files": [], "agents": []})

    assert response.status_code == 401


def test_submit_should_accept_with_correct_secret():
    response = client.post(
        "/internal/reviews",
        headers={"X-Shared-Secret": SECRET},
        json={
            "task_id": 100,
            "files": [{"file_id": 1, "file_path": "A.java",
                       "content": "public class A {}", "line_count": 1}],
            "agents": ["BugAgent"],
        },
    )

    assert response.status_code == 200
    assert response.json()["accepted"] is True
    assert response.json()["task_id"] == 100


def test_status_should_return_404_for_unknown_task():
    response = client.get("/internal/reviews/999999",
                          headers={"X-Shared-Secret": SECRET})

    assert response.status_code == 404


def test_status_should_reject_without_secret():
    response = client.get("/internal/reviews/100")

    assert response.status_code == 401


def test_personal_key_reaches_model_client_without_being_returned(monkeypatch):
    from unittest.mock import Mock

    model = Mock()
    model.chat.return_value = ('{"issues":[]}', 2, 1)
    factory = Mock(return_value=model)
    monkeypatch.setenv("DEEPSEEK_API_KEY", "fixture-server-key")
    monkeypatch.setattr("app.llm.LangChainLlmClient", factory)
    key = "fixture-personal-key"
    headers = {"X-Shared-Secret": SECRET, "X-Review-Api-Key": key}
    submitted = client.post(
        "/internal/reviews",
        headers=headers,
        json={
            "task_id": 101,
            "files": [{"file_id": 1, "file_path": "A.java",
                       "content": "public class A {}", "line_count": 1}],
            "agents": ["BugAgent"],
            "review_model": "DEEPSEEK:deepseek-chat",
        },
    )
    assert submitted.status_code == 200
    status = client.get("/internal/reviews/101", headers={"X-Shared-Secret": SECRET})
    assert status.json()["agents"][0]["status"] == "SUCCESS"
    settings, provider = factory.call_args.args
    assert provider == "DEEPSEEK"
    assert settings.glm_api_key == key
    assert settings.glm_model == "deepseek-chat"
    assert key not in submitted.text and key not in status.text
