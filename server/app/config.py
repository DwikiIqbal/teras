from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="PP_", extra="ignore")

    api_token: str
    database_url: str = "sqlite+pysqlite:///:memory:"
    gemini_api_key: str | None = None
    llm_enabled: bool = True
    secret_key: str | None = None
    timezone: str = "Asia/Jakarta"
    scan_dir: str = "/data/scans"
    # Gmail receipts (spec §7): App Password set by the owner in .env; never logged or returned.
    gmail_user: str | None = None
    gmail_app_password: str | None = None
    gmail_label: str = "PusatPribadi/Transaksi"
    # Hermes AI & 9Router LLM proxy (Plan 4)
    hermes_url: str = "http://hermes:8642"
    hermes_api_key: str | None = None
    hermes_tool_token: str | None = None
    hermes_model: str = "hermes-agent"
    hermes_timeout_s: float = 180.0
    llm_base_url: str = "http://172.19.0.1:20128/v1"
    llm_api_key: str | None = None
    llm_models: str = "daily,oc/deepseek-v4.1-flash-free,oc/mimo-v2.6-flash-free,oc/nemotron-3.5-super-vl-free"
    backups_dir: str = "/backups"
    # Server page: the host agent's unix socket (mounted from ~/pusat-pribadi/run) and its shared token
    agent_socket: str = "/run/agent/agent.sock"
    agent_token: str | None = None
    # Google Keep (Plan 5): server .env only; never returned by any API endpoint or exposed to Hermes.
    keep_email: str = ""
    keep_master_token: str = ""
    # Antigravity 24/7 personal agent
    agent_runner_url: str | None = None
    agent_internal_secret: str | None = None
    ntfy_url: str | None = None
    ntfy_topic: str = "teras-agent"
    ntfy_token: str | None = None
    workspace_root: str = "/workspace"
    # Laptop companion monitor & VNC WS proxy
    laptop_agent_secret: str | None = None
    laptop_vnc_token: str | None = None


@lru_cache
def get_settings() -> Settings:
    return Settings()
