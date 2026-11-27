from typing import Any

from pydantic import BaseModel, Field


class BaseApiResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["success"])
    data: Any | None = Field(default=None, description="接口返回的业务数据。")


class HealthData(BaseModel):
    status: str = Field(description="服务状态标识。", examples=["up"])


class HealthResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="健康检查说明。", examples=["服务运行正常"])
    data: HealthData = Field(description="健康检查结果。")
