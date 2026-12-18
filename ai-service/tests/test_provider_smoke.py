"""Opt-in provider smoke tests using a synthetic Java example."""

import os

import pytest

from app.config import Settings
from app.llm import LlmError, configured_client
from app.output import read_issue_batch


@pytest.mark.parametrize("provider", ["GLM", "DEEPSEEK", "OPENAI"])
def test_live_provider_json_mode(provider):
    if os.getenv("AGENTREVIEW_TEST_PROVIDERS") != "1":
        pytest.skip("Set AGENTREVIEW_TEST_PROVIDERS=1 to enable live provider calls")
    key = os.getenv(f"{provider}_API_KEY")
    model = os.getenv(f"AGENTREVIEW_SMOKE_{provider}_MODEL")
    if not key or not model:
        pytest.skip(f"{provider} requires a key and an explicit test model")
    settings = Settings(shared_secret="smoke-fixture", storage_root="unused", agent_timeout_seconds=30)
    client = configured_client(settings, f"{provider}:{model}", key)
    try:
        try:
            output, _, _ = client.chat(
                'Review the Java sample and respond with the JSON object {"issues": []}.',
                "1 | final class Example {}",
            )
            batch = read_issue_batch(output)
        except LlmError as exc:
            pytest.fail(f"{provider}: {exc.code}", pytrace=False)
        assert not batch.issues and batch.rejected == 0
    finally:
        client.close()
