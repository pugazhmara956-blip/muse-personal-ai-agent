"""Environment-based configuration for the MUSE backend. Never hardcode secrets."""
from functools import lru_cache
from pathlib import Path
from typing import List
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=(".env", "../.env"),
        env_file_encoding="utf-8",
        extra="ignore",
    )

    # Google Gemini API (official google-genai SDK)
    gemini_api_key: str = ""
    gemini_model: str = "gemini-helium"

    # Security & server
    muse_secret_key: str = ""
    muse_admin_pin: str = ""
    muse_host: str = "0.0.0.0"
    muse_port: int = 8000
    muse_database_url: str = "sqlite:///./muse_data/muse.db"
    muse_public_url: str = "http://127.0.0.1:8000"
    muse_cors_origins: str = "http://localhost:8000,http://127.0.0.1:8000"

    # Optional external web search providers
    tavily_api_key: str = ""
    serper_api_key: str = ""

    # Device pairing / action timeout
    pairing_code_ttl_seconds: int = 600
    device_action_timeout_seconds: int = 35
    max_tool_iterations: int = 8

    @property
    def cors_origin_list(self) -> List[str]:
        return [o.strip() for o in self.muse_cors_origins.split(",") if o.strip()]

    @property
    def is_gemini_configured(self) -> bool:
        key = self.gemini_api_key.strip()
        return bool(key and key != "your_gemini_api_key_here")

    def ensure_data_dir(self) -> None:
        if self.muse_database_url.startswith("sqlite:///"):
            raw_path = self.muse_database_url.replace("sqlite:///", "", 1)
            if raw_path != ":memory:":
                db_path = Path(raw_path)
                db_path.parent.mkdir(parents=True, exist_ok=True)


@lru_cache
def get_settings() -> Settings:
    settings = Settings()
    settings.ensure_data_dir()
    return settings
