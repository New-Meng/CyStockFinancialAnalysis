"""tushare 调用层：只负责发请求、拿原始 DataFrame。"""

from __future__ import annotations

from dataclasses import asdict, dataclass

import pandas as pd
import tushare as ts

from app.core.config import settings


@dataclass
class StockParams:
    """tushare stock_basic 接口的查询参数。

    这里每个字段都是「查询条件」，取值 None / 空串表示该条件不参与过滤。
    取值说明对照 tushare 官方文档 stock_basic：
      - market：主板 / 创业板 / 科创板 / CDR / 北交所
      - exchange：SSE 上交所 / SZSE 深交所 / BSE 北交所
    """

    ts_code: str | None = None      # TS 股票代码，如 600519.SH（精确匹配）
    name: str | None = None         # 股票名称（精确匹配）
    market: str | None = None       # 市场类别：主板/创业板/科创板/CDR/北交所
    list_status: str = "L"          # 上市状态：L上市 D退市 P暂停上市 G未交易 UN未上市，默认 L
    exchange: str | None = None     # 交易所：SSE上交所 SZSE深交所 BSE北交所
    is_hs: str | None = None        # 是否沪深港通标的：N否 H沪股通 S深股通
    fields: str | None = None       # 返回字段，逗号分隔；None 时由 tushare 返回默认字段


class TuShareClientError(Exception):
    """tushare 调用失败或未返回有效数据。"""


# tushare 单次返回行数上限：实测不带任何条件调用 fina_indicator_vip 恰好返回 12000 行，
# 说明超出部分会被上游静默截断。跨多期查询时要靠这个阈值判断数据是否完整。
FINA_INDICATOR_ROW_LIMIT = 12000


@dataclass
class FinaIndicatorParams:
    """tushare fina_indicator_vip 接口的查询参数。

    两种用法：
      - 不传 ts_code：按期限拉**全市场**，一个报告期返回所有股票，此时必须至少给一个期限条件
        （period / ann_date / start_date+end_date），否则会拉回一大段历史并被上游截断。
      - 传 ts_code：只拉这一只股票，可以不带期限条件（单只股票全历史也就一两百行，
        远低于 12000 行上限）。

    取值 None / 空串表示该条件不参与过滤。取值说明对照 tushare 官方文档 fina_indicator：
      - ts_code：TS 股票代码，如 600519.SH（精确匹配）
      - ann_date：公告日期，YYYYMMDD
      - start_date / end_date：报告期区间，YYYYMMDD
      - period：指定报告期，每个季度最后一天，如 20250930 表示三季报
      - fields：指定返回字段，逗号分隔；不传时只返回文档中标 Y 的默认字段
    """

    ts_code: str | None = None              # TS 股票代码，如 600519.SH；不传则按期限拉全市场
    period: str | None = None               # 指定报告期，如 20250930（推荐，一次一期）
    ann_date: str | None = None             # 公告日期，YYYYMMDD
    start_date: str | None = None           # 报告期开始日期，YYYYMMDD
    end_date: str | None = None             # 报告期结束日期，YYYYMMDD
    fields: str | None = None               # 返回字段，逗号分隔；None 时为 tushare 默认字段


# tushare dividend 单次返回行数上限（官方文档：单次最大提取 3000 条记录，可循环获取）。
# 分红送股数据量比财务指标大得多，按日/按股票查都在几百行以内，触及该上限意味着很可能被截断。
DIVIDEND_ROW_LIMIT = 3000


@dataclass
class DividendParams:
    """tushare dividend 接口（分红送股）的查询参数。

    实测 tushare 对参数有硬校验：ts_code / ann_date / record_date / ex_date / imp_ann_date
    不能全部为空，否则直接抛「参数校验失败, ...参数不能都为空」。
    所以上游至少需要一个定位条件，服务层会提前拦截，避免把这种错误变成 502。
    取值 None / 空串表示该条件不参与过滤。取值说明对照 tushare 官方文档 dividend：
      - ts_code：TS 股票代码，如 600519.SH（单只股票的历史分红，实测量级几十到一百行）

    注意：**这里刻意没有 div_proc**。实测上游会报 `parameter not allowed: div_proc`，
    即该接口不接受按实施进度过滤（div_proc 只是返回列），所以进度筛选放在 service 层本地做。
    """

    ts_code: str | None = None              # TS 股票代码，如 600519.SH
    ann_date: str | None = None             # 公告日（预案、决案），YYYYMMDD
    record_date: str | None = None          # 股权登记日期，YYYYMMDD
    ex_date: str | None = None              # 除权除息日，YYYYMMDD
    imp_ann_date: str | None = None         # 实施公告日，YYYYMMDD


