"""StockService 离线单测：全部使用假 client，不联网。"""

from __future__ import annotations

import unittest
from datetime import date

import pandas as pd

from app.providers.akshare.client import AKShareClientError
from app.services.v1.stock_service import StockDataUnavailableError, StockService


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


class FakeClient:
    """可控的假 client，替代真实网络调用。"""

    def __init__(self, df: pd.DataFrame | None = None, error: Exception | None = None) -> None:
        self._df = _abstract_df() if df is None else df
        self._error = error
        self.calls: list[tuple[str, str]] = []
        self.bonus_calls: list[str] = []
        self.price_calls: list[tuple[str, str, str, str]] = []

    def fetch_financial_abstract(
        self, symbol: str, indicator: str = "按报告期"
    ) -> pd.DataFrame:
        self.calls.append((symbol, indicator))
        if self._error is not None:
            raise self._error
        return self._df

    def fetch_share_out_bonus(self, symbol: str) -> pd.DataFrame:
        self.bonus_calls.append(symbol)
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
        self.price_calls.append((symbol, start_date, end_date, adjust))
        if self._error is not None:
            raise self._error
        return _price_df()


class StockServiceTest(unittest.TestCase):
    def test_正常返回关键指标(self) -> None:
        service = StockService(client=FakeClient())

        data = service.get_stock_data_single(
            symbol="sh600519", market="CN", include_meta=True
        )

        self.assertEqual(data.symbol, "600519")
        self.assertEqual(data.indicator, "按报告期")
        self.assertEqual(len(data.items), 1)
        self.assertEqual(data.items[0]["metric_name"], "parent_holder_net_profit")
        self.assertEqual(data.items[0]["value"], "5617745000.0000")
        self.assertIn("关键指标", data.meta.note)

    def test_include_meta为False时不返回元信息(self) -> None:
        service = StockService(client=FakeClient())

        data = service.get_stock_data_single(
            symbol="600519", market="CN", include_meta=False
        )

        self.assertIsNone(data.meta)

    def test_数据源失败时抛数据不可用(self) -> None:
        service = StockService(
            client=FakeClient(error=AKShareClientError("upstream down"))
        )

        with self.assertRaises(StockDataUnavailableError) as ctx:
            service.get_stock_data_single(
                symbol="600519", market="CN", include_meta=False
            )

        self.assertIn("upstream down", str(ctx.exception))

    def test_代码格式非法时抛ValueError(self) -> None:
        service = StockService(client=FakeClient())

        with self.assertRaises(ValueError):
            service.get_stock_data_single(
                symbol="abc", market="CN", include_meta=False
            )

    def test_不支持的市场抛ValueError且不发起取数(self) -> None:
        client = FakeClient()
        service = StockService(client=client)

        with self.assertRaises(ValueError) as ctx:
            service.get_stock_data_single(
                symbol="600519", market="US", include_meta=False
            )

        self.assertIn("CN", str(ctx.exception))
        self.assertEqual(client.calls, [])

    def test_正常返回历史分红数据(self) -> None:
        service = StockService(client=FakeClient())

        data = service.get_share_out_bonus(symbol="sh600519")

        self.assertEqual(data.symbol, "600519")
        self.assertEqual(data.items[0].bonus_plan, "10派20元(含税)")

    def test_正常返回指定区间股价(self) -> None:
        service = StockService(client=FakeClient())

        data = service.get_stock_price(
            symbol="sh600519",
            start_date=date(2025, 1, 1),
            end_date=date(2025, 1, 10),
            adjust="",
        )

        self.assertEqual(data.symbol, "600519")
        self.assertEqual(data.start_date, "20250101")
        self.assertEqual(data.end_date, "20250110")
        self.assertEqual(data.items[0]["close"], 10.5)

    def test_股价开始时间晚于结束时间抛ValueError(self) -> None:
        service = StockService(client=FakeClient())

        with self.assertRaises(ValueError):
            service.get_stock_price(
                symbol="600519",
                start_date=date(2025, 1, 10),
                end_date=date(2025, 1, 1),
                adjust="",
            )


if __name__ == "__main__":
    unittest.main()
