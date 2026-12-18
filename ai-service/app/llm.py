"""模型适配层。

统一接口封装，替换模型不影响业务代码。
模型调用通过 LangChain ChatOpenAI 接入兼容 Chat Completions 的提供方。
"""

from __future__ import annotations

import json
import os
from typing import Protocol

import httpx
from langchain_core.messages import HumanMessage, SystemMessage
from langchain_openai import ChatOpenAI
from langsmith import tracing_context
from loguru import logger
from tenacity import retry, retry_if_exception, stop_after_attempt, wait_exponential

from app.config import Settings
from app.errors import LlmError
from app.output import TEXT_OUTPUT, decode_json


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


class LlmClient(Protocol):
    def chat(self, system_prompt: str, user_prompt: str) -> tuple[str, int | None, int | None]:
        """返回 (内容, prompt_tokens, completion_tokens)。"""
        ...


class LangChainLlmClient:
    """通过同一模型接口保留各提供方的请求参数。"""

    def __init__(self, settings: Settings, provider: str = "GLM",
                 *, http_client: httpx.Client | None = None):
        self._http = http_client or httpx.Client(timeout=settings.agent_timeout_seconds)
        # ChatOpenAI renames its max_tokens argument. Compatible providers retain
        # the legacy field through the SDK's HTTP body extension.
        extra_body = None if provider == "OPENAI" else {"max_tokens": settings.max_tokens}
        if provider == "DEEPSEEK":
            extra_body["thinking"] = {"type": "disabled"}
        try:
            self._model = ChatOpenAI(
                model=settings.glm_model,
                api_key=settings.glm_api_key,
                base_url=settings.glm_base_url,
                timeout=settings.agent_timeout_seconds,
                max_retries=0,
                use_responses_api=False,
                max_completion_tokens=settings.max_tokens if provider == "OPENAI" else None,
                temperature=settings.temperature if provider != "OPENAI" else None,
                extra_body=extra_body,
                http_client=self._http,
            )
        except Exception as exc:
            self._http.close()
            raise LlmError("LLM_CONFIG_ERROR", "无法初始化模型客户端，请检查模型配置") from exc

    @retry(
        stop=stop_after_attempt(2),
        wait=wait_exponential(multiplier=1, min=1, max=4),
        retry=retry_if_exception(should_retry),
        reraise=True,
    )
    def chat(self, system_prompt: str, user_prompt: str) -> tuple[str, int | None, int | None]:
        try:
            with tracing_context(enabled=False):
                response = self._model.invoke(
                    [SystemMessage(content=system_prompt), HumanMessage(content=user_prompt)],
                    response_format={"type": "json_object"},
                )
                text = TEXT_OUTPUT.invoke(response).strip()
        except LlmError:
            raise
        except Exception as exc:  # noqa: BLE001 - 统一映射为可分类错误
            raise _map_error(exc) from exc

        metadata = response.response_metadata.get("token_usage")
        if metadata:
            prompt_tokens = metadata.get("prompt_tokens")
            completion_tokens = metadata.get("completion_tokens")
        else:
            usage = response.usage_metadata or {}
            prompt_tokens = usage.get("input_tokens")
            completion_tokens = usage.get("output_tokens")

        decode_json(text)
        return text, prompt_tokens, completion_tokens

    def close(self) -> None:
        self._http.close()


def configured_client(settings: Settings, snapshot: str, api_key: str | None = None) -> LangChainLlmClient:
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
    return LangChainLlmClient(settings.model_copy(update={
        "glm_api_key": key, "glm_base_url": endpoints[provider], "glm_model": model,
    }), provider)


def _map_error(exc: Exception) -> LlmError:
    """把 SDK 异常映射为可分类错误码。"""
    name = type(exc).__name__
    text = str(exc).lower()
    status_code = getattr(exc, "status_code", None)

    if status_code == 402 or any(marker in text for marker in ("insufficient_quota", "insufficient balance",
                                                               "billing_hard_limit", "余额不足", "额度不足")):
        return LlmError("LLM_QUOTA_EXCEEDED", "AI 服务额度或余额不足，请检查提供方账户")
    if status_code in (401, 403) or "authentication" in name.lower() or "401" in text or "403" in text:
        return LlmError("LLM_AUTH_ERROR", "模型鉴权失败，请检查 API Key 和模型访问权限")
    if status_code == 429 or "ratelimit" in name.lower() or "429" in text:
        return LlmError("LLM_RATE_LIMIT", "模型请求频率受限，请稍后重试")
    if status_code in (400, 404, 422):
        message = "模型不接受 JSON 输出参数，请切换支持 JSON 输出的模型" if (
            "response_format" in text or "json_object" in text
        ) else "模型或请求参数不可用，请检查模型 ID 和提供方配置"
        return LlmError("LLM_CONFIG_ERROR", message)
    if "timeout" in name.lower() or "timed out" in text:
        return LlmError("LLM_NETWORK_ERROR", "模型请求超时")
    if "connection" in name.lower() or "connect" in text:
        return LlmError("LLM_NETWORK_ERROR", "无法连接 AI 服务，请检查网络后重试")
    if (status_code is not None and 500 <= status_code < 600
            or "internalserver" in name.lower() or "500" in text or "502" in text or "503" in text):
        return LlmError("LLM_SERVER_ERROR", "模型服务端错误")
    return LlmError("LLM_UNKNOWN_ERROR", f"模型调用失败：{name}")


class MockLlmClient:
    """测试用 Mock，不调用网络。"""

    def __init__(self, payload: dict | None = None):
        self._payload = payload if payload is not None else {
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
        payload = self._payload
        if any(issue.get("file_path") == "Mock.java" for issue in payload.get("issues", [])):
            path = next((line.removeprefix("文件路径：") for line in user_prompt.splitlines()
                         if line.startswith("文件路径：")), "Mock.java")
            payload = {"issues": [{**issue, "file_path": path} for issue in payload["issues"]]}
        return json.dumps(payload, ensure_ascii=False), 10, 20


def build_client(settings: Settings, use_mock: bool = False) -> LlmClient:
    if use_mock or not settings.ai_mode_available:
        return MockLlmClient()
    return LangChainLlmClient(settings)
