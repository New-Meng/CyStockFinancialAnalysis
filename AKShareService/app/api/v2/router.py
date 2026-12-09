from fastapi import APIRouter

from app.api.v2.endpoints import health, stock

# 变量名与 main.py 中的导入保持一致，避免 import 名字对不上
api_router_v2 = APIRouter(prefix="/api/v2")
api_router_v2.include_router(health.router)
api_router_v2.include_router(stock.router)
