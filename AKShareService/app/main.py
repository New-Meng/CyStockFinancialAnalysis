from fastapi import FastAPI
from fastapi.openapi.docs import get_swagger_ui_html
from fastapi.responses import HTMLResponse

from app.api.v1.router import api_router
from app.api.v2.router import api_router_v2

# Swagger UI 静态资源地址：默认走 cdn.jsdelivr.net，国内访问常卡到打不开页面（白屏/转圈）。
# 改用 npmmirror，实测 1.45MB 的 bundle 约 2s 下完；版本号写死，避免上游升级导致页面结构变化。
_SWAGGER_ASSET = "https://registry.npmmirror.com/swagger-ui-dist/5.17.14/files"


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
        # 关掉内置 /docs，改用下面自定义的文档页（只为替换 CDN 资源地址）
        docs_url=None,
    )

    # 自定义 /docs：内容和 FastAPI 默认页一致，只是把 JS/CSS/favicon 换成国内可达的镜像
    @app.get("/docs", include_in_schema=False)
    def custom_docs() -> HTMLResponse:
        return get_swagger_ui_html(
            openapi_url=app.openapi_url,
            title=f"{app.title} - Swagger UI",
            swagger_js_url=f"{_SWAGGER_ASSET}/swagger-ui-bundle.js",
            swagger_css_url=f"{_SWAGGER_ASSET}/swagger-ui.css",
            swagger_favicon_url=f"{_SWAGGER_ASSET}/favicon-32x32.png",
        )

    app.include_router(api_router)
    app.include_router(api_router_v2)
    return app


app = create_app()
