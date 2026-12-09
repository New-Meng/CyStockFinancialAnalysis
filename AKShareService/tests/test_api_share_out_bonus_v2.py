"""v2 分红送股接口测试：用 dependency_overrides 换掉 tushare client，全流程不联网。"""

from __future__ import annotations

import unittest

import pandas as pd
from fastapi.testclient import TestClient

from app.api.deps import get_stock_service_v2
from app.main import app
from app.providers.tushare.client import DividendParams, TuShareClientError
from app.services.v2.stock_service_v2 import StockServiceV2

PATH = "/api/v2/stocks/get-share-out-bonus"


def _dividend_df() -> pd.DataFrame:
    # 同一分红年度会有多条进度记录，最终方案看 div_proc='实施' 那条
    return pd.DataFrame(
        [
            {
                "ts_code": "600519.SH",
                "end_date": "20251231",
                "ann_date": "20260328",
                "div_proc": "实施",
                "stk_div": 0.0,
                "stk_bo_rate": None,
                "stk_co_rate": None,
                "cash_div": 23.882,
                "cash_div_tax": 26.535,
                "record_date": "20260619",
                "ex_date": "20260622",
                "pay_date": "20260622",
                "div_listdate": None,
                "imp_ann_date": "20260613",
            },
            {
                "ts_code": "600519.SH",
                "end_date": "20251231",
                "ann_date": "20260328",
                "div_proc": "预案",
                "stk_div": 0.0,
                "stk_bo_rate": None,
                "stk_co_rate": None,
                "cash_div": None,          # 空值不输出
                "cash_div_tax": 26.535,
                "record_date": None,
                "ex_date": None,
                "pay_date": None,
                "div_listdate": None,
                "imp_ann_date": None,
            },
        ]
    )


class _FakeTuShareClient:
    """假 client：记录收到的参数，按预设返回或抛错。"""

    def __init__(self, df: pd.DataFrame | None = None, error: Exception | None = None):
        self._df = _dividend_df() if df is None else df
        self._error = error
        self.last_params: DividendParams | None = None

    def fetch_dividend(self, params: DividendParams) -> pd.DataFrame:
        if self._error is not None:
            raise self._error
        self.last_params = params
        return self._df


class ShareOutBonusApiV2Test(unittest.TestCase):
    def setUp(self) -> None:
        self.client = TestClient(app)

    def _override(self, fake: _FakeTuShareClient) -> None:
        app.dependency_overrides[get_stock_service_v2] = lambda: StockServiceV2(
            client=fake
        )

    def tearDown(self) -> None:
        app.dependency_overrides.clear()

    def test_按ts_code返回分红记录(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["msg"], "获取分红送股数据成功")
        self.assertEqual(body["data"]["total"], 2)
        self.assertFalse(body["data"]["truncated"])

        first = body["data"]["items"][0]
        self.assertEqual(first["ts_code"], "600519.SH")
        self.assertEqual(first["end_date"], "20251231")
        self.assertEqual(first["div_proc"], "实施")
        self.assertEqual(first["cash_div"], 23.882)
        # tushare 没给的列不输出 null
        self.assertNotIn("stk_bo_rate", first)
        self.assertNotIn("div_listdate", first)

        self.assertEqual(fake.last_params.ts_code, "600519.SH")

    def test_公告日透传到client且div_proc本地过滤(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH, params={"ann_date": "20250815", "div_proc": "实施"})

        self.assertEqual(fake.last_params.ann_date, "20250815")
        self.assertIsNone(fake.last_params.ts_code)
        # tushare 不接受 div_proc 入参，改为在返回结果里本地筛选
        body = response.json()
        self.assertEqual(body["data"]["total"], 1)
        self.assertEqual(body["data"]["items"][0]["div_proc"], "实施")

    def test_登记日与除权日透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(
            PATH,
            params={
                "record_date": "20260619",
                "ex_date": "20260622",
                "imp_ann_date": "20260613",
            },
        )

        self.assertEqual(fake.last_params.record_date, "20260619")
        self.assertEqual(fake.last_params.ex_date, "20260622")
        self.assertEqual(fake.last_params.imp_ann_date, "20260613")

    def test_缺少定位条件返回400(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH)

        self.assertEqual(response.status_code, 400)
        self.assertIn("至少需要一个查询条件", response.json()["detail"])
        # 参数不合法时不应该真的打上游
        self.assertIsNone(fake.last_params)

    def test_只传div_proc也返回400(self) -> None:
        # div_proc 只是进度过滤，单独传上游同样报「参数校验失败」
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH, params={"div_proc": "实施"})

        self.assertEqual(response.status_code, 400)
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
        # tushare dividend 单次上限 3000 行，达到即认为可能被截断
        self._override(_FakeTuShareClient(df=pd.DataFrame({"ts_code": ["600519.SH"] * 3000})))

        response = self.client.get(PATH, params={"ann_date": "20250815"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 3000)
        self.assertTrue(body["data"]["truncated"])

    def test_tushare报错返回502并透出原因(self) -> None:
        self._override(
            _FakeTuShareClient(
                error=TuShareClientError("tushare 查询分红送股失败：频次超限")
            )
        )

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 502)
        self.assertIn("频次超限", response.json()["detail"])


if __name__ == "__main__":
    unittest.main()
