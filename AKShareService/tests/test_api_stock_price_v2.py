"""v2 每日指标接口测试（tushare daily_basic）：换掉 tushare client，全流程不联网。"""

from __future__ import annotations

import unittest

import pandas as pd
from fastapi.testclient import TestClient

from app.api.deps import get_stock_service_v2
from app.main import app
from app.providers.tushare.client import DailyBasicParams, TuShareClientError
from app.services.v2.stock_service_v2 import StockServiceV2

PATH = "/api/v2/stocks/get-stock-price"


def _daily_basic_df() -> pd.DataFrame:
    # 一行 = 一只股票的一个交易日；daily_basic 只有收盘价 + 估值/股本指标
    return pd.DataFrame(
        [
            {
                "ts_code": "600519.SH",
                "trade_date": "20261209",
                "close": 1502.0,
                "turnover_rate": 0.3214,
                "turnover_rate_f": 0.4102,
                "volume_ratio": 0.86,
                "pe": 21.53,
                "pe_ttm": 20.87,
                "pb": 7.12,
                "ps": 9.88,
                "ps_ttm": 9.65,
                "dv_ratio": 1.87,
                "dv_ttm": 1.93,
                "total_share": 125619.78,
                "float_share": 125619.78,
                "free_share": 98765.43,
                "total_mv": 18868000.0,
                "circ_mv": 18868000.0,
            },
            {
                "ts_code": "000001.SZ",
                "trade_date": "20261209",
                "close": 12.19,
                "turnover_rate": 0.72,
                "turnover_rate_f": None,   # 空值不输出
                "volume_ratio": 1.02,
                "pe": None,               # 亏损股 PE 为空（不是 0）
                "pe_ttm": None,
                "pb": 0.58,
                "ps": 1.31,
                "ps_ttm": 1.28,
                "dv_ratio": 4.92,
                "dv_ttm": 5.01,
                "total_share": 1940592.17,
                "float_share": 1940500.0,
                "free_share": 1500000.0,
                "total_mv": 23655800.0,
                "circ_mv": 23654000.0,
            },
        ]
    )


class _FakeTuShareClient:
    """假 client：记录收到的参数，按预设返回或抛错。"""

    def __init__(self, df: pd.DataFrame | None = None, error: Exception | None = None):
        self._df = _daily_basic_df() if df is None else df
        self._error = error
        self.last_params: DailyBasicParams | None = None

    def fetch_daily_basic(self, params: DailyBasicParams) -> pd.DataFrame:
        if self._error is not None:
            raise self._error
        self.last_params = params
        return self._df


class StockPriceApiV2Test(unittest.TestCase):
    def setUp(self) -> None:
        self.client = TestClient(app)

    def _override(self, fake: _FakeTuShareClient) -> None:
        app.dependency_overrides[get_stock_service_v2] = lambda: StockServiceV2(
            client=fake
        )

    def tearDown(self) -> None:
        app.dependency_overrides.clear()

    def test_不传参数取最近交易日全市场(self) -> None:
        # daily_basic 不传条件是「最近一个交易日 × 全市场」，是同步当日数据的主用法
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH)

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["msg"], "获取每日指标成功")
        self.assertEqual(body["data"]["total"], 2)
        self.assertFalse(body["data"]["truncated"])

        first = body["data"]["items"][0]
        self.assertEqual(first["ts_code"], "600519.SH")
        self.assertEqual(first["trade_date"], "20261209")
        self.assertEqual(first["close"], 1502.0)
        self.assertEqual(first["turnover_rate"], 0.3214)
        self.assertEqual(first["pe"], 21.53)
        self.assertEqual(first["pb"], 7.12)
        # 股本与市值是「万股 / 万元」口径，接口不做换算
        self.assertEqual(first["total_share"], 125619.78)
        self.assertEqual(first["total_mv"], 18868000.0)
        # 日线字段已不在本接口的返回里
        self.assertNotIn("open", first)
        self.assertNotIn("vol", first)

        self.assertIsNone(fake.last_params.ts_code)
        self.assertIsNone(fake.last_params.trade_date)

    def test_亏损股空值不输出null(self) -> None:
        self._override(_FakeTuShareClient())

        response = self.client.get(PATH, params={"ts_code": "000001.SZ"})

        second = response.json()["data"]["items"][1]
        # 亏损股 PE 为空 → 不输出键，而不是 null 或 0
        self.assertNotIn("pe", second)
        self.assertNotIn("pe_ttm", second)
        self.assertNotIn("turnover_rate_f", second)

    def test_交易日期透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(PATH, params={"trade_date": "20261209"})

        self.assertEqual(fake.last_params.trade_date, "20261209")
        self.assertIsNone(fake.last_params.ts_code)

    def test_单股区间查询透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(
            PATH,
            params={
                "ts_code": "600519.SH",
                "start_date": "20261201",
                "end_date": "20261209",
            },
        )

        self.assertEqual(fake.last_params.ts_code, "600519.SH")
        self.assertEqual(fake.last_params.start_date, "20261201")
        self.assertEqual(fake.last_params.end_date, "20261209")
        self.assertIsNone(fake.last_params.trade_date)

    def test_日期区间颠倒返回400(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(
            PATH, params={"start_date": "20261209", "end_date": "20261201"}
        )

        self.assertEqual(response.status_code, 400)
        self.assertIn("start_date 不能晚于 end_date", response.json()["detail"])
        # 参数不合法时不应该真的打上游
        self.assertIsNone(fake.last_params)

    def test_非交易日返回空列表而非报错(self) -> None:
        # trade_date 落在非交易日时 tushare 返回空表，不是错误
        self._override(_FakeTuShareClient(df=pd.DataFrame()))

        response = self.client.get(PATH, params={"trade_date": "20260815"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 0)
        self.assertEqual(body["data"]["items"], [])
        self.assertFalse(body["data"]["truncated"])

    def test_触及单次上限时标记truncated(self) -> None:
        # daily_basic 单次上限 6000 行，跨 2 天以上的全市场区间就会触顶
        self._override(
            _FakeTuShareClient(df=pd.DataFrame({"ts_code": ["600519.SH"] * 6000}))
        )

        response = self.client.get(
            PATH, params={"start_date": "20260101", "end_date": "20261209"}
        )

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 6000)
        self.assertTrue(body["data"]["truncated"])

    def test_tushare报错返回502并透出原因(self) -> None:
        self._override(
            _FakeTuShareClient(
                error=TuShareClientError("tushare 查询每日指标失败：频次超限")
            )
        )

        response = self.client.get(PATH, params={"trade_date": "20261209"})

        self.assertEqual(response.status_code, 502)
        self.assertIn("频次超限", response.json()["detail"])


if __name__ == "__main__":
    unittest.main()
