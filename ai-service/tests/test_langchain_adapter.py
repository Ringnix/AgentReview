"""Exercise the production LangChain client through an offline HTTP transport."""

import json

import httpx
import pytest
from langsmith import get_tracing_context
from tenacity import wait_none

from app.config import Settings
from app.llm import LangChainLlmClient, LlmError, configured_client


def response_for(request, *, usage=None):
    payload = {
        "id": "chatcmpl-test",
        "object": "chat.completion",
        "created": 1,
        "model": "fixture-model",
        "choices": [{
            "index": 0,
            "message": {"role": "assistant", "content": '{"issues":[]}'},
            "finish_reason": "stop",
        }],
    }
    if usage is not None:
        payload["usage"] = usage
    return httpx.Response(200, json=payload, request=request)


@pytest.mark.parametrize(("provider", "endpoint"), [
    ("GLM", "https://glm.example/paas/v4"),
    ("DEEPSEEK", "https://api.deepseek.com"),
    ("OPENAI", "https://api.openai.com/v1"),
])
def test_provider_wire_format_and_personal_key(monkeypatch, provider, endpoint):
    requests = []

    def respond(request):
        requests.append(request)
        assert get_tracing_context()["enabled"] is False
        return response_for(request, usage={"prompt_tokens": 4, "completion_tokens": 2, "total_tokens": 6})

    transport = httpx.Client(transport=httpx.MockTransport(respond))
    monkeypatch.setenv(f"{provider}_API_KEY", "fixture-server")
    monkeypatch.setattr(
        "app.llm.LangChainLlmClient",
        lambda settings, selected: LangChainLlmClient(settings, selected, http_client=transport),
    )
    settings = Settings(shared_secret="test", storage_root="test", glm_api_key="fixture-server",
                        glm_base_url="https://glm.example/paas/v4")
    client = configured_client(settings, f"{provider}:fixture-model", "fixture-personal")
    try:
        assert client.chat("system prompt", "source") == ('{"issues":[]}', 4, 2)
    finally:
        client.close()

    request, = requests
    assert str(request.url) == endpoint + "/chat/completions"
    assert request.headers["authorization"] == "Bearer fixture-personal"
    body = json.loads(request.content)
    assert body["messages"] == [
        {"role": "system", "content": "system prompt"},
        {"role": "user", "content": "source"},
    ]
    assert body["response_format"] == {"type": "json_object"}
    assert body["model"] == "fixture-model"
    if provider == "OPENAI":
        assert body["max_completion_tokens"] == settings.max_tokens
        assert "temperature" not in body and "max_tokens" not in body
    else:
        assert body["max_tokens"] == settings.max_tokens
        assert body["temperature"] == settings.temperature
        assert "max_completion_tokens" not in body
    assert body.get("thinking") == ({"type": "disabled"} if provider == "DEEPSEEK" else None)
    assert "fixture-personal" not in request.content.decode()
    assert transport.is_closed


@pytest.mark.parametrize(("status", "calls", "code"), [
    (429, 2, "LLM_RATE_LIMIT"),
    (401, 1, "LLM_AUTH_ERROR"),
    (400, 1, "LLM_CONFIG_ERROR"),
    (402, 1, "LLM_QUOTA_EXCEEDED"),
    (503, 2, "LLM_SERVER_ERROR"),
])
def test_only_tenacity_retries_and_error_hides_credentials(monkeypatch, status, calls, code):
    seen = []

    def respond(request):
        seen.append(request)
        return httpx.Response(status, json={"error": {"message": "test-key"}}, request=request)

    monkeypatch.setattr(LangChainLlmClient.chat.retry, "wait", wait_none())
    settings = Settings(shared_secret="test", storage_root="test", glm_api_key="test-key")
    with httpx.Client(transport=httpx.MockTransport(respond)) as transport:
        client = LangChainLlmClient(settings, http_client=transport)
        with pytest.raises(LlmError) as raised:
            client.chat("prompt", "source")
    assert raised.value.code == code
    assert "test-key" not in raised.value.message
    assert len(seen) == calls


def test_absent_usage_is_none():
    settings = Settings(shared_secret="test", storage_root="test", glm_api_key="test-key")
    with httpx.Client(transport=httpx.MockTransport(response_for)) as transport:
        client = LangChainLlmClient(settings, http_client=transport)
        assert client.chat("prompt", "source") == ('{"issues":[]}', None, None)
