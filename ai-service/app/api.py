"""内部接口路由。Java 侧轮询取进度与结果。

安全约定：所有接口需携带 X-Shared-Secret；不信任前端传入的用户身份。
"""

from __future__ import annotations

from pathlib import Path
import subprocess

from fastapi import APIRouter, BackgroundTasks, Header, HTTPException, status
from loguru import logger
from pydantic import BaseModel, Field, SecretStr

from app.config import Settings
from app.change_report import ChangeReportJobs
from app.git_changes import change_snapshot, changed_lines, git, impact_snapshot
from app.models import HealthResponse, ReviewRequest, SubmitResponse, TaskStatus
from app.orchestrator import Orchestrator, TaskStore

router = APIRouter(prefix="/internal")

_settings: Settings | None = None
_store: TaskStore | None = None
_orchestrator: Orchestrator | None = None
_change_reports = ChangeReportJobs()


def configure(settings: Settings, store: TaskStore, orchestrator: Orchestrator) -> None:
    global _settings, _store, _orchestrator
    _settings = settings
    _store = store
    _orchestrator = orchestrator


def _verify(secret: str | None) -> None:
    if _settings is None:
        raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                            detail="服务未就绪")
    if secret != _settings.shared_secret:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED,
                            detail="共享密钥错误")


class RepositoryRequest(BaseModel):
    repository: str = Field(min_length=1, max_length=160)


class ComparisonRequest(RepositoryRequest):
    base: str = Field(pattern=r"^(?:[0-9a-f]{40}|[0-9a-f]{64})$")
    target: str = Field(pattern=r"^(?:[0-9a-f]{40}|[0-9a-f]{64})$")


class FileChangeRequest(ComparisonRequest):
    index: int = Field(ge=0, lt=500)


class ChangeReportRequest(ComparisonRequest):
    owner: int = Field(gt=0)
    job: str = Field(pattern=r"^[0-9a-f]{32}$")
    review_model: str = Field(min_length=1, max_length=140)


class ChangeReportStatusRequest(BaseModel):
    owner: int = Field(gt=0)
    job: str = Field(pattern=r"^[0-9a-f]{32}$")


def _local_repository(name: str, secret: str | None) -> Path:
    _verify(secret)
    if not _settings.change_repository_root:
        raise HTTPException(422, "请先配置 CHANGE_REPOSITORY_ROOT")
    if name in {".", ".."} or any(char in name for char in "/\\:\0"):
        raise HTTPException(422, "请输入仓库目录名")
    root = Path(_settings.change_repository_root).resolve()
    repo = (root / name).resolve()
    git_dir = repo / ".git"
    if repo.parent != root or git_dir.resolve() != git_dir or not git_dir.is_dir():
        raise HTTPException(422, "仓库目录下没有该 Git 仓库")
    return repo


@router.post("/change-impact/import")
def import_repository(request: RepositoryRequest, x_shared_secret: str | None = Header(default=None)) -> dict:
    repo = _local_repository(request.repository, x_shared_secret)
    try:
        data = git(repo, "log", "--branches", "HEAD", "-n", "100", "-z", "--encoding=UTF-8", "--format=%H%x00%aI%x00%s")
        refs = git(repo, "for-each-ref", "--count=100", "--sort=refname",
                   "--format=%(refname:short)%00%(objectname)%00%(HEAD)", "refs/heads")
    except (ValueError, OSError, subprocess.TimeoutExpired) as error:
        raise HTTPException(422, "无法读取仓库提交。请确认仓库已有提交且 Git 可用") from error
    fields = data.decode("utf-8", errors="replace").split("\0")[:-1]
    branches = []
    for record in refs.decode("utf-8", errors="replace").splitlines():
        name, tip, marker = record.split("\0")
        branches.append({"name": name, "tip": tip, "current": marker == "*"})
    return {"repository": request.repository, "branches": branches, "commits": [
        {"id": sha, "date": date, "subject": subject}
        for sha, date, subject in zip(fields[::3], fields[1::3], fields[2::3], strict=True)
    ]}


def _comparison(repo: Path, request: ComparisonRequest) -> dict:
    snapshot = change_snapshot(repo, request.base, request.target)
    if len(snapshot["changes"]) > 500:
        raise HTTPException(422, "变更超过 500 个文件，请选择更近的两个版本")
    for entry in snapshot["changes"]:
        for key in ("old_path", "new_path"):
            path = entry[key]
            if path is not None and any("\ud800" <= char <= "\udfff" for char in path):
                raise HTTPException(422, "提交含无法以 UTF-8 表示的文件路径")
    return snapshot