# tushare daily_basic 单次返回行数上限（官方文档：单次最大 6000 条记录）。
# 实测：单个交易日全市场 5580 行（未触顶）；跨 2 天以上的全市场区间直接返回 6000 行并被截断。
DAILY_BASIC_ROW_LIMIT = 6000


@dataclass
class DailyBasicParams:
    """tushare daily_basic 接口（每日指标）的查询参数。

    这个接口返回的是「每日估值/股本/换手」类指标（收盘价 + PE/PB/PS/股息率/股本/市值），
    不是日线的开高低收 —— 要开高低收/成交量额请用 daily 接口。

    实测行为：
      - 四个参数全不传：返回**最近一个交易日 × 全市场**（5580 行），是合法用法；
      - trade_date 传非交易日：返回空表（不报错），由调用方判断；
      - 只传 ts_code 不传日期：**只返回最近 1 个交易日**（不是全历史！），要历史必须给区间；
      - ts_code + start/end_date：返回该股区间内的每日指标。
    取值 None / 空串表示该条件不参与过滤。取值说明对照 tushare 官方文档 daily_basic：
      - ts_code：TS 股票代码，如 600519.SH（与 trade_date 二选一）
      - trade_date：交易日期，YYYYMMDD（单日）
      - start_date / end_date：交易日期区间，YYYYMMDD
    """

    ts_code: str | None = None              # TS 股票代码，如 600519.SH；不传则全市场
    trade_date: str | None = None           # 交易日期，YYYYMMDD（单日）
    start_date: str | None = None           # 开始日期，YYYYMMDD
    end_date: str | None = None             # 结束日期，YYYYMMDD


# tushare stk_holdernumber 单次返回行数上限（实测值 5500）：
# 不管是不带条件、还是传很宽的公告日区间、还是按某个 enddate 拉全市场，返回行数都稳定
# 停在 5500 行不再增长，说明这就是一次能拿到的上限，跨多个报告期必须按公告日/股票分段。
# 所以阈值取实测值而不是文档值 —— 恰好 5500 行时就应该怀疑数据被截断。
STOCK_HOLDER_NUMBER_ROW_LIMIT = 5500


@dataclass
class HolderNumberParams:
    """tushare stk_holdernumber 接口（历史股东人数）的查询参数。

    这里有两个名字很像、含义完全不同的日期：
      - enddate：**截止日期**（报告期末，如 20260930），用于定位某一期的股东户数
      - end_date：**公告结束日期**，与 start_date 组成「公告日区间」过滤

    实测行为：
      - ts_code 单只：返回该股全部历史（600519 共 108 行，按报告期倒序）；
      - 不带任何条件：返回全市场最新一批（约 5500 行）；
      - start_date / end_date 按公告日过滤（单周区间约 1785 行）；
      - ts_code + enddate：精确命中某只股票某一期（1 行）。
    取值说明对照 tushare 官方文档 stk_holdernumber。
    """

    ts_code: str | None = None              # TS 股票代码，如 600519.SH
    ann_date: str | None = None             # 公告日期，YYYYMMDD（单日）
    enddate: str | None = None              # 截止日期（报告期末），YYYYMMDD
    start_date: str | None = None           # 公告开始日期，YYYYMMDD
    end_date: str | None = None             # 公告结束日期，YYYYMMDD


