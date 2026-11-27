from fastapi import FastAPI

from app.api.v1.router import api_router


def create_app() -> FastAPI:
    tags_metadata = [
        {
            "name": "系统",
            "description": "系统健康检查和基础可用性接口。",
        },
        {
            "name": "股票",
            "description": "股票数据相关接口。当前先提供演示接口，后续可接入 akshare 实时数据。",
        },
    ]

    app = FastAPI(
        title="AKShare 股票数据服务",
        version="0.1.0",
        summary="为下游服务提供股票数据查询能力的 FastAPI 服务",
        description=(
            "这是一个基于 FastAPI 的股票数据服务。\n\n"
            "你可以在这里查看接口入参、返回结构和示例值，方便下游 Kotlin 服务接入。"
        ),
        openapi_tags=tags_metadata,
    )

    app.include_router(api_router)
    return app


app = create_app()
