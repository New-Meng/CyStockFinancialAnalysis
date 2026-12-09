from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

# 项目根目录：app/core/config.py -> app/core -> app -> 项目根
_PROJECT_ROOT = Path(__file__).resolve().parents[2]


class Settings(BaseSettings):
    """服务运行参数。

    取值优先级：环境变量 > .env 文件 > 这里的默认值。
    因此部署时可以用 `PORT=8080 python main.py` 覆盖 .env，不用改代码。
    """

    model_config = SettingsConfigDict(
        env_file=_PROJECT_ROOT / ".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )

    host: str = "127.0.0.1"
    port: int = 8000
    reload: bool = False
    log_level: str = "info"
    # tushare Pro 接口 token，从 .env 读取（TUSHARE_TOKEN）
    # tushare_token: str = "a81059edc045790627b6dbda44e12272d886ef23a7db2819a9309e18"
    tushare_token: str = "tk_live_e6PxEYS-pvIXHmQSwOVjBxmZmUGkZXQSTfYc-bgKU3s"


settings = Settings()
