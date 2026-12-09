"""FastAPI 依赖装配。"""

from __future__ import annotations

from app.providers.akshare.client import AKShareClient
from app.providers.tushare.client import TuShareClient
from app.services.v1.stock_service import StockService
from app.services.v2.stock_service_v2 import StockServiceV2


def get_stock_service() -> StockService:
    return StockService(client=AKShareClient())


def get_stock_service_v2() -> StockServiceV2:
    return StockServiceV2(client=TuShareClient())
