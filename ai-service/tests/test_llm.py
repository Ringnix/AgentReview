"""模型适配层测试：JSON 校验与重试谓词。"""

from __future__ import annotations

import json

import pytest

from app.llm import LlmError, should_retry
from app.output import decode_json


class TestIsValidJson:
    def test_accepts_object(self) -> None:
        assert decode_json('{"issues": []}') == {"issues": []}

    def test_accepts_bare_array(self) -> None:
        assert decode_json('[{"file_path": "A.java"}]') == [{"file_path": "A.java"}]

    def test_accepts_fenced_json(self) -> None:
        assert decode_json('```json\n{"issues": []}\n```') == {"issues": []}

    def test_rejects_plain_text(self) -> None:
        with pytest.raises(LlmError, match="不是合法 JSON"):
            decode_json("not json at all")

    def test_rejects_truncated_json(self) -> None:
        with pytest.raises(LlmError, match="不是合法 JSON"):
            decode_json('{"issues": [')

    def test_rejects_empty(self) -> None:
        with pytest.raises(LlmError, match="空内容"):
            decode_json("   ")


class TestShouldRetry:
    def test_retries_network_and_rate_limit(self) -> None:
        assert should_retry(LlmError("LLM_NETWORK_ERROR", "超时"))
        assert should_retry(LlmError("LLM_RATE_LIMIT", "限流"))
        assert should_retry(LlmError("LLM_SERVER_ERROR", "服务端错误"))

    def test_retries_parse_errors(self) -> None:
        assert should_retry(LlmError("PARSE_EMPTY", "空内容"))
        assert should_retry(LlmError("PARSE_ERROR", "非法 JSON"))

    def test_does_not_retry_auth_error(self) -> None:
        assert not should_retry(LlmError("LLM_AUTH_ERROR", "鉴权失败"))

    def test_does_not_retry_unknown_error(self) -> None:
        assert not should_retry(LlmError("LLM_UNKNOWN_ERROR", "未知"))

    def test_does_not_retry_other_exceptions(self) -> None:
        assert not should_retry(ValueError("其他异常"))


class TestMockClient:
    def test_mock_returns_valid_json(self) -> None:
        from app.llm import MockLlmClient

        content, prompt_tokens, completion_tokens = MockLlmClient().chat("s", "u")

        assert json.loads(content)["issues"]
        assert prompt_tokens == 10
        assert completion_tokens == 20
