"""业务编排层：衔接路由参数与 tushare client。"""

from __future__ import annotations

from app.providers.tushare.client import (
    DAILY_BASIC_ROW_LIMIT,
    DIVIDEND_ROW_LIMIT,
    FINA_INDICATOR_ROW_LIMIT,
    STOCK_HOLDER_NUMBER_ROW_LIMIT,
    DailyBasicParams,
    DividendParams,
    FinaIndicatorParams,
    HolderNumberParams,
    TuShareClient,
    TuShareClientError,
)
from app.schemas.v2.stock import (
    ShareOutBonusData,
    ShareholderTotalData,
    StockIndicatorData,
    StockListData,
    StockPriceData,
)
# 异常类型放在公共模块，多个 v2 service 共用同一套 400 / 502 语义
from app.services.v2.errors import InvalidQueryError, StockDataUnavailableError
from app.utils.dataframe import dataframe_to_records


class StockServiceV2:
    """v2 股票业务编排（tushare 数据源）。"""

    # 构造服务实例，注入 tushare client 依赖
    def __init__(self, client: TuShareClient) -> None:
        # 依赖注入：单测直接塞假 client，不用 mock 第三方全局函数。
        self._client = client

    # 获取股票基础列表（tushare stock_basic）
    def get_stock_list(self) -> StockListData:
        """获取全部股票基础信息列表。"""
        try:
            df = self._client.fetch_get_stock_name_code()
        except TuShareClientError as exc:
            raise StockDataUnavailableError(str(exc)) from exc

        # tushare 返回的就是英文列名，与 StockBasicItem 字段一一对应，无需再做列名映射；
        # 未收录的列会被模型忽略，缺失的必填列（ts_code/symbol/name）由 Pydantic 校验兜底。
        return StockListData(items=dataframe_to_records(df), total=len(df))

    # 获取财务关键指标（tushare fina_indicator_vip）：按期限拉全市场，或按 ts_code 拉单只股票
    def get_stock_indicators(
        self,
        ts_code: str | None = None,
        ann_date: str | None = None,
        start_date: str | None = None,
        end_date: str | None = None,
        period: str | None = None,
        fields: str | None = None,
    ) -> StockIndicatorData:
        """获取财务关键指标。

        两种口径：
          - 不传 ts_code：按期限拉全市场，一个期限返回所有股票，
            此时必须至少给一个期限条件，否则会拉回一大段历史并被上游按 12000 行截断。
          - 传 ts_code：只拉这一只股票，可以不带期限条件。
        """
        # 查询条件校验失败属于参数错误，转成明确的异常类型，避免和模型校验错误混在一起
        self._ensure_query_condition(
            ts_code=ts_code,
            ann_date=ann_date,
            start_date=start_date,
            end_date=end_date,
            period=period,
        )

        params = FinaIndicatorParams(
            ts_code=ts_code,
            period=period,
            ann_date=ann_date,
            start_date=start_date,
            end_date=end_date,
            fields=fields,
        )
        try:
            df = self._client.fetch_fina_indicator(params)
        except TuShareClientError as exc:
            raise StockDataUnavailableError(str(exc)) from exc

        total = len(df)
        # 触及单次上限说明很可能被截断，显式标注出来，避免调用方把不完整数据当成全量
        return StockIndicatorData(
            ts_code=ts_code,
            items=dataframe_to_records(df),
            total=total,
            truncated=total >= FINA_INDICATOR_ROW_LIMIT,
        )

    # 获取分红送股数据（tushare dividend）
    def get_share_out_bonus(
        self,
        ts_code: str | None = None,
        ann_date: str | None = None,
        record_date: str | None = None,
        ex_date: str | None = None,
        imp_ann_date: str | None = None,
        div_proc: str | None = None,
    ) -> ShareOutBonusData:
        """获取分红送股数据。

        一行 = 一只股票某分红年度的某条进度记录，同一 end_date 会有多条 div_proc。
        必须至少给一个定位条件（ts_code / ann_date / record_date / ex_date / imp_ann_date），
        这是 tushare 的硬校验：全为空时上游直接抛「参数校验失败」，所以这里提前拦成 400。

        注意：div_proc 上游不接受（实测 `parameter not allowed: div_proc`），
        所以是拿回结果后本地筛选 —— 它不能单独使用，`truncated` 也只反映上游原始返回是否触顶。
        """
        self._ensure_dividend_condition(
            ts_code=ts_code,
            ann_date=ann_date,
            record_date=record_date,
            ex_date=ex_date,
            imp_ann_date=imp_ann_date,
        )

        params = DividendParams(
            ts_code=ts_code,
            ann_date=ann_date,
            record_date=record_date,
            ex_date=ex_date,
            imp_ann_date=imp_ann_date,
        )
        try:
            df = self._client.fetch_dividend(params)
        except TuShareClientError as exc:
            raise StockDataUnavailableError(str(exc)) from exc

        # 截断判断要基于上游原始行数：div_proc 过滤是本地的，过滤后行数变少不代表数据完整
        upstream_total = len(df)
        if div_proc and "div_proc" in df.columns:
            # 上游不接受 div_proc 入参（parameter not allowed），只能拿回来后再筛
            df = df[df["div_proc"] == div_proc.strip()]

        return ShareOutBonusData(
            items=dataframe_to_records(df),
            total=len(df),
            truncated=upstream_total >= DIVIDEND_ROW_LIMIT,
        )

    # 校验分红查询条件：定位条件至少一个（div_proc 不算）
    @staticmethod
    def _ensure_dividend_condition(
        ts_code: str | None,
        ann_date: str | None,
        record_date: str | None,
        ex_date: str | None,
        imp_ann_date: str | None,
    ) -> None:
        # div_proc 只是进度过滤，单独传上游同样报错，所以不纳入「至少一个」的判断
        if not any(
            value for value in (ts_code, ann_date, record_date, ex_date, imp_ann_date)
        ):
            raise InvalidQueryError(
                "至少需要一个查询条件：ts_code（推荐，如 600519.SH），"
                "或 ann_date / record_date / ex_date / imp_ann_date 其中一个；"
                "div_proc 只能作为附加过滤条件"
            )

    # 校验查询条件：全市场口径至少一个期限条件，且起止日期不颠倒
    @staticmethod
    def _ensure_query_condition(
        ts_code: str | None,
        ann_date: str | None,
        start_date: str | None,
        end_date: str | None,
        period: str | None,
    ) -> None:
        # 传了 ts_code 就是单只股票口径，数据量小，不限定期限也安全
        if not any(value for value in (ts_code, period, ann_date, start_date, end_date)):
            raise InvalidQueryError(
                "至少需要一个查询条件：ts_code（单只股票），"
                "或 period（推荐，如 20250930），或 ann_date，或 start_date + end_date；"
                "不传条件会拉回全市场一大段历史并被 tushare 截断"
            )
        # YYYYMMDD 定长纯数字，字典序即时间序，直接比字符串即可
        if start_date and end_date and start_date > end_date:
            raise InvalidQueryError("start_date 不能晚于 end_date")

    # 获取每日指标（tushare daily_basic）
    def get_stock_price(
        self,
        ts_code: str | None = None,
        trade_date: str | None = None,
        start_date: str | None = None,
        end_date: str | None = None,
    ) -> StockPriceData:
        """获取每日指标（一行 = 一只股票的一个交易日）。

        每日指标 = 收盘价 + 换手率/量比 + PE/PB/PS/股息率 + 股本/市值（单位万股、万元）。

        参数组合由调用方决定，四种典型用法：
          - 全不传：tushare 返回**最近一个交易日 × 全市场**（实测 5580 行），用于同步当日数据；
          - `trade_date`：某交易日全市场（非交易日返回空表，不报错）；
          - `ts_code`：**只返回该股最近 1 个交易日**（daily_basic 不给全历史，要历史必须带区间）；
          - `ts_code` + 区间：单只股票的一段每日指标。
        所以这里只拦「开始日期晚于结束日期」这种明显写错的参数，不强制要求必填条件。
        """
        # YYYYMMDD 定长纯数字，字典序即时间序，直接比字符串即可
        if start_date and end_date and start_date > end_date:
            raise InvalidQueryError("start_date 不能晚于 end_date")

        params = DailyBasicParams(
            ts_code=ts_code,
            trade_date=trade_date,
            start_date=start_date,
            end_date=end_date,
        )
        try:
            df = self._client.fetch_daily_basic(params)
        except TuShareClientError as exc:
            raise StockDataUnavailableError(str(exc)) from exc

        total = len(df)
        # 触及单次上限说明很可能被截断，显式标注出来，避免调用方把不完整数据当成全量
        return StockPriceData(
            items=dataframe_to_records(df),
            total=total,
            truncated=total >= DAILY_BASIC_ROW_LIMIT,
        )

    # 获取历史股东人数（tushare stk_holdernumber）
    def get_shareholder_total(
        self,
        ts_code: str | None = None,
        ann_date: str | None = None,
        enddate: str | None = None,
        start_date: str | None = None,
        end_date: str | None = None,
    ) -> ShareholderTotalData:
        """获取历史股东户数（一行 = 一只股票的一个报告期末）。

        参数都是可选的，组合决定口径：
          - `ts_code`：单只股票的全部历史（600519 实测 108 行，按报告期倒序）；
          - `ts_code` + `enddate`：精确到某只股票某一期（1 行）；
          - `enddate`：某一报告期的全市场；
          - `start_date` / `end_date`：按**公告日**区间过滤（单周约 1785 行）；
          - 全不传：全市场最新一批（约 5500 行），已接近单次上限。
        注意 `enddate`（截止日期）和 `end_date`（公告结束日期）是两个不同的东西。
        """
        # YYYYMMDD 定长纯数字，字典序即时间序，直接比字符串即可
        if start_date and end_date and start_date > end_date:
            raise InvalidQueryError("start_date 不能晚于 end_date")

        params = HolderNumberParams(
            ts_code=ts_code,
            ann_date=ann_date,
            enddate=enddate,
            start_date=start_date,
            end_date=end_date,
        )
        try:
            df = self._client.fetch_stock_holder_number(params)
        except TuShareClientError as exc:
            raise StockDataUnavailableError(str(exc)) from exc

        total = len(df)
        # 触及单次上限说明很可能被截断，显式标注出来，避免调用方把不完整数据当成全量
        return ShareholderTotalData(
            items=dataframe_to_records(df),
            total=total,
            truncated=total >= STOCK_HOLDER_NUMBER_ROW_LIMIT,
        )
