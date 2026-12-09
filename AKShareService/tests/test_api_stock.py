"""接口层冒烟测试：用 dependency_overrides 换掉 client，全流程不联网。"""

from __future__ import annotations

import unittest

import pandas as pd
from fastapi.testclient import TestClient

from app.api.deps import get_stock_service
from app.main import app
from app.providers.akshare.client import AKShareClientError
from app.services.v1.stock_service import StockService


def _abstract_df() -> pd.DataFrame:
    return pd.DataFrame(
        [
            {
                "report_date": "2025-12-31",
                "report_name": "2025年报",
                "report_period": "2025-4",
                "quarter_name": "2025四季度",
                "metric_name": "parent_holder_net_profit",
                "value": "5617745000.0000",
                "single": "295760000.0000",
                "yoy": "-0.33318888",
                "mom": "0.11854894",
                "single_yoy": "",
            }
        ]
    )


def _bonus_df() -> pd.DataFrame:
    return pd.DataFrame(
        [
            {
                "报告期": "2025年报",
                "分红方案说明": "10派20元(含税)",
                "实施公告日": "2026-06-01",
            }
        ]
    )


def _price_df() -> pd.DataFrame:
    return pd.DataFrame(
        [
            {
                "date": "2025-01-02",
                "open": 10.1,
                "close": 10.5,
            }
        ]
    )


def _stock_list_df() -> pd.DataFrame:
    return pd.DataFrame(
        [
            {
                "code": "600519",
                "name": "贵州茅台",
                "type": "A",
                "bourse": "sh",
                "bourse_name": "上海证券交易所",
            },
            {
                "code": "920002",
                "name": "北交所样例",
                "type": "A",
                "bourse": "bj",
                "bourse_name": "北京证券交易所",
            },
            {
                "code": "900901",
                "name": "云赛B股",
                "type": "B",
                "bourse": "sh",
                "bourse_name": "上海证券交易所",
            },
        ]
    )


class _FakeClient:
    def __init__(self, error: Exception | None = None) -> None:
        self._error = error

    def fetch_financial_abstract(
        self, symbol: str, indicator: str = "按报告期"
    ) -> pd.DataFrame:
        if self._error is not None:
            raise self._error
        return _abstract_df()

    def fetch_share_out_bonus(self, symbol: str) -> pd.DataFrame:
        if self._error is not None:
            raise self._error
        return _bonus_df()

    def fetch_stock_price(
        self,
        symbol: str,
        start_date: str,
        end_date: str,
        adjust: str = "",
    ) -> pd.DataFrame:
        if self._error is not None:
            raise self._error
        return _price_df()

    def fetch_get_stock_name_code(self) -> pd.DataFrame:
        if self._error is not None:
            raise self._error
        return _stock_list_df()


class StockApiTest(unittest.TestCase):
    def setUp(self) -> None:
        self.client = TestClient(app)

    def tearDown(self) -> None:
        app.dependency_overrides.clear()
        self.client.close()

    def _override(self, error: Exception | None = None) -> None:
        client = _FakeClient(error=error)
        app.dependency_overrides[get_stock_service] = lambda: StockService(
            client=client
        )

    def test_正常返回统一响应体(self) -> None:
        self._override()

        response = self.client.get(
            "/api/v1/stocks/stock-data-single", params={"symbol": "sh600519"}
        )

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["data"]["symbol"], "600519")
        self.assertEqual(body["data"]["indicator"], "按报告期")
        self.assertEqual(
            body["data"]["items"][0]["metric_name"], "parent_holder_net_profit"
        )
        self.assertEqual(body["data"]["meta"]["source"], "akshare")

    def test_股票列表区分AB股与交易所(self) -> None:
        self._override()

        response = self.client.get("/api/v1/stocks/get-stock-list")

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 3)
        first = body["data"]["items"][0]
        self.assertEqual(first["type"], "A")
        self.assertEqual(first["bourse"], "sh")
        self.assertEqual(first["bourse_name"], "上海证券交易所")
        self.assertEqual(body["data"]["items"][1]["bourse"], "bj")
        self.assertEqual(body["data"]["items"][2]["type"], "B")

    def test_非法代码返回400(self) -> None:
        self._override()
        response = self.client.get(
            "/api/v1/stocks/stock-data-single", params={"symbol": "abc"}
        )

        self.assertEqual(response.status_code, 400)

    def test_不支持的市场返回400(self) -> None:
        self._override()

        response = self.client.get(
            "/api/v1/stocks/stock-data-single",
            params={"symbol": "600519", "market": "US"},
        )

        self.assertEqual(response.status_code, 400)

    def test_数据源失败返回502(self) -> None:
        self._override(error=AKShareClientError("上游限流"))

        response = self.client.get(
            "/api/v1/stocks/stock-data-single", params={"symbol": "600519"}
        )

        self.assertEqual(response.status_code, 502)
        self.assertIn("上游限流", response.json()["detail"])

    def test_include_meta为False时不返回meta(self) -> None:
        self._override()

        response = self.client.get(
            "/api/v1/stocks/stock-data-single",
            params={"symbol": "600519", "include_meta": "false"},
        )

        self.assertIsNone(response.json()["data"]["meta"])

    def test_历史分红接口返回成功(self) -> None:
        self._override()

        response = self.client.get(
            "/api/v1/stocks/get-share-out-bonus", params={"symbol": "600519"}
        )

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["data"]["symbol"], "600519")
        self.assertEqual(body["data"]["items"][0]["bonus_plan"], "10派20元(含税)")

    def test_股价接口返回成功(self) -> None:
        self._override()

        response = self.client.get(
            "/api/v1/stocks/get-stock-price",
            params={
                "symbol": "600519",
                "start_date": "2025-01-01",
                "end_date": "2025-01-10",
                "adjust": "",
            },
        )

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["data"]["symbol"], "600519")
        self.assertEqual(body["data"]["start_date"], "20250101")
        self.assertEqual(body["data"]["items"][0]["close"], 10.5)


if __name__ == "__main__":
    unittest.main()
