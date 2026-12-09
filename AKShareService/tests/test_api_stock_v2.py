"""v2 接口层冒烟测试：用 dependency_overrides 换掉 tushare client，全流程不联网。"""

from __future__ import annotations

import unittest

import pandas as pd
from fastapi.testclient import TestClient

from app.api.deps import get_stock_service_v2
from app.main import app
from app.providers.tushare.client import FinaIndicatorParams, TuShareClientError
from app.services.v2.stock_service_v2 import StockServiceV2


def _indicator_df() -> pd.DataFrame:
    # 全市场：一个报告期下有多只股票，一行 = 一只股票的一期
    return pd.DataFrame(
        [
            {
                "ts_code": "600519.SH",
                "ann_date": "20251031",
                "end_date": "20250930",
                "eps": 51.53,
                "bps": 216.9496,
                "roe": 24.47,
            },
            {
                "ts_code": "000001.SZ",
                "ann_date": "20251025",
                "end_date": "20250930",
                "eps": 1.24,
                "bps": None,          # 空值不输出
                "roe": 8.1,
            },
        ]
    )


class _FakeTuShareClient:
    """假 client：记录收到的参数，按预设返回或抛错。"""

    def __init__(self, df: pd.DataFrame | None = None, error: Exception | None = None):
        self._df = _indicator_df() if df is None else df
        self._error = error
        self.last_params: FinaIndicatorParams | None = None

    def fetch_get_stock_name_code(self) -> pd.DataFrame:
        return pd.DataFrame(
            [{"ts_code": "600519.SH", "symbol": "600519", "name": "贵州茅台"}]
        )

    def fetch_fina_indicator(self, params: FinaIndicatorParams) -> pd.DataFrame:
        if self._error is not None:
            raise self._error
        self.last_params = params
        return self._df


class StockApiV2Test(unittest.TestCase):
    def setUp(self) -> None:
        self.client = TestClient(app)

    def _override(self, fake: _FakeTuShareClient) -> None:
        app.dependency_overrides[get_stock_service_v2] = lambda: StockServiceV2(
            client=fake
        )

    def tearDown(self) -> None:
        app.dependency_overrides.clear()

    def test_按期限返回全市场指标(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(
            "/api/v2/stocks/stock-data-single", params={"period": "20250930"}
        )

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["data"]["total"], 2)
        self.assertFalse(body["data"]["truncated"])
        # 全市场口径没有指定 ts_code，顶层不回显（response_model_exclude_none）
        self.assertNotIn("ts_code", body["data"])
        # 同一个报告期下能区分不同股票
        self.assertEqual(body["data"]["items"][0]["ts_code"], "600519.SH")
        self.assertEqual(body["data"]["items"][1]["ts_code"], "000001.SZ")
        self.assertEqual(body["data"]["items"][0]["eps"], 51.53)
        self.assertEqual(fake.last_params.period, "20250930")
        # 说明这次走的是全市场口径
        self.assertIsNone(fake.last_params.ts_code)

    def test_传ts_code时只查单只股票且不限定期限(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(
            "/api/v2/stocks/stock-data-single", params={"ts_code": "600519.SH"}
        )

        self.assertEqual(response.status_code, 200)
        body = response.json()
        # 单只股票口径：不带任何期限条件也允许，且不触发截断
        self.assertEqual(body["data"]["ts_code"], "600519.SH")
        self.assertFalse(body["data"]["truncated"])
        self.assertEqual(fake.last_params.ts_code, "600519.SH")
        self.assertIsNone(fake.last_params.period)

    def test_ts_code可与期限条件组合(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(
            "/api/v2/stocks/stock-data-single",
            params={"ts_code": "600519.SH", "period": "20250930"},
        )

        self.assertEqual(fake.last_params.ts_code, "600519.SH")
        self.assertEqual(fake.last_params.period, "20250930")

    def test_期限条件透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(
            "/api/v2/stocks/stock-data-single",
            params={
                "ann_date": "20251031",
                "start_date": "20250101",
                "end_date": "20251231",
            },
        )

        self.assertEqual(fake.last_params.ann_date, "20251031")
        self.assertEqual(fake.last_params.start_date, "20250101")
        self.assertEqual(fake.last_params.end_date, "20251231")
        self.assertIsNone(fake.last_params.period)

    def test_fields透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(
            "/api/v2/stocks/stock-data-single",
            params={"period": "20250930", "fields": "ts_code,end_date,rd_exp"},
        )

        self.assertEqual(fake.last_params.fields, "ts_code,end_date,rd_exp")

    def test_fields排除关键列不报错(self) -> None:
        # fields 只取部分列时，连 ts_code / ann_date / end_date 都可能没有，不应触发模型校验失败
        self._override(_FakeTuShareClient(df=pd.DataFrame([{"eps": 1.2}])))

        response = self.client.get(
            "/api/v2/stocks/stock-data-single",
            params={"period": "20250930", "fields": "eps"},
        )

        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json()["data"]["items"], [{"eps": 1.2}])

    def test_缺少查询条件返回400(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get("/api/v2/stocks/stock-data-single")

        self.assertEqual(response.status_code, 400)
        self.assertIn("至少需要一个查询条件", response.json()["detail"])
        # 参数不合法时不应该真的打上游
        self.assertIsNone(fake.last_params)

    def test_日期区间颠倒返回400(self) -> None:
        self._override(_FakeTuShareClient())

        response = self.client.get(
            "/api/v2/stocks/stock-data-single",
            params={"start_date": "20251231", "end_date": "20250101"},
        )

        self.assertEqual(response.status_code, 400)
        self.assertIn("start_date 不能晚于 end_date", response.json()["detail"])

    def test_触及单次上限时标记truncated(self) -> None:
        # tushare 单次上限 12000 行，达到即认为可能被截断
        self._override(
            _FakeTuShareClient(df=pd.DataFrame({"ts_code": ["600519.SH"] * 12000}))
        )

        response = self.client.get(
            "/api/v2/stocks/stock-data-single", params={"period": "20250930"}
        )

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 12000)
        self.assertTrue(body["data"]["truncated"])

    def test_空表返回空列表而非报错(self) -> None:
        self._override(_FakeTuShareClient(df=pd.DataFrame()))

        response = self.client.get(
            "/api/v2/stocks/stock-data-single", params={"period": "20250930"}
        )

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 0)
        self.assertEqual(body["data"]["items"], [])
        self.assertFalse(body["data"]["truncated"])

    def test_tushare报错返回502并透出原因(self) -> None:
        self._override(
            _FakeTuShareClient(
                error=TuShareClientError("tushare 查询关键指标失败：频次超限")
            )
        )

        response = self.client.get(
            "/api/v2/stocks/stock-data-single", params={"period": "20250930"}
        )

        self.assertEqual(response.status_code, 502)
        self.assertIn("频次超限", response.json()["detail"])


if __name__ == "__main__":
    unittest.main()
