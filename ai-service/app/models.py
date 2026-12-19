"""数据模型。使用 Pydantic v2，不手写逐字段校验。"""

from typing import Literal

from pydantic import BaseModel, Field, SecretStr, PrivateAttr, field_validator


class RelatedLocation(BaseModel):
    file_path: str = Field(min_length=1)
    start_line: int = Field(ge=1)
    evidence: str = Field(min_length=1, max_length=400)


class IssueModel(BaseModel):
    """单个问题。字段与 Java 侧 review_issue 对应。"""

    file_path: str = Field(min_length=1)
    start_line: int = Field(ge=1)
    end_line: int | None = Field(default=None, ge=1)
    category: str | None = None
    severity: str | None = None
    title: str = Field(min_length=1, max_length=200)
    description: str = Field(min_length=1)
    evidence: str | None = None
    suggestion: str | None = None
    confidence: float | None = Field(default=None, ge=0.0, le=1.0)
    related: list[RelatedLocation] | None = Field(default=None, max_length=5)

    @field_validator("category", "severity")
    @classmethod
    def check_supported_enum(cls, value, info):
        # Accept the aliases recognized by Java IssueNormalizer.
        allowed = {
            "category": {"bug", "defect", "logic", "correctness", "security", "vulnerability", "sec",
                         "performance", "perf", "efficiency", "quality", "maintainability", "style", "code-smell"},
            "severity": {"critical", "blocker", "fatal", "high", "major", "error", "medium", "moderate",
                         "warning", "warn", "low", "minor", "info", "information", "hint", "note"},
        }
        if value is not None and value.strip() and value.strip().lower() not in allowed[info.field_name]:
            raise ValueError("unsupported issue enum")
        return value


class FileInput(BaseModel):
    """待分析的文件。"""

    file_id: int
    file_path: str
    content: str
    line_count: int = Field(ge=0)
    language: str = "java"
    file_kind: str = "SOURCE"
    target: bool = True


class PreviousFinding(BaseModel):
    file_path: str
    start_line: int | None = None
    title: str | None = None


class ReviewRequest(BaseModel):
    """Java 提交的评审请求。"""

    task_id: int
    files: list[FileInput]
    agents: list[str]
    review_model: str | None = Field(default=None, max_length=140)
    project_name: str | None = None
    previous_findings: list[PreviousFinding] = Field(default_factory=list)
    _project: object | None = PrivateAttr(default=None)
    _api_key: SecretStr | None = PrivateAttr(default=None)
    _change_packet: object | None = PrivateAttr(default=None)


class AgentResult(BaseModel):
    """单个 Agent 的执行结果。"""

    agent_name: str
    detector_type: str = "LLM"
    status: Literal["PENDING", "RUNNING", "SUCCESS", "FAILED", "SKIPPED"]
    attempt_count: int = 0
    duration_ms: int | None = None
    prompt_tokens: int | None = None
    completion_tokens: int | None = None
    error_code: str | None = None
    error_message: str | None = None
    raw_result: str | None = None


class TaskStatus(BaseModel):
    """任务状态。Java 轮询此结构。"""

    task_id: int
    stage: Literal["PENDING", "RUNNING", "DONE", "FAILED"]
    duration_ms: int | None = None
    error_code: str | None = None
    error_message: str | None = None
    agents: list[AgentResult] = Field(default_factory=list)


class SubmitResponse(BaseModel):
    accepted: bool
    task_id: int


class HealthResponse(BaseModel):
    status: str
    ai_mode_available: bool
    glm_base_url: str
    glm_model: str
