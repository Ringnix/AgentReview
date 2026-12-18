"""FastAPI 入口。"""

from __future__ import annotations

from contextlib import asynccontextmanager

from fastapi import FastAPI
from loguru import logger

from app import api
from app.config import get_settings
from app.llm import LangChainLlmClient, build_client
from app.orchestrator import Orchestrator, TaskStore


@asynccontextmanager
async def lifespan(_: FastAPI):
    settings = get_settings()
    store = TaskStore()
    client = build_client(settings)
    orchestrator = Orchestrator(settings, client, store)
    api.configure(settings, store, orchestrator)
    logger.info("AI 服务启动，AI 模式可用={}，模型={}",
                settings.ai_mode_available, settings.glm_model)
    try:
        yield
    finally:
        if isinstance(client, LangChainLlmClient):
            client.close()


app = FastAPI(
    title="AgentReview AI Service",
    description="多 Agent 并行调度与模型调用。不做融合、不写库、不回调。",
    version="0.1.0",
    lifespan=lifespan,
)

app.include_router(api.router)
