"""模型适配层。

统一接口封装，替换模型不影响业务代码。
模型调用使用成熟库 openai SDK（GLM 为 OpenAI 兼容接口），不手写 HTTP 客户端。
"""

from __future__ import annotations

import json
import os
import re
from typing import Protocol

from loguru import logger
from tenacity import retry, retry_if_exception, stop_after_attempt, wait_exponential

from app.config import Settings


class LlmError(Exception):
    """模型调用异常。"""

    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message


# 可重试错误（详细设计 §9.3）：网络超时、连接失败、HTTP 5xx、HTTP 429、
# 空内容、JSON 解析失败。鉴权错误（401/403）与未知错误不重试。
RETRYABLE_CODES = frozenset({
    "LLM_NETWORK_ERROR",
    "LLM_RATE_LIMIT",
    "LLM_SERVER_ERROR",
    "PARSE_ERROR",
    "PARSE_EMPTY",
})


def should_retry(exc: BaseException) -> bool:
    """仅对可重试错误重试，避免对鉴权失败等问题做无意义重试。"""
    return isinstance(exc, LlmError) and exc.code in RETRYABLE_CODES


_FENCE_PATTERN = re.compile(r"^\s*```(?:json|JSON)?\s*\n(.*?)\n\s*```\s*$", re.DOTALL)


def is_valid_json(content: str) -> bool:
    """校验模型输出是否为合法 JSON，容忍 Markdown 围栏（实测 E-01）。"""
    text = content.strip()
    match = _FENCE_PATTERN.match(text)
    if match:
        text = match.group(1)
    try:
        json.loads(text)
        return True
    except (json.JSONDecodeError, ValueError):
        return False


def read_issue_list(content: str) -> list:
    """读取单次模型输出，保留每条原始问题供 Java 校验。"""
    text = content.strip()
    match = _FENCE_PATTERN.fullmatch(text)
    value = json.loads(match.group(1) if match else text)
    if isinstance(value, list):
        return value
    if isinstance(value, dict):
        for key in ("issues", "results", "findings", "problems"):
            if isinstance(value.get(key), list):
                return value[key]
    raise LlmError("INVALID_SCHEMA", "模型输出缺少问题列表")


class LlmClient(Protocol):
    def chat(self, system_prompt: str, user_prompt: str) -> tuple[str, int | None, int | None]:
        """返回 (内容, prompt_tokens, completion_tokens)。"""
        ...


class GlmClient:
    """智谱 GLM 实现。"""

    def __init__(self, settings: Settings, provider: str = "GLM"):
        from openai import OpenAI

        self._settings = settings
        self._provider = provider
        self._client = OpenAI(
            api_key=settings.glm_api_key,
            base_url=settings.glm_base_url,
            timeout=settings.agent_timeout_seconds,
            max_retries=0,
        )

    @retry(
        stop=stop_after_attempt(2),
        wait=wait_exponential(multiplier=1, min=1, max=4),
        retry=retry_if_exception(should_retry),
        reraise=True,
    )
    def chat(self, system_prompt: str, user_prompt: str) -> tuple[str, int | None, int | None]:
        try:
            response = self._client.chat.completions.create(
                model=self._settings.glm_model,
                messages=[
                    {"role": "system", "content": system_prompt},
                    {"role": "user", "content": user_prompt},
                ],
                **({"max_completion_tokens": self._settings.max_tokens} if self._provider == "OPENAI"
                   else {"temperature": self._settings.temperature, "max_tokens": self._settings.max_tokens}),
                extra_body={"thinking": {"type": "disabled"}} if self._provider == "DEEPSEEK" else None,
                # 实测 E-01：该参数可消除 Markdown 围栏；仍保留 Java 侧围栏剥离兜底
                response_format={"type": "json_object"},
            )
        except LlmError:
            raise
        except Exception as exc:  # noqa: BLE001 - 统一映射为可分类错误
            raise _map_error(exc) from exc

        content = response.choices[0].message.content if response.choices else None
        usage = getattr(response, "usage", None)
        prompt_tokens = getattr(usage, "prompt_tokens", None) if usage else None
        completion_tokens = getattr(usage, "completion_tokens", None) if usage else None

        text = (content or "").strip()
        if not text:
            # 实测 E-04：空内容可重试，仍失败则由编排器标记 Agent 失败
            raise LlmError("PARSE_EMPTY", "模型返回空内容")
        if not is_valid_json(text):
            # 非法 JSON 可重试；Java 侧仍保留解析兜底，但不再静默丢弃
            raise LlmError("PARSE_ERROR", "模型输出不是合法 JSON")
        return text, prompt_tokens, completion_tokens

    def close(self) -> None:
        self._client.close()


