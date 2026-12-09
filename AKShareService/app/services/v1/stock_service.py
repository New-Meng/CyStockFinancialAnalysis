"""业务编排层：衔接路由参数与 akshare client。"""

from __future__ import annotations

from datetime import date
from typing import Any

import pandas as pd

from app.providers.akshare.client import AKShareClient, AKShareClientError
from app.schemas.v1.stock import (
    StockFinancialReportsData,
    StockPriceData,
    StockQuoteData,
    StockQuoteMeta,
    StockShareOutBonusData,
    StockNameCodeListData,
    StockShareholderTotalData
)
from app.utils.symbol import normalize_symbol

SUPPORTED_MARKETS = frozenset({"CN"})
DEFAULT_INDICATOR = "按报告期"
SOURCE_NAME = "akshare"
SOURCE_NOTE = "同花顺关键指标（akshare.stock_financial_key_indicator_ths，按报告期）。"

# akshare 中文列名 -> 对外英文字段名 的映射（模型不设 alias，转换统一在本层完成）
SHAREHOLDER_TOTAL_COLUMN_MAP = {
    "股东户数统计截止日": "end_date",
    "区间涨跌幅": "interval_change_rate",
    "股东户数-本次": "holder_num",
    "股东户数-上次": "prev_holder_num",
    "股东户数-增减": "holder_num_change",
    "股东户数-增减比例": "holder_num_ratio",
    "户均持股市值": "avg_market_cap",
    "户均持股数量": "avg_hold_num",
    "总市值": "total_market_cap",
    "总股本": "total_shares",
    "股本变动": "share_change",
    "股本变动原因": "change_reason",
    "股东户数公告日期": "notice_date",
    "代码": "code",
    "名称": "name",
}

SHARE_OUT_BONUS_COLUMN_MAP = {
    "报告期": "report_period",
    "董事会日期": "board_date",
    "股东大会预案公告日期": "shareholder_meeting_notice_date",
    "实施公告日": "implementation_notice_date",
    "分红方案说明": "bonus_plan",
    "A股股权登记日": "a_share_record_date",
    "A股除权除息日": "a_share_ex_dividend_date",
    "分红总额": "total_bonus",
    "方案进度": "plan_progress",
    "股利支付率": "dividend_payout_ratio",
    "税前分红率": "pre_tax_dividend_yield",
}


class StockDataUnavailableError(Exception):
    """股票关键指标暂时不可用：取数失败、标的不存在或数据缺失。"""