@router.post("/change-impact/compare")
def compare_repository(request: ComparisonRequest, x_shared_secret: str | None = Header(default=None)) -> dict:
    repo = _local_repository(request.repository, x_shared_secret)
    try:
        snapshot = _comparison(repo, request)
        snapshot["impact"] = impact_snapshot(repo, snapshot, 2)
        return snapshot
    except (ValueError, OSError, subprocess.TimeoutExpired) as error:
        raise HTTPException(422, "版本比较失败，请重新导入仓库并选择提交") from error


@router.post("/change-impact/lines")
def compare_file(request: FileChangeRequest, x_shared_secret: str | None = Header(default=None)) -> dict:
    repo = _local_repository(request.repository, x_shared_secret)
    try:
        return changed_lines(repo, _comparison(repo, request), request.index)
    except (ValueError, OSError, subprocess.TimeoutExpired) as error:
        raise HTTPException(422, "无法读取所选文件的版本差异") from error


@router.post("/change-impact/report")
def start_change_report(request: ChangeReportRequest, background: BackgroundTasks,
                        x_shared_secret: str | None = Header(default=None),
                        x_review_api_key: str | None = Header(default=None)) -> dict:
    repo = _local_repository(request.repository, x_shared_secret)
    if _orchestrator is None:
        raise HTTPException(503, "服务未就绪")
    if not _change_reports.start(request.owner, request.job):
        raise HTTPException(429, "当前有变更报告正在分析，请稍后重试")
    background.add_task(
        _change_reports.run, request.job, request.owner, repo, request.base, request.target,
        request.review_model, SecretStr(x_review_api_key) if x_review_api_key else None, _orchestrator,
    )
    return {"job": request.job}


@router.post("/change-impact/report-status")
def change_report_status(request: ChangeReportStatusRequest, x_shared_secret: str | None = Header(default=None)) -> dict:
    _verify(x_shared_secret)
    job = _change_reports.get(request.owner, request.job)
    if job is None:
        raise HTTPException(404, "变更报告不存在或已过期")
    return job


@router.get("/health", response_model=HealthResponse)
def health() -> HealthResponse:
    """健康检查。不返回 API Key。"""
    if _settings is None:
        raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                            detail="服务未就绪")
    return HealthResponse(
        status="UP",
        ai_mode_available=_settings.review_provider_available,
        glm_base_url=_settings.glm_base_url,
        glm_model=_settings.glm_model,
    )


@router.post("/reviews", response_model=SubmitResponse)
def submit(request: ReviewRequest,
           background: BackgroundTasks,
           x_shared_secret: str | None = Header(default=None),
           x_review_api_key: str | None = Header(default=None)) -> SubmitResponse:
    """提交评审任务，立即返回；实际执行在后台。"""
    _verify(x_shared_secret)
    if _orchestrator is None or _store is None:
        raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                            detail="服务未就绪")

    if x_review_api_key:
        request._api_key = SecretStr(x_review_api_key)
    _orchestrator.prepare(request)
    background.add_task(_orchestrator.run, request, prepared=True)
    logger.info("已接受评审任务 taskId={} agents={} files={}",
                request.task_id, request.agents, len(request.files))
    return SubmitResponse(accepted=True, task_id=request.task_id)


@router.get("/reviews/{task_id}", response_model=TaskStatus)
def get_status(task_id: int,
               x_shared_secret: str | None = Header(default=None)) -> TaskStatus:
    """查询任务进度与结果。Java 侧每 1 秒轮询。"""
    _verify(x_shared_secret)
    if _store is None:
        raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                            detail="服务未就绪")

    task = _store.get(task_id)
    if task is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND,
                            detail="任务不存在或已过期")
    return task


@router.post("/reviews/{task_id}/cancel")
def cancel(task_id: int,
           x_shared_secret: str | None = Header(default=None)) -> dict:
    """取消任务并停止后续分块，已发出的模型请求由自身超时控制。"""
    _verify(x_shared_secret)
    if _store is not None:
        _store.remove(task_id)
    return {"accepted": True}
