from app.core.config import settings
from app.main import app

__all__ = ["app", "run"]


def run() -> None:
    """启动服务，监听地址和端口统一由 app/core/config.py + .env 决定。"""
    import uvicorn

    # reload 模式必须传 import string（uvicorn 要靠它重新导入子进程），
    # 非 reload 时直接传 app 对象，避免同一模块被导入两次。
    target = "app.main:app" if settings.reload else app

    uvicorn.run(
        target,
        host=settings.host,
        port=settings.port,
        reload=settings.reload,
        log_level=settings.log_level,
    )


if __name__ == "__main__":
    run()
