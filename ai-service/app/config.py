"""配置加载。使用 pydantic-settings，不手写环境变量读取与校验。"""

from functools import lru_cache
import os

from pydantic import AliasChoices, Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """全部敏感值来自环境变量，配置文件不保存任何真实凭据。"""

    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    # 环境变量名为 AI_SERVICE_SHARED_SECRET，与字段名不一致，需显式指定别名
    shared_secret: str = Field(
        validation_alias=AliasChoices("AI_SERVICE_SHARED_SECRET", "SHARED_SECRET"))
    storage_root: str = Field(
        validation_alias=AliasChoices("STORAGE_ROOT", "storage_root"))
    change_repository_root: str | None = None

    glm_api_key: str | None = None
    glm_base_url: str = "https://open.bigmodel.cn/api/paas/v4"
    glm_model: str = "glm-4-flash"

    agent_timeout_seconds: int = 120
    max_input_chars: int = 60000
    max_tokens: int = 4096
    temperature: float = 0.1

    @property
    def ai_mode_available(self) -> bool:
        return bool(self.glm_api_key)

    @property
    def review_provider_available(self) -> bool:
        return self.ai_mode_available or any(
            os.environ.get(name, "").strip() for name in ("OPENAI_API_KEY", "DEEPSEEK_API_KEY")
        )


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    return Settings()
