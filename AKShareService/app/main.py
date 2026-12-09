from fastapi import FastAPI

from app.api.v1.router import api_router
from app.api.v2.router import api_router_v2


def create_app() -> FastAPI:
    tags_metadata = [
        {
            "name": "系统-v1",
            "description": "v1 版本：系统健康检查和基础可用性接口，路径前缀 `/api/v1`。",
        },
        {
            "name": "股票-v1",
            "description": "v1 版本：股票数据接口（akshare 数据源），路径前缀 `/api/v1`。",
        },
        {
            "name": "系统-v2",
            "description": "v2 版本：系统健康检查和基础可用性接口，路径前缀 `/api/v2`。",
        },
        {
            "name": "股票-v2",
            "description": "v2 版本：股票数据接口（tushare 数据源），路径前缀 `/api/v2`。",
        },
    ]

    app = FastAPI(
        title="AKShare 股票数据服务",
        version="0.1.0",
        summary="为下游服务提供股票数据查询能力的 FastAPI 服务",
        description=(
            "这是一个基于 FastAPI 的股票数据服务。\n\n"
            "你可以在这里查看接口入参、返回结构和示例值，方便下游 Kotlin 服务接入。\n\n"
            "**接口按版本分组**：`系统-v1` / `股票-v1` 对应 `/api/v1/...`；"
            "`系统-v2` / `股票-v2` 对应 `/api/v2/...`。"
        ),
        openapi_tags=tags_metadata,
    )

    app.include_router(api_router)
    app.include_router(api_router_v2)
    return app


app = create_app()
