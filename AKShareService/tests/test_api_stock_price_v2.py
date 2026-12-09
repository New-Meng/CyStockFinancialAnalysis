"""v2 日线行情接口测试：用 dependency_overrides 换掉 tushare client，全流程不联网。"""

from __future__ import annotations

import unittest

import pandas as pd
from fastapi.testclient import TestClient

from app.api.deps import get_stock_service_v2
from app.main import app
from app.providers.tushare.client import DailyParams, TuShareClientError
from app.services.v2.stock_service_v2 import StockServiceV2

PATH = "/api/v2/stocks/get-stock-price"


def _daily_df() -> pd.DataFrame:
    # 一行 = 一只股票的一个交易日
    return pd.DataFrame(
        [
            {
                "ts_code": "600519.SH",
                "trade_date": "20261208",
                "open": 1535.0,
                "high": 1535.0,
                "low": 1502.0,
                "close": 1502.0,
                "pre_close": 1532.88,
                "change": -30.88,
                "pct_chg": -2.0145,
                "vol": 40334.79,
                "amount": 6113999.599,
                "ah_vol": None,          # 盘后成交默认不返回，空值不输出
                "ah_amount": None,
            },
            {
                "ts_code": "000001.SZ",
                "trade_date": "20261208",
                "open": 12.16,
                "high": 12.35,
                "low": 12.08,
                "close": 12.19,
                "pre_close": 12.18,
                "change": 0.01,
                "pct_chg": 0.0821,
                "vol": 1408085.08,
                "amount": 1720924.0,
                "ah_vol": None,
                "ah_amount": None,
            },
        ]
    )


class _FakeTuShareClient:
    """假 client：记录收到的参数，按预设返回或抛错。"""

    def __init__(self, df: pd.DataFrame | None = None, error: Exception | None = None):
        self._df = _daily_df() if df is None else df
        self._error = error
        self.last_params: DailyParams | None = None

    def fetch_daily(self, params: DailyParams) -> pd.DataFrame:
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
        # tushare 的 daily 不传条件是「最近一个交易日 × 全市场」，是同步当日行情的主用法
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH)

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["msg"], "获取日线行情成功")
        self.assertEqual(body["data"]["total"], 2)
        self.assertFalse(body["data"]["truncated"])

        first = body["data"]["items"][0]
        self.assertEqual(first["ts_code"], "600519.SH")
        self.assertEqual(first["trade_date"], "20261208")
        self.assertEqual(first["close"], 1502.0)
        self.assertEqual(first["pct_chg"], -2.0145)
        self.assertEqual(first["vol"], 40334.79)
        # 盘后成交为空，不输出 null
        self.assertNotIn("ah_vol", first)
        self.assertNotIn("ah_amount", first)

        self.assertIsNone(fake.last_params.ts_code)
        self.assertIsNone(fake.last_params.trade_date)

    def test_交易日期透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(PATH, params={"trade_date": "20261208"})

        self.assertEqual(fake.last_params.trade_date, "20261208")
        self.assertIsNone(fake.last_params.ts_code)

    def test_单股区间查询透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(
            PATH,
            params={
                "ts_code": "600519.SH",
                "start_date": "20261201",
                "end_date": "20261208",
            },
        )

        self.assertEqual(fake.last_params.ts_code, "600519.SH")
        self.assertEqual(fake.last_params.start_date, "20261201")
        self.assertEqual(fake.last_params.end_date, "20261208")
        self.assertIsNone(fake.last_params.trade_date)

    def test_日期区间颠倒返回400(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(
            PATH, params={"start_date": "20261208", "end_date": "20261201"}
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
        # tushare daily 单次上限 6000 行，达到即认为可能被截断（跨多日 × 全市场）
        self._override(
            _FakeTuShareClient(df=pd.DataFrame({"ts_code": ["600519.SH"] * 6000}))
        )

        response = self.client.get(
            PATH, params={"start_date": "20260101", "end_date": "20261208"}
        )

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 6000)
        self.assertTrue(body["data"]["truncated"])

    def test_tushare报错返回502并透出原因(self) -> None:
        self._override(
            _FakeTuShareClient(
                error=TuShareClientError("tushare 查询日线行情失败：频次超限")
            )
        )

        response = self.client.get(PATH, params={"trade_date": "20261208"})

        self.assertEqual(response.status_code, 502)
        self.assertIn("频次超限", response.json()["detail"])


if __name__ == "__main__":
    unittest.main()
