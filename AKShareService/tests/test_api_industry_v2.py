"""v2 申万行业接口测试：用 dependency_overrides 换掉 tushare client，全流程不联网。"""

from __future__ import annotations

import unittest

import pandas as pd
from fastapi.testclient import TestClient

from app.api.deps import get_stock_service_v2
from app.main import app
from app.providers.tushare.client import (
    INDUSTRY_CLASSIFY_SRC,
    IndustryClassifyParams,
    IndustryMemberParams,
    TuShareClient,
    TuShareClientError,
)
from app.schemas.v2.stock import IndustryClassifyItem, IndustryMemberItem
from app.services.v2.stock_service_v2 import StockServiceV2

CLASSIFY_PATH = "/api/v2/stocks/get-industry-classify"
MEMBER_PATH = "/api/v2/stocks/get-industry-member"


def _classify_df() -> pd.DataFrame:
    return pd.DataFrame(
        [
            {
                "index_code": "801010.SI",
                "industry_name": "农林牧渔",
                "level": "L1",
                "industry_code": "110000",
                "is_pub": "Y",
                "parent_code": None,
            },
            {
                "index_code": "801011.SI",
                "industry_name": "林业",
                "level": "L2",
                "industry_code": "110100",
                "is_pub": "Y",
                "parent_code": "801010.SI",
            },
        ]
    )


def _member_df() -> pd.DataFrame:
    return pd.DataFrame(
        [
            {
                "l1_code": "801010.SI",
                "l1_name": "农林牧渔",
                "l2_code": "801011.SI",
                "l2_name": "林业",
                "l3_code": "801011.SI",
                "l3_name": "林业",
                "ts_code": "600519.SH",
                "name": "贵州茅台",
                "in_date": "20210101",
                "out_date": None,
                "is_new": "Y",
            },
            {
                "l1_code": "801010.SI",
                "l1_name": "农林牧渔",
                "l2_code": "801011.SI",
                "l2_name": "林业",
                "l3_code": "801011.SI",
                "l3_name": "林业",
                "ts_code": "000001.SZ",
                "name": "平安银行",
                "in_date": "20150101",
                "out_date": "20201231",
                "is_new": "N",
            },
        ]
    )


class _FakeTuShareClient:
    """假 client：记录收到的参数，按预设返回或抛错。"""

    def __init__(
        self,
        classify_df: pd.DataFrame | None = None,
        member_df: pd.DataFrame | None = None,
        error: Exception | None = None,
    ):
        self._classify_df = _classify_df() if classify_df is None else classify_df
        self._member_df = _member_df() if member_df is None else member_df
        self._error = error
        self.last_classify_params: IndustryClassifyParams | None = None
        self.last_member_params: IndustryMemberParams | None = None

    def fetch_industry_classify(self, params: IndustryClassifyParams) -> pd.DataFrame:
        if self._error is not None:
            raise self._error
        self.last_classify_params = params
        return self._classify_df

    def fetch_industry_member(self, params: IndustryMemberParams) -> pd.DataFrame:
        if self._error is not None:
            raise self._error
        self.last_member_params = params
        return self._member_df


class _FakePro:
    """假 tushare pro 对象：记录 index_classify 收到的 kwargs。"""

    def __init__(self) -> None:
        self.kwargs: dict[str, object] | None = None

    def index_classify(self, **kwargs: object) -> pd.DataFrame:
        self.kwargs = kwargs
        return pd.DataFrame()


class IndustryClassifyClientTest(unittest.TestCase):
    """tushare 调用层单测：分类版本必须固定传 SW2021。"""

    def test_固定传SW2021版本(self) -> None:
        client = TuShareClient.__new__(TuShareClient)
        fake_pro = _FakePro()
        client._pro = fake_pro  # type: ignore[assignment]

        df = client.fetch_industry_classify(
            IndustryClassifyParams(level="L1", parent_code="801010.SI")
        )

        self.assertTrue(df.empty)
        self.assertEqual(
            fake_pro.kwargs,
            {"level": "L1", "parent_code": "801010.SI", "src": INDUSTRY_CLASSIFY_SRC},
        )
        self.assertEqual(INDUSTRY_CLASSIFY_SRC, "SW2021")


