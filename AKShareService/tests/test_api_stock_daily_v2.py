"""v2 历史日线接口测试：用 dependency_overrides 换掉 tushare client，全流程不联网。"""

from __future__ import annotations

import unittest

import pandas as pd
from fastapi.testclient import TestClient

from app.api.deps import get_stock_service_v2
from app.main import app
from app.providers.tushare.client import (
    DAILY_FIELDS,
    DailyParams,
    TuShareClientError,
)
from app.schemas.v2.stock import DailyPriceItem
from app.services.v2.stock_service_v2 import StockServiceV2

PATH = "/api/v2/stocks/get-stock-daily"


def _daily_df() -> pd.DataFrame:
    # 一行 = 一只股票的一个交易日
    return pd.DataFrame(
        [
            {
                "ts_code": "600519.SH",
                "trade_date": "20261209",
                "open": 1500.0,
                "high": 1520.5,
                "low": 1495.0,
                "close": 1515.0,
                "pre_close": 1498.0,
                "change": 17.0,
                "pct_chg": 1.13,
                "vol": 32100.5,
                "amount": 4860000.0,
                "ah_vol": 120.0,
                "ah_amount": 18180.0,
            },
            {
                "ts_code": "600519.SH",
                "trade_date": "20261208",
                "open": 1488.0,
                "high": 1502.0,
                "low": 1480.0,
                "close": 1498.0,
                "pre_close": 1490.0,
                "change": 8.0,
                "pct_chg": 0.54,
                "vol": 29800.0,
                "amount": 4450000.0,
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


class StockDailyApiV2Test(unittest.TestCase):
    def setUp(self) -> None:
        self.client = TestClient(app)

    def _override(self, fake: _FakeTuShareClient) -> None:
        app.dependency_overrides[get_stock_service_v2] = lambda: StockServiceV2(
            client=fake
        )

    def tearDown(self) -> None:
        app.dependency_overrides.clear()

    def test_按ts_code与区间返回历史日线(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(
            PATH,
            params={
                "ts_code": "600519.SH",
                "start_date": "20260101",
                "end_date": "20261210",
            },
        )

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["msg"], "获取历史日线成功")
        self.assertEqual(body["data"]["total"], 2)
        self.assertFalse(body["data"]["truncated"])

        first = body["data"]["items"][0]
        self.assertEqual(first["ts_code"], "600519.SH")
        self.assertEqual(first["trade_date"], "20261209")
        self.assertEqual(first["close"], 1515.0)
        self.assertEqual(first["pct_chg"], 1.13)
        self.assertEqual(first["vol"], 32100.5)
        # 盘后成交量额必须返回
        self.assertEqual(first["ah_vol"], 120.0)
        self.assertEqual(first["ah_amount"], 18180.0)

        # 空值不输出 null
        second = body["data"]["items"][1]
        self.assertNotIn("ah_vol", second)
        self.assertNotIn("ah_amount", second)

        self.assertEqual(fake.last_params.ts_code, "600519.SH")
        self.assertEqual(fake.last_params.start_date, "20260101")
        self.assertEqual(fake.last_params.end_date, "20261210")
        self.assertIsNone(fake.last_params.trade_date)
        # 显式请求了 ah_vol / ah_amount
        self.assertEqual(fake.last_params.fields, DAILY_FIELDS)
        self.assertIn("ah_vol", fake.last_params.fields)
        self.assertIn("ah_amount", fake.last_params.fields)

    def test_trade_date等入参透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(PATH, params={"trade_date": "20261209"})

        self.assertEqual(fake.last_params.trade_date, "20261209")
        self.assertIsNone(fake.last_params.ts_code)
        self.assertIsNone(fake.last_params.start_date)
        self.assertIsNone(fake.last_params.end_date)

    def test_区间颠倒返回400(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(
            PATH,
            params={
                "ts_code": "600519.SH",
                "start_date": "20261231",
                "end_date": "20260101",
            },
        )

        self.assertEqual(response.status_code, 400)
        self.assertIn("start_date 不能晚于 end_date", response.json()["detail"])
        self.assertIsNone(fake.last_params)

    def test_空表返回空列表而非报错(self) -> None:
        self._override(_FakeTuShareClient(df=pd.DataFrame()))

        response = self.client.get(PATH, params={"trade_date": "20261209"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 0)
        self.assertEqual(body["data"]["items"], [])
        self.assertFalse(body["data"]["truncated"])

    def test_触及单次上限时标记truncated(self) -> None:
        self._override(
            _FakeTuShareClient(
                df=pd.DataFrame({"ts_code": ["600519.SH"] * 6000})
            )
        )

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 6000)
        self.assertTrue(body["data"]["truncated"])

    def test_tushare报错返回502并透出原因(self) -> None:
        self._override(
            _FakeTuShareClient(
                error=TuShareClientError("tushare 查询历史日线失败：频次超限")
            )
        )

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 502)
        self.assertIn("频次超限", response.json()["detail"])

    def test_schema字段覆盖文档13个字段(self) -> None:
        expected_fields = {
            "ts_code", "trade_date", "open", "high", "low", "close",
            "pre_close", "change", "pct_chg", "vol", "amount",
            "ah_vol", "ah_amount",
        }
        self.assertEqual(set(DailyPriceItem.model_fields.keys()), expected_fields)


if __name__ == "__main__":
    unittest.main()
