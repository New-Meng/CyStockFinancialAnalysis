"""v2 历史股东人数接口测试：用 dependency_overrides 换掉 tushare client，全流程不联网。"""

from __future__ import annotations

import unittest

import pandas as pd
from fastapi.testclient import TestClient

from app.api.deps import get_stock_service_v2
from app.main import app
from app.providers.tushare.client import HolderNumberParams, TuShareClientError
from app.services.v2.stock_service_v2 import StockServiceV2

PATH = "/api/v2/stocks/get-shareholder-total"


def _holder_df() -> pd.DataFrame:
    # 一行 = 一只股票的一个报告期末；holder_num 放在 float 列里模拟 tushare 的 NaN 混排
    return pd.DataFrame(
        [
            {
                "ts_code": "600519.SH",
                "ann_date": "20261031",
                "end_date": "20260930",
                "holder_num": 278364.0,
            },
            {
                "ts_code": "600519.SH",
                "ann_date": "20260815",
                "end_date": "20260630",
                "holder_num": None,       # 空值不输出，也不能导致整包校验失败
            },
        ]
    )


class _FakeTuShareClient:
    """假 client：记录收到的参数，按预设返回或抛错。"""

    def __init__(self, df: pd.DataFrame | None = None, error: Exception | None = None):
        self._df = _holder_df() if df is None else df
        self._error = error
        self.last_params: HolderNumberParams | None = None

    def fetch_stock_holder_number(self, params: HolderNumberParams) -> pd.DataFrame:
        if self._error is not None:
            raise self._error
        self.last_params = params
        return self._df


class ShareholderTotalApiV2Test(unittest.TestCase):
    def setUp(self) -> None:
        self.client = TestClient(app)

    def _override(self, fake: _FakeTuShareClient) -> None:
        app.dependency_overrides[get_stock_service_v2] = lambda: StockServiceV2(
            client=fake
        )

    def tearDown(self) -> None:
        app.dependency_overrides.clear()

    def test_按ts_code返回历史股东人数(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["msg"], "获取股东户数成功")
        self.assertEqual(body["data"]["total"], 2)
        self.assertFalse(body["data"]["truncated"])

        first = body["data"]["items"][0]
        self.assertEqual(first["ts_code"], "600519.SH")
        self.assertEqual(first["ann_date"], "20261031")
        self.assertEqual(first["end_date"], "20260930")
        # tushare 该列常是 float（含空值时整列升级为 float64），输出要还原成整数户数
        self.assertEqual(first["holder_num"], 278364)
        self.assertIsInstance(first["holder_num"], int)
        # 空值不输出 null
        self.assertNotIn("holder_num", body["data"]["items"][1])

        self.assertEqual(fake.last_params.ts_code, "600519.SH")

    def test_截止日期与公告日区间透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(
            PATH,
            params={
                "ts_code": "600519.SH",
                "enddate": "20260930",
                "ann_date": "20261031",
                "start_date": "20261101",
                "end_date": "20261130",
            },
        )

        self.assertEqual(fake.last_params.ts_code, "600519.SH")
        self.assertEqual(fake.last_params.enddate, "20260930")
        self.assertEqual(fake.last_params.ann_date, "20261031")
        self.assertEqual(fake.last_params.start_date, "20261101")
        self.assertEqual(fake.last_params.end_date, "20261130")

    def test_不传参数取全市场最新(self) -> None:
        # tushare 不传条件时返回全市场最新一批（约 5500 行）
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH)

        self.assertEqual(response.status_code, 200)
        self.assertIsNone(fake.last_params.ts_code)
        self.assertIsNone(fake.last_params.enddate)

    def test_公告日区间颠倒返回400(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(
            PATH, params={"start_date": "20261130", "end_date": "20261101"}
        )

        self.assertEqual(response.status_code, 400)
        self.assertIn("start_date 不能晚于 end_date", response.json()["detail"])
        # 参数不合法时不应该真的打上游
        self.assertIsNone(fake.last_params)

    def test_空表返回空列表而非报错(self) -> None:
        self._override(_FakeTuShareClient(df=pd.DataFrame()))

        response = self.client.get(PATH, params={"ts_code": "600519.SH", "enddate": "20200101"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 0)
        self.assertEqual(body["data"]["items"], [])
        self.assertFalse(body["data"]["truncated"])

    def test_触及单次上限时标记truncated(self) -> None:
        # 全市场一次拉不完：实测各种全市场口径都停在 5500 行，达到即认为被截断
        self._override(
            _FakeTuShareClient(df=pd.DataFrame({"ts_code": ["600519.SH"] * 5500}))
        )

        response = self.client.get(PATH)

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 5500)
        self.assertTrue(body["data"]["truncated"])

    def test_tushare报错返回502并透出原因(self) -> None:
        self._override(
            _FakeTuShareClient(
                error=TuShareClientError("tushare 查询股东户数失败：频次超限")
            )
        )

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 502)
        self.assertIn("频次超限", response.json()["detail"])


if __name__ == "__main__":
    unittest.main()
