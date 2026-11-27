"""FastAPI 依赖装配。"""

from __future__ import annotations

from app.providers.akshare.client import AKShareClient
from app.services.stock_service import StockService


def get_stock_service() -> StockService:
    return StockService(client=AKShareClient())
