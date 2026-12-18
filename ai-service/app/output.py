"""Decode model output before the Java-side evidence and business checks."""

import json
import re
from dataclasses import dataclass

from langchain_core.output_parsers import StrOutputParser
from pydantic import ValidationError

from app.errors import LlmError
from app.models import IssueModel

TEXT_OUTPUT = StrOutputParser()
_FENCE_PATTERN = re.compile(r"^\s*```(?:json|JSON)?\s*\n(.*?)\n\s*```\s*$", re.DOTALL)
_LIST_KEYS = ("issues", "results", "findings", "problems")


def _reject_constant(value: str):
    raise ValueError("Non-JSON numeric constant")


def decode_json(content: str):
    text = content.strip()
    if not text:
        raise LlmError("PARSE_EMPTY", "模型返回空内容")
    match = _FENCE_PATTERN.fullmatch(text)
    try:
        return json.loads(match.group(1) if match else text, parse_constant=_reject_constant)
    except ValueError as exc:
        raise LlmError("PARSE_ERROR", "模型输出不是合法 JSON") from exc


@dataclass(frozen=True)
class IssueBatch:
    issues: list[dict]
    rejected: int


def read_issue_batch(content: str) -> IssueBatch:
    value = decode_json(content)
    if isinstance(value, dict):
        value = next((value[key] for key in _LIST_KEYS if isinstance(value.get(key), list)), None)
    if not isinstance(value, list):
        raise LlmError("INVALID_SCHEMA", "模型输出缺少问题列表")

    issues = []
    for item in value:
        fields = item.get("issue", item) if isinstance(item, dict) else item
        if isinstance(item, dict) and not isinstance(fields, dict):
            fields = item
        try:
            IssueModel.model_validate(fields)
        except ValidationError:
            continue
        # Preserve the compatible original shape for Java's final parsing.
        issues.append(item)
    return IssueBatch(issues, len(value) - len(issues))
