"""AKShareClient 离线单测：mock akshare 函数，不联网。"""

from __future__ import annotations

import unittest
from unittest.mock import patch

import pandas as pd

from app.providers.akshare.client import AKShareClient, AKShareClientError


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


class AKShareClientTest(unittest.TestCase):
    @patch("app.providers.akshare.client.ak.stock_financial_key_indicator_ths")
    def test_调用关键指标接口(self, mock_func: object) -> None:
        mock_func.return_value = _abstract_df()
        client = AKShareClient()

        df = client.fetch_financial_abstract("600519", indicator="按报告期")

        self.assertEqual(df.iloc[0]["metric_name"], "parent_holder_net_profit")
        mock_func.assert_called_once_with(symbol="600519", indicator="按报告期")

    @patch("app.providers.akshare.client.ak.stock_financial_key_indicator_ths")
    def test_空结果视为失败(self, mock_func: object) -> None:
        mock_func.return_value = pd.DataFrame()
        client = AKShareClient()

        with self.assertRaises(AKShareClientError):
            client.fetch_financial_abstract("600519")

    @patch("app.providers.akshare.client.ak.stock_financial_key_indicator_ths")
    def test_底层异常统一包装(self, mock_func: object) -> None:
        mock_func.side_effect = RuntimeError("boom")
        client = AKShareClient()

        with self.assertRaises(AKShareClientError) as ctx:
            client.fetch_financial_abstract("600519")

        self.assertIn("boom", str(ctx.exception))

    @patch("app.providers.akshare.client.ak.stock_fhps_detail_ths")
    def test_调用历史分红接口(self, mock_func: object) -> None:
        mock_func.return_value = pd.DataFrame([{"报告期": "2025年报"}])
        client = AKShareClient()

        df = client.fetch_share_out_bonus("600519")

        self.assertEqual(df.iloc[0]["报告期"], "2025年报")
        mock_func.assert_called_once_with(symbol="600519")

    @patch("app.providers.akshare.client.ak.stock_zh_a_hist_tx")
    def test_调用股价接口(self, mock_func: object) -> None:
        mock_func.return_value = pd.DataFrame([{"date": "2025-01-02"}])
        client = AKShareClient()

        df = client.fetch_stock_price(
            "600519",
            start_date="20250101",
            end_date="20250110",
            adjust="",
        )

        self.assertEqual(df.iloc[0]["date"], "2025-01-02")
        # 腾讯接口要求带市场前缀的代码，这里校验 600519 被转成 sh600519。
        mock_func.assert_called_once_with(
            symbol="sh600519",
            start_date="20250101",
            end_date="20250110",
            adjust="",
        )

    @patch("app.providers.akshare.client.ak.stock_zh_a_hist_tx")
    def test_无法判定市场时抛ValueError且不发请求(self, mock_func: object) -> None:
        client = AKShareClient()

        # 700001 不属于任何已收录号段，应作为参数错误抛出，而不是被收口成 502。
        with self.assertRaises(ValueError) as ctx:
            client.fetch_stock_price(
                "700001", start_date="20250101", end_date="20250110"
            )

        self.assertIn("无法判断", str(ctx.exception))
        mock_func.assert_not_called()

    @patch("app.providers.akshare.client.ak.stock_info_sz_name_code")
    @patch("app.providers.akshare.client.ak.stock_info_sh_name_code")
    @patch("app.providers.akshare.client.ak.stock_info_a_code_name")
    def test_股票列表区分AB股与交易所(
        self,
        mock_a: object,
        mock_sh_b: object,
        mock_sz_b: object,
    ) -> None:
        mock_a.return_value = pd.DataFrame(
            {
                "code": ["600519", "000001", "300750", "920002"],
                "name": ["贵州茅台", "平安银行", "宁德时代", "北交所样例"],
            }
        )
        mock_sh_b.return_value = pd.DataFrame(
            {"SECURITY_CODE_B": ["900901"], "证券简称": ["云赛B股"]}
        )
        mock_sz_b.return_value = pd.DataFrame(
            {"B股代码": ["200002"], "B股简称": ["万科B"]}
        )

        df = AKShareClient().fetch_get_stock_name_code()
        rows = {r["code"]: r for r in df.to_dict(orient="records")}

        # A 股：type 只有 A，交易所信息由 bourse / bourse_name 承载
        self.assertEqual(rows["600519"]["type"], "A")
        self.assertEqual(rows["600519"]["bourse"], "sh")
        self.assertEqual(rows["600519"]["bourse_name"], "上海证券交易所")
        self.assertEqual(rows["000001"]["bourse"], "sz")
        self.assertEqual(rows["000001"]["bourse_name"], "深圳证券交易所")
        self.assertEqual(rows["300750"]["bourse"], "sz")
        self.assertEqual(rows["920002"]["bourse"], "bj")
        self.assertEqual(rows["920002"]["bourse_name"], "北京证券交易所")

        # B 股同样是 type=B，交易所靠 bourse 区分
        self.assertEqual(rows["900901"]["type"], "B")
        self.assertEqual(rows["900901"]["bourse"], "sh")
        self.assertEqual(rows["200002"]["type"], "B")
        self.assertEqual(rows["200002"]["bourse"], "sz")


if __name__ == "__main__":
    unittest.main()