class TuShareClient:
    """tushare Pro 原始接口封装。"""

    def __init__(self, token: str | None = None) -> None:
        # token 优先取显式入参，其次取配置（.env 的 TUSHARE_TOKEN），都没传则交给 tushare 读环境变量
        self._pro = ts.pro_api(token or settings.tushare_token)
        # 三方的tushare pro 服务，如果不需要，可以默认注释掉这行
        self._pro._DataApi__http_url = "http://data.000666.download/dataapi"

    # 获取股票列表数据
    def fetch_get_stock_name_code(
        self, params: StockParams | None = None
    ) -> pd.DataFrame:
        """调用 tushare stock_basic 接口，返回原始 DataFrame。"""
        params = params or StockParams()
        # 只把有值的查询条件传给 tushare，None/空串视为不过滤该字段
        kwargs = {
            key: value
            for key, value in asdict(params).items()
            if value not in (None, "")
        }

        try:
            df: pd.DataFrame = self._pro.stock_basic(**kwargs)
        except Exception as exc:  # noqa: BLE001 tushare 抛出的异常类型不稳定，统一收口
            raise TuShareClientError(f"tushare 查询股票列表失败：{exc}") from exc

        if df is None or df.empty:
            raise TuShareClientError("tushare 未返回股票列表数据")

        return df

    # 财务关键指标（tushare fina_indicator_vip）：按期限拉全市场，或按 ts_code 拉单只股票
    def fetch_fina_indicator(self, params: FinaIndicatorParams) -> pd.DataFrame:
        """调用 tushare fina_indicator_vip 接口，返回原始 DataFrame。

        两种查询口径：
          - 不传 ts_code：一次调用返回「一个期限 × 全市场」的宽表
            （实测 20250930 一期约 7175 行 / 5811 只股票）。
          - 传 ts_code：只返回这一只股票的报告期序列，可以不限定期限。
        与 stock_basic 的差别：带条件的查询查不到数据属于合法结果，所以只有 df 为 None 才算失败，
        空表交给上层返回空列表。
        """
        # 只把有值的查询条件传给 tushare，None/空串视为不过滤该字段
        kwargs = {
            key: value
            for key, value in asdict(params).items()
            if value not in (None, "")
        }

        try:
            df: pd.DataFrame = self._pro.fina_indicator_vip(**kwargs)
        except Exception as exc:  # noqa: BLE001 tushare 抛出的异常类型不稳定，统一收口
            raise TuShareClientError(f"tushare 查询关键指标失败：{exc}") from exc

        if df is None:
            raise TuShareClientError("tushare 未返回关键指标数据")

        return df

    # 分红送股（tushare dividend）：按 ts_code 或公告日/登记日/除权日/实施公告日查询
    def fetch_dividend(self, params: DividendParams) -> pd.DataFrame:
        """调用 tushare dividend 接口，返回原始 DataFrame。

        一行 = 一只股票某一年度的一条分红方案（同一 end_date 会有「预案 / 股东大会通过 / 实施」
        多条进度记录，最终方案看 div_proc='实施' 那条）。
        查不到数据属于合法结果，所以只有 df 为 None 才算失败，空表交给上层返回空列表。
        """
        # 只把有值的查询条件传给 tushare，None/空串视为不过滤该字段
        kwargs = {
            key: value
            for key, value in asdict(params).items()
            if value not in (None, "")
        }

        try:
            df: pd.DataFrame = self._pro.dividend(**kwargs)
        except Exception as exc:  # noqa: BLE001 tushare 抛出的异常类型不稳定，统一收口
            raise TuShareClientError(f"tushare 查询分红送股失败：{exc}") from exc

        if df is None:
            raise TuShareClientError("tushare 未返回分红送股数据")

        return df

    # 每日指标（tushare daily_basic）：单日全市场、单只股票区间、或不传条件取最近交易日
    def fetch_daily_basic(self, params: DailyBasicParams) -> pd.DataFrame:
        """调用 tushare daily_basic 接口，返回原始 DataFrame。

        一行 = 一只股票的一个交易日，返回收盘价 + 换手率/量比/PE/PB/PS/股息率/股本/市值。
        不传任何条件时上游返回最近一个交易日全市场，非交易日查询返回空表 ——
        两者都属于合法结果，所以只有 df 为 None 才算失败。

        注意：只传 ts_code 而不给日期时，上游只返回**最近 1 个交易日**，不是全历史。
        """
        # 只把有值的查询条件传给 tushare，None/空串视为不过滤该字段
        kwargs = {
            key: value
            for key, value in asdict(params).items()
            if value not in (None, "")
        }

        try:
            df: pd.DataFrame = self._pro.daily_basic(**kwargs)
        except Exception as exc:  # noqa: BLE001 tushare 抛出的异常类型不稳定，统一收口
            raise TuShareClientError(f"tushare 查询每日指标失败：{exc}") from exc

        if df is None:
            raise TuShareClientError("tushare 未返回每日指标数据")

        return df

    # 历史股东人数（tushare stk_holdernumber）：单只股票历史，或按公告日/截止日期筛全市场
    def fetch_stock_holder_number(self, params: HolderNumberParams) -> pd.DataFrame:
        """调用 tushare stk_holdernumber 接口，返回原始 DataFrame。

        一行 = 一只股票一个报告期末的股东户数（同一 ts_code 会按报告期倒序排列）。
        查不到数据属于合法结果，所以只有 df 为 None 才算失败，空表交给上层返回空列表。
        """
        # 只把有值的查询条件传给 tushare，None/空串视为不过滤该字段
        kwargs = {
            key: value
            for key, value in asdict(params).items()
            if value not in (None, "")
        }

        try:
            df: pd.DataFrame = self._pro.stk_holdernumber(**kwargs)
        except Exception as exc:  # noqa: BLE001 tushare 抛出的异常类型不稳定，统一收口
            raise TuShareClientError(f"tushare 查询股东户数失败：{exc}") from exc

        if df is None:
            raise TuShareClientError("tushare 未返回股东户数数据")

        return df