class StockService:
    # 构造服务实例，注入 akshare client 依赖
    def __init__(self, client: AKShareClient) -> None:
        # 依赖注入：单测直接塞假 client，不用 mock 第三方全局函数。
        self._client = client

    # 获取全部 A/B 股名称和代码列表
    def get_stock_name_code(self) -> StockNameCodeListData:
        """获取AB股票名称和代码。"""
        try:
            df = self._client.fetch_get_stock_name_code()
        except AKShareClientError as exc:
            raise StockDataUnavailableError(str(exc)) from exc

        return StockNameCodeListData(items=self._to_records(df), total=len(df))

    # 查询单只股票的关键财务指标（按报告期）
    def get_stock_data_single(
        self, symbol: str, market: str, include_meta: bool
    ) -> StockQuoteData:
        market_code = (market or "CN").upper()
        if market_code not in SUPPORTED_MARKETS:
            raise ValueError(
                f"暂不支持的市场：{market}，"
                f"当前仅支持 {'/'.join(sorted(SUPPORTED_MARKETS))}"
            )

        code = normalize_symbol(symbol)

        try:
            df = self._client.fetch_financial_abstract(
                code, indicator=DEFAULT_INDICATOR
            )
        except AKShareClientError as exc:
            raise StockDataUnavailableError(str(exc)) from exc

        return StockQuoteData(
            symbol=code,
            market=market_code,
            indicator=DEFAULT_INDICATOR,
            items=self._to_records(df),
            meta=self._build_meta() if include_meta else None,
        )

    # DataFrame 转记录列表，并把空值统一成 None
    @staticmethod
    def _to_records(df: pd.DataFrame) -> list[dict[str, Any]]:
        # 直接透传 akshare 长表结构，只把空值转成 None 便于 JSON 序列化。
        normalized_df = df.astype(object).where(pd.notna(df), None)
        return normalized_df.to_dict(orient="records")

    # 按映射表把中文列名改写成对外英文字段名
    @staticmethod
    def _rename_records(
        records: list[dict[str, Any]], column_map: dict[str, str]
    ) -> list[dict[str, Any]]:
        # 把 akshare 的中文列名换成模型英文字段名；未收录的列保留原名，模型会忽略。
        return [
            {column_map.get(key, key): value for key, value in record.items()}
            for record in records
        ]

    # 组装数据来源说明（数据源名称 + 备注）
    @staticmethod
    def _build_meta() -> StockQuoteMeta:
        return StockQuoteMeta(source=SOURCE_NAME, note=SOURCE_NOTE)

    # 查询个股分红送配明细（方案、登记日、除权除息日等）
    def get_share_out_bonus(self, symbol: str) -> StockShareOutBonusData:
        code = normalize_symbol(symbol)

        try:
            df = self._client.fetch_share_out_bonus(code)
        except AKShareClientError as exc:
            raise StockDataUnavailableError(str(exc)) from exc

        records = self._rename_records(
            self._to_records(df), SHARE_OUT_BONUS_COLUMN_MAP
        )
        return StockShareOutBonusData(symbol=code, items=records)

    # 查询个股历史行情，支持起止日期和复权方式
    def get_stock_price(
        self,
        symbol: str,
        start_date: date | None,
        end_date: date | None,
        adjust: str,
    ) -> StockPriceData:
        code = normalize_symbol(symbol)
        normalized_start = start_date or date.today()
        normalized_end = end_date or date.today()

        if normalized_start > normalized_end:
            raise ValueError("开始时间不能晚于结束时间")

        try:
            df = self._client.fetch_stock_price(
                code,
                start_date=self._format_date(normalized_start),
                end_date=self._format_date(normalized_end),
                adjust=adjust,
            )
        except AKShareClientError as exc:
            raise StockDataUnavailableError(str(exc)) from exc

        return StockPriceData(
            symbol=code,
            adjust=adjust,
            start_date=self._format_date(normalized_start),
            end_date=self._format_date(normalized_end),
            items=self._to_records(df),
        )

    # 日期格式化为 akshare 需要的 YYYYMMDD
    @staticmethod
    def _format_date(value: date) -> str:
        return value.strftime("%Y%m%d")

    # 查询股东户数统计（户数增减、户均持股、总市值等）
    def get_shareholder_total(self, symbol: str) -> StockShareholderTotalData:
        code = normalize_symbol(symbol)

        try:
            df = self._client.fetch_shareholder_total(code)
        except AKShareClientError as exc:
            raise StockDataUnavailableError(str(exc)) from exc

        records = self._rename_records(
            self._to_records(df), SHAREHOLDER_TOTAL_COLUMN_MAP
        )
        return StockShareholderTotalData(symbol=code, items=records, total=len(df))

    # 获取指定公司的三大财务报表（资产负债表 / 利润表 / 现金流量表）
    def get_financial_reports(
        self, symbol: str, indicator: str = DEFAULT_INDICATOR
    ) -> StockFinancialReportsData:
        code = normalize_symbol(symbol)

        try:
            reports = self._client.fetch_financial_reports(code, indicator=indicator)
        except AKShareClientError as exc:
            raise StockDataUnavailableError(str(exc)) from exc

        # 三张表结构一致，统一做空值处理；列名映射与数据清洗放在消费端（Kotlin 服务）完成
        return StockFinancialReportsData(
            symbol=code,
            balance_sheet=self._to_records(reports["balance_sheet"]),
            profit_sheet=self._to_records(reports["profit_sheet"]),
            cash_flow_sheet=self._to_records(reports["cash_flow_sheet"]),
        )