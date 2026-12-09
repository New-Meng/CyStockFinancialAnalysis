from fastapi import APIRouter

from app.core.response import success_response
from app.schemas.common import HealthResponse

router = APIRouter(prefix="/health", tags=["系统-v2"])


@router.get(
    "",
    response_model=HealthResponse,
    summary="v2接口健康检查",
    description="用于确认当前 FastAPI 服务是否正常启动，可用于网关或调用方存活探测。",
    response_description="返回服务当前状态。",
)
def health() -> HealthResponse:
    return HealthResponse(**success_response(data={"status": "up"}, msg="服务运行正常"))