class IndustryApiV2Test(unittest.TestCase):
    def setUp(self) -> None:
        self.client = TestClient(app)

    def _override(self, fake: _FakeTuShareClient) -> None:
        app.dependency_overrides[get_stock_service_v2] = lambda: StockServiceV2(
            client=fake
        )

    def tearDown(self) -> None:
        app.dependency_overrides.clear()

    # —— 申万行业分类 ——

    def test_返回申万行业分类(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(CLASSIFY_PATH)

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["msg"], "获取申万行业分类成功")
        self.assertEqual(body["data"]["total"], 2)
        self.assertFalse(body["data"]["truncated"])

        first = body["data"]["items"][0]
        self.assertEqual(first["index_code"], "801010.SI")
        self.assertEqual(first["industry_name"], "农林牧渔")
        self.assertEqual(first["level"], "L1")
        self.assertEqual(first["is_pub"], "Y")
        # parent_code 为空不输出 null
        self.assertNotIn("parent_code", first)

        self.assertIsNone(fake.last_classify_params.index_code)
        self.assertIsNone(fake.last_classify_params.level)
        self.assertIsNone(fake.last_classify_params.parent_code)

    def test_分类入参透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(
            CLASSIFY_PATH,
            params={
                "index_code": "801010.SI",
                "level": "l2",
                "parent_code": "801010.SI",
            },
        )

        self.assertEqual(fake.last_classify_params.index_code, "801010.SI")
        # level 统一转大写
        self.assertEqual(fake.last_classify_params.level, "L2")
        self.assertEqual(fake.last_classify_params.parent_code, "801010.SI")

    def test_分类level非法返回400(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(CLASSIFY_PATH, params={"level": "L4"})

        self.assertEqual(response.status_code, 400)
        self.assertIn("level 只支持", response.json()["detail"])
        self.assertIsNone(fake.last_classify_params)

    def test_分类空表返回空列表(self) -> None:
        self._override(_FakeTuShareClient(classify_df=pd.DataFrame()))

        response = self.client.get(CLASSIFY_PATH)

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 0)
        self.assertEqual(body["data"]["items"], [])
        self.assertFalse(body["data"]["truncated"])

    def test_分类上游报错返回502(self) -> None:
        self._override(
            _FakeTuShareClient(
                error=TuShareClientError("tushare 查询申万行业分类失败：频次超限")
            )
        )

        response = self.client.get(CLASSIFY_PATH)

        self.assertEqual(response.status_code, 502)
        self.assertIn("频次超限", response.json()["detail"])

    # —— 申万行业成分 ——

    def test_返回申万行业成分(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(MEMBER_PATH, params={"l1_code": "801010.SI"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["msg"], "获取申万行业成分成功")
        self.assertEqual(body["data"]["total"], 2)
        self.assertFalse(body["data"]["truncated"])

        first = body["data"]["items"][0]
        self.assertEqual(first["l1_code"], "801010.SI")
        self.assertEqual(first["l1_name"], "农林牧渔")
        self.assertEqual(first["l3_name"], "林业")
        self.assertEqual(first["ts_code"], "600519.SH")
        self.assertEqual(first["in_date"], "20210101")
        self.assertEqual(first["is_new"], "Y")
        # out_date 为空不输出 null
        self.assertNotIn("out_date", first)

        self.assertEqual(fake.last_member_params.l1_code, "801010.SI")
        self.assertIsNone(fake.last_member_params.l2_code)
        self.assertIsNone(fake.last_member_params.l3_code)
        self.assertIsNone(fake.last_member_params.ts_code)
        self.assertIsNone(fake.last_member_params.is_new)

    def test_成分入参透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(
            MEMBER_PATH,
            params={
                "l1_code": "801010.SI",
                "l2_code": "801011.SI",
                "l3_code": "801011.SI",
                "ts_code": "600519.SH",
                "is_new": "y",
            },
        )

        self.assertEqual(fake.last_member_params.l1_code, "801010.SI")
        self.assertEqual(fake.last_member_params.l2_code, "801011.SI")
        self.assertEqual(fake.last_member_params.l3_code, "801011.SI")
        self.assertEqual(fake.last_member_params.ts_code, "600519.SH")
        # is_new 统一转大写
        self.assertEqual(fake.last_member_params.is_new, "Y")

    def test_成分is_new非法返回400(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(MEMBER_PATH, params={"is_new": "X"})

        self.assertEqual(response.status_code, 400)
        self.assertIn("is_new 只支持", response.json()["detail"])
        self.assertIsNone(fake.last_member_params)

    def test_成分空表返回空列表(self) -> None:
        self._override(_FakeTuShareClient(member_df=pd.DataFrame()))

        response = self.client.get(MEMBER_PATH)

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 0)
        self.assertEqual(body["data"]["items"], [])
        self.assertFalse(body["data"]["truncated"])

    def test_成分触及上限标记truncated(self) -> None:
        self._override(
            _FakeTuShareClient(
                member_df=pd.DataFrame({"ts_code": ["600519.SH"] * 10000})
            )
        )

        response = self.client.get(MEMBER_PATH)

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 10000)
        self.assertTrue(body["data"]["truncated"])

    def test_成分上游报错返回502(self) -> None:
        self._override(
            _FakeTuShareClient(
                error=TuShareClientError("tushare 查询申万行业成分失败：频次超限")
            )
        )

        response = self.client.get(MEMBER_PATH)

        self.assertEqual(response.status_code, 502)
        self.assertIn("频次超限", response.json()["detail"])

    def test_schema字段与文档一致(self) -> None:
        self.assertEqual(
            set(IndustryClassifyItem.model_fields.keys()),
            {"index_code", "industry_name", "level", "industry_code", "is_pub", "parent_code"},
        )
        self.assertEqual(
            set(IndustryMemberItem.model_fields.keys()),
            {
                "l1_code", "l1_name", "l2_code", "l2_name", "l3_code", "l3_name",
                "ts_code", "name", "in_date", "out_date", "is_new",
            },
        )


if __name__ == "__main__":
    unittest.main()