def configured_client(settings: Settings, snapshot: str, api_key: str | None = None) -> GlmClient:
    provider, _, model = snapshot.partition(":")
    endpoints = {
        "GLM": settings.glm_base_url,
        "DEEPSEEK": "https://api.deepseek.com",
        "OPENAI": "https://api.openai.com/v1",
    }
    if provider not in endpoints or not model:
        raise LlmError("LLM_CONFIG_ERROR", "模型配置无效")
    key = api_key or (settings.glm_api_key if provider == "GLM" else os.environ.get(f"{provider}_API_KEY"))
    if not key or not key.strip():
        raise LlmError("LLM_CONFIG_ERROR", f"未配置 {provider}_API_KEY")
    return GlmClient(settings.model_copy(update={
        "glm_api_key": key, "glm_base_url": endpoints[provider], "glm_model": model,
    }), provider)


def _map_error(exc: Exception) -> LlmError:
    """把 SDK 异常映射为可分类错误码。"""
    name = type(exc).__name__
    text = str(exc).lower()

    if any(marker in text for marker in ("insufficient_quota", "insufficient balance",
                                          "billing_hard_limit", "余额不足", "额度不足")):
        return LlmError("LLM_QUOTA_EXCEEDED", "AI 服务额度或余额不足，请检查提供方账户")
    if "authentication" in name.lower() or "401" in text or "403" in text:
        return LlmError("LLM_AUTH_ERROR", "模型鉴权失败，请检查 API Key 和模型访问权限")
    if "ratelimit" in name.lower() or "429" in text:
        return LlmError("LLM_RATE_LIMIT", "模型请求频率受限，请稍后重试")
    if "timeout" in name.lower() or "timed out" in text:
        return LlmError("LLM_NETWORK_ERROR", "模型请求超时")
    if "connection" in name.lower() or "connect" in text:
        return LlmError("LLM_NETWORK_ERROR", "无法连接 AI 服务，请检查网络后重试")
    if "internalserver" in name.lower() or "500" in text or "502" in text or "503" in text:
        return LlmError("LLM_SERVER_ERROR", "模型服务端错误")
    return LlmError("LLM_UNKNOWN_ERROR", f"模型调用失败：{name}")


class MockLlmClient:
    """测试用 Mock，不调用网络。"""

    def __init__(self, payload: dict | None = None):
        self._payload = payload or {
            "issues": [
                {
                    "file_path": "Mock.java",
                    "start_line": 1,
                    "end_line": 1,
                    "category": "BUG",
                    "severity": "MEDIUM",
                    "title": "Mock issue",
                    "description": "Mock description",
                    "evidence": "Mock evidence",
                    "suggestion": "Mock suggestion",
                    "confidence": 0.7,
                }
            ]
        }

    def chat(self, system_prompt: str, user_prompt: str) -> tuple[str, int | None, int | None]:
        logger.debug("Mock 模型调用")
        return json.dumps(self._payload, ensure_ascii=False), 10, 20


def build_client(settings: Settings, use_mock: bool = False) -> LlmClient:
    if use_mock or not settings.ai_mode_available:
        return MockLlmClient()
    return GlmClient(settings)
