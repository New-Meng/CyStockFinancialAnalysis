"""akshare 调用层：只负责发请求、拿原始 DataFrame。"""

from __future__ import annotations

import akshare as ak
import pandas as pd

from app.utils.symbol import bourse_name_of, bourse_of, to_market_symbol

# 股票列表统一列顺序：三个来源（A 股、沪 B、深 B）合并前先对齐列，避免 concat 出错列。
_STOCK_LIST_COLUMNS = ["code", "name", "type", "bourse", "bourse_name"]



class AKShareClientError(Exception):
    """akshare 调用失败或未返回有效数据。"""


class AKShareClient:
    """akshare 原始接口封装。"""

    # 获取每期关键财务指标
    def fetch_financial_abstract(
        self, symbol: str, indicator: str = "按报告期"
    ) -> pd.DataFrame:
        """调用 akshare 关键指标接口，返回原始 DataFrame。"""
        try:
            df: pd.DataFrame = ak.stock_financial_key_indicator_ths(
                symbol=symbol, indicator=indicator
            )
        except Exception as exc:  # noqa: BLE001 akshare 抛出的异常类型不稳定，统一收口
            raise AKShareClientError(f"akshare 查询 {symbol} 失败：{exc}") from exc

        if df is None or df.empty:
            raise AKShareClientError(f"akshare 未返回 {symbol} 的数据")

        return df

    # 获取历史分红数据
    def fetch_share_out_bonus(self, symbol: str) -> pd.DataFrame:
        """调用 akshare 历史分红接口，返回原始 DataFrame。"""
        try:
            df: pd.DataFrame = ak.stock_fhps_detail_ths(symbol=symbol)
        except Exception as exc:  # noqa: BLE001 akshare 抛出的异常类型不稳定，统一收口
            raise AKShareClientError(f"akshare 查询 {symbol} 历史分红失败：{exc}") from exc

        if df is None or df.empty:
            raise AKShareClientError(f"akshare 未返回 {symbol} 的历史分红数据")

        return df

    # 获取指定日期的股价数据
    def fetch_stock_price(
        self,
        symbol: str,
        start_date: str,
        end_date: str,
        adjust: str = "",
    ) -> pd.DataFrame:
        """调用腾讯 A 股日频历史行情接口，返回原始 DataFrame。"""
        # 放在 try 之外：代码无法判定市场属于参数错误，应原样抛 ValueError 让上层返回 400，
        # 不要被下面统一的 except 收口成 502 数据不可用。
        market_symbol = to_market_symbol(symbol)
        try:
            # 腾讯接口只支持日线
            df: pd.DataFrame = ak.stock_zh_a_hist_tx(
                symbol=market_symbol,
                start_date=start_date,
                end_date=end_date,
                adjust=adjust,
            )
        except Exception as exc:  # noqa: BLE001 akshare 抛出的异常类型不稳定，统一收口
            raise AKShareClientError(f"akshare 查询 {symbol} 股价失败：{exc}") from exc

        if df is None or df.empty:
            raise AKShareClientError(f"akshare 未返回 {symbol} 的股价数据")

        return df

    # 获取所有股票名称和代码
    def fetch_get_stock_name_code(self) -> pd.DataFrame:
        """调用 akshare 获取股票名称和代码接口，返回带交易所标识的 DataFrame。"""
        try:
            frames = []
            # 1. A 股：沪深主板、科创板、创业板、北交所
            dfA: pd.DataFrame = ak.stock_info_a_code_name()
            dfA = dfA.rename(columns={"code": "code", "name": "name"})
            dfA["code"] = dfA["code"].astype(str).str.zfill(6)
            # 同花顺可能带 sh/sz 前缀，统一剥成6位
            dfA["code"] = dfA["code"].str[-6:]
            dfA["type"] = "A"
            dfA["bourse"] = dfA["code"].map(bourse_of)
            dfA["bourse_name"] = dfA["bourse"].map(bourse_name_of)
            frames.append(dfA[_STOCK_LIST_COLUMNS])

            # 2. 上交所 B 股
            sh_b = ak.stock_info_sh_name_code(symbol="主板B股")
            # 不同 akshare 版本列名可能是：证券代码 / SECURITY_CODE_B / 公司代码
            code_col = next((c for c in ["SECURITY_CODE_B", "证券代码", "公司代码"] if c in sh_b.columns), None)
            name_col = next((c for c in ["证券简称", "公司简称", "SECURITY_ABBR_B"] if c in sh_b.columns), None)

            sh_b["code"] = sh_b[code_col].astype(str).str.zfill(6)
            sh_b["name"] = sh_b[name_col].astype(str)
            sh_b["type"] = "B"
            sh_b["bourse"] = sh_b["code"].map(bourse_of)
            sh_b["bourse_name"] = sh_b["bourse"].map(bourse_name_of)
            frames.append(sh_b[_STOCK_LIST_COLUMNS])

            # 3. 深交所 B 股
            sz_b = ak.stock_info_sz_name_code(symbol="B股列表")
            sz_b["code"] = sz_b["B股代码"].astype(str).str.zfill(6)
            sz_b["name"] = sz_b["B股简称"].astype(str)
            sz_b["type"] = "B"
            sz_b["bourse"] = sz_b["code"].map(bourse_of)
            sz_b["bourse_name"] = sz_b["bourse"].map(bourse_name_of)
            frames.append(sz_b[_STOCK_LIST_COLUMNS])

            # 合并 + 去重（按 code）
            final_df = pd.concat(frames, ignore_index=True)
            final_df = final_df.drop_duplicates(subset=["code"]).reset_index(drop=True)
        except Exception as exc:  # noqa: BLE001 akshare 抛出的异常类型不稳定，统一收口
            raise AKShareClientError(f"akshare 查询股票名称和代码失败：{exc}") from exc

        if final_df is None or final_df.empty:
            raise AKShareClientError(f"akshare 未返回股票名称和代码数据")

        return final_df

    # 获取股东总数
    def fetch_shareholder_total(self, symbol: str) -> pd.DataFrame:
        """调用 akshare 获取股东总数接口，返回原始 DataFrame。"""
        try:
            df: pd.DataFrame = ak.stock_zh_a_gdhs_detail_em(symbol=symbol)
        except Exception as exc:  # noqa: BLE001 akshare 抛出的异常类型不稳定，统一收口
            raise AKShareClientError(f"akshare 查询 {symbol} 股东总数失败：{exc}") from exc

        if df is None or df.empty:
            raise AKShareClientError(f"akshare 未返回 {symbol} 的股东总数数据")

        return df

    # 三大财务报表：报表标识 -> akshare 抓取函数
    # 三个接口返回结构完全一致（都是长表），用映射统一驱动，避免三段重复代码
    _FINANCIAL_REPORT_FETCHERS = {
        "balance_sheet": ak.stock_balance_sheet_ths,
        "profit_sheet": ak.stock_profit_sheet_ths,
        "cash_flow_sheet": ak.stock_cash_flow_sheet_ths,
    }

    # 获取三大财务报表
    def fetch_financial_reports(
        self, symbol: str, indicator: str = "按报告期"
    ) -> dict[str, pd.DataFrame]:
        """调用 akshare 三大财务报表接口，返回 {报表标识: 原始 DataFrame}。"""
        reports: dict[str, pd.DataFrame] = {}
        try:
            for statement, fetcher in self._FINANCIAL_REPORT_FETCHERS.items():
                df: pd.DataFrame = fetcher(symbol=symbol, indicator=indicator)
                # 单张报表可能缺失，先用空表占位，保证返回的 key 结构固定
                reports[statement] = df if df is not None else pd.DataFrame()
        except Exception as exc:  # noqa: BLE001 akshare 抛出的异常类型不稳定，统一收口
            raise AKShareClientError(
                f"akshare 查询 {symbol} 三大财务报表失败：{exc}"
            ) from exc

        # 三张表全为空才视为数据不可用；只有部分为空时保留空表返回
        if all(df.empty for df in reports.values()):
            raise AKShareClientError(f"akshare 未返回 {symbol} 的三大财务报表数据")

        return reports