"""内部接口路由。Java 侧轮询取进度与结果。

安全约定：所有接口需携带 X-Shared-Secret；不信任前端传入的用户身份。
"""

from __future__ import annotations

from fastapi import APIRouter, BackgroundTasks, Header, HTTPException, status
from loguru import logger
from pydantic import SecretStr

from app.config import Settings
from app.models import HealthResponse, ReviewRequest, SubmitResponse, TaskStatus
from app.orchestrator import Orchestrator, TaskStore

router = APIRouter(prefix="/internal")

_settings: Settings | None = None
_store: TaskStore | None = None
_orchestrator: Orchestrator | None = None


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
