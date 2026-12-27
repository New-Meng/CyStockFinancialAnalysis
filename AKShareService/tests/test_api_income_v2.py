"""v2 利润表接口测试：用 dependency_overrides 换掉 tushare client，全流程不联网。"""

from __future__ import annotations

import unittest

import pandas as pd
from fastapi.testclient import TestClient

from app.api.deps import get_stock_service_v2
from app.main import app
from app.providers.tushare.client import IncomeParams, TuShareClientError
from app.services.v2.stock_service_v2 import StockServiceV2

PATH = "/api/v2/stocks/get-income-statement"


def _income_df() -> pd.DataFrame:
    # 一行 = 一只股票一个报告期的一种报表类型
    return pd.DataFrame(
        [
            {
                "ts_code": "600519.SH",
                "ann_date": "20261024",
                "f_ann_date": "20261024",
                "end_date": "20260930",
                "report_type": "1",
                "comp_type": "1",
                "end_type": "3",
                "basic_eps": 51.53,
                "diluted_eps": None,
                "total_revenue": 1.3e11,
                "revenue": 1.3e11,
                "operate_profit": 8.5e10,
                "total_profit": 8.6e10,
                "income_tax": 2.1e10,
                "n_income": 6.5e10,
                "n_income_attr_p": 6.48e10,
                "update_flag": "1",
            },
            {
                "ts_code": "600519.SH",
                "ann_date": "20261024",
                "f_ann_date": "20261024",
                "end_date": "20260331",
                "report_type": "1",
                "comp_type": "1",
                "end_type": "1",
                "basic_eps": 15.2,
                "total_revenue": 5.1e10,
                "revenue": 5.1e10,
                "n_income": 2.6e10,
                "n_income_attr_p": 2.59e10,
                "update_flag": "1",
            },
        ]
    )


class _FakeTuShareClient:
    """假 client：记录收到的参数，按预设返回或抛错。"""

    def __init__(self, df: pd.DataFrame | None = None, error: Exception | None = None):
        self._df = _income_df() if df is None else df
        self._error = error
        self.last_params: IncomeParams | None = None

    def fetch_income(self, params: IncomeParams) -> pd.DataFrame:
        if self._error is not None:
            raise self._error
        self.last_params = params
        return self._df


class IncomeStatementApiV2Test(unittest.TestCase):
    def setUp(self) -> None:
        self.client = TestClient(app)

    def _override(self, fake: _FakeTuShareClient) -> None:
        app.dependency_overrides[get_stock_service_v2] = lambda: StockServiceV2(
            client=fake
        )

    def tearDown(self) -> None:
        app.dependency_overrides.clear()

    def test_按ts_code返回利润表(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["msg"], "获取利润表成功")
        self.assertEqual(body["data"]["total"], 2)
        self.assertFalse(body["data"]["truncated"])

        first = body["data"]["items"][0]
        self.assertEqual(first["ts_code"], "600519.SH")
        self.assertEqual(first["end_date"], "20260930")
        self.assertEqual(first["report_type"], "1")
        self.assertEqual(first["basic_eps"], 51.53)
        self.assertEqual(first["n_income_attr_p"], 6.48e10)
        # 空值不输出 null
        self.assertNotIn("diluted_eps", first)
        self.assertNotIn("rd_exp", first)

        self.assertEqual(fake.last_params.ts_code, "600519.SH")
        self.assertIsNone(fake.last_params.period)
        self.assertIsNone(fake.last_params.start_date)
        self.assertIsNone(fake.last_params.end_date)
        self.assertIsNone(fake.last_params.report_type)

    def test_period透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(
            PATH,
            params={
                "ts_code": "600519.SH",
                "period": "20250930",
                "report_type": "2",
            },
        )

        self.assertEqual(fake.last_params.ts_code, "600519.SH")
        self.assertEqual(fake.last_params.period, "20250930")
        self.assertIsNone(fake.last_params.start_date)
        self.assertIsNone(fake.last_params.end_date)
        self.assertEqual(fake.last_params.report_type, "2")

    def test_报告期区间与报表类型透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(
            PATH,
            params={
                "ts_code": "600519.SH",
                "start_date": "20260101",
                "end_date": "20261231",
                "report_type": "2",
            },
        )

        self.assertEqual(fake.last_params.ts_code, "600519.SH")
        self.assertEqual(fake.last_params.start_date, "20260101")
        self.assertEqual(fake.last_params.end_date, "20261231")
        self.assertEqual(fake.last_params.report_type, "2")

    def test_缺少ts_code返回422(self) -> None:
        # ts_code 是必填 Query 参数，缺省由 FastAPI 直接拦掉，不会打上游
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH)

        self.assertEqual(response.status_code, 422)
        self.assertIsNone(fake.last_params)

    def test_ts_code为空白返回400(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH, params={"ts_code": "   "})

        self.assertEqual(response.status_code, 400)
        self.assertIn("ts_code 不能为空", response.json()["detail"])
        self.assertIsNone(fake.last_params)

    def test_report_type只允许1和2(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(
            PATH, params={"ts_code": "600519.SH", "report_type": "3"}
        )

        self.assertEqual(response.status_code, 400)
        self.assertIn("report_type 只支持 1", response.json()["detail"])
        # 参数不合法时不应该真的打上游
        self.assertIsNone(fake.last_params)

    def test_报告期区间颠倒返回400(self) -> None:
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

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 0)
        self.assertEqual(body["data"]["items"], [])
        self.assertFalse(body["data"]["truncated"])

    def test_触及单次上限时标记truncated(self) -> None:
        self._override(
            _FakeTuShareClient(
                df=pd.DataFrame({"ts_code": ["600519.SH"] * 10000})
            )
        )

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 10000)
        self.assertTrue(body["data"]["truncated"])

    def test_tushare报错返回502并透出原因(self) -> None:
        self._override(
            _FakeTuShareClient(
                error=TuShareClientError("tushare 查询利润表失败：频次超限")
            )
        )

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 502)
        self.assertIn("频次超限", response.json()["detail"])


if __name__ == "__main__":
    unittest.main()
