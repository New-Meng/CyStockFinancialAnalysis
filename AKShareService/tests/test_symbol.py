"""A/B 股代码规范化纯函数的离线单测。"""

from __future__ import annotations

import unittest

from app.utils.symbol import normalize_symbol, to_market_symbol


class NormalizeSymbolTest(unittest.TestCase):
    def test_兼容多种写法(self) -> None:
        for raw in ("600519", "sh600519", "600519.SH", "600519.sh"):
            self.assertEqual(normalize_symbol(raw), "600519")

    def test_非法代码报错(self) -> None:
        with self.assertRaises(ValueError):
            normalize_symbol("茅台")
        with self.assertRaises(ValueError):
            normalize_symbol("")


class ToMarketSymbolTest(unittest.TestCase):
    def test_沪市主板(self) -> None:
        self.assertEqual(to_market_symbol("600519"), "sh600519")
        self.assertEqual(to_market_symbol("601398"), "sh601398")
        self.assertEqual(to_market_symbol("603259"), "sh603259")
        self.assertEqual(to_market_symbol("605499"), "sh605499")

    def test_科创板(self) -> None:
        self.assertEqual(to_market_symbol("688981"), "sh688981")
        # 689 为科创板 CDR
        self.assertEqual(to_market_symbol("689009"), "sh689009")

    def test_深市主板含原中小板(self) -> None:
        self.assertEqual(to_market_symbol("000001"), "sz000001")
        self.assertEqual(to_market_symbol("001979"), "sz001979")
        self.assertEqual(to_market_symbol("002594"), "sz002594")
        self.assertEqual(to_market_symbol("003816"), "sz003816")

    def test_创业板(self) -> None:
        self.assertEqual(to_market_symbol("300750"), "sz300750")
        self.assertEqual(to_market_symbol("301236"), "sz301236")

    def test_北交所含920新号段(self) -> None:
        self.assertEqual(to_market_symbol("430047"), "bj430047")
        self.assertEqual(to_market_symbol("830799"), "bj830799")
        self.assertEqual(to_market_symbol("871981"), "bj871981")
        # 920 号段不能被 900 开头的沪市 B 股规则抢走
        self.assertEqual(to_market_symbol("920001"), "bj920001")

    def test_B股(self) -> None:
        self.assertEqual(to_market_symbol("900901"), "sh900901")
        self.assertEqual(to_market_symbol("200002"), "sz200002")
        # 深市 B 股不只有 200 开头，201 也属于 B 股（如 201872 招港B）
        self.assertEqual(to_market_symbol("201872"), "sz201872")

    def test_非股票号段直接报错(self) -> None:
        # 基金、可转债、债券不在服务范围内，直接报错而不是猜前缀。
        for code in ("510300", "588000", "159915", "161725", "113001", "123001"):
            with self.assertRaises(ValueError):
                to_market_symbol(code)

    def test_未收录号段直接报错(self) -> None:
        with self.assertRaises(ValueError) as ctx:
            to_market_symbol("700001")
        self.assertIn("无法判断", str(ctx.exception))


if __name__ == "__main__":
    unittest.main()
