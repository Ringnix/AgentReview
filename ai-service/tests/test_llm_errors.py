import pytest

from app.llm import _map_error, should_retry


@pytest.mark.parametrize(
    ("message", "code", "retry"),
    [
        ("429 insufficient_quota", "LLM_QUOTA_EXCEEDED", False),
        ("429 rate limit", "LLM_RATE_LIMIT", True),
        ("connection was interrupted", "LLM_NETWORK_ERROR", True),
        ("401 invalid key", "LLM_AUTH_ERROR", False),
    ],
)
def test_model_errors_have_actionable_reasons(message, code, retry):
    error = _map_error(RuntimeError(message))
    assert error.code == code
    assert should_retry(error) == retry
