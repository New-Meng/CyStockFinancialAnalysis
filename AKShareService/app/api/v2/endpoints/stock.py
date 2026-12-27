from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Query, status

from app.api.deps import get_stock_service_v2
from app.core.response import success_response
from app.schemas.v2.stock import (
    BalanceSheetResponse,
    CashflowResponse,
    DailyPriceResponse,
    IncomeStatementResponse,
    IndustryClassifyResponse,
    IndustryMemberResponse,
    ShareOutBonusResponse,
    ShareholderTotalResponse,
    StockIndicatorResponse,
    StockListResponse,
    StockPriceResponse,
)
from app.services.v2.stock_service_v2 import (
    InvalidQueryError,
    StockDataUnavailableError,
    StockServiceV2,
)

# v2 股票接口（tushare 数据源）
router = APIRouter(prefix="/stocks", tags=["股票-v2"])


# 获取股票列表（tushare stock_basic）
@router.get(
    "/get-stock-list",
    response_model=StockListResponse,
    summary="获取股票列表",
    response_description="返回标准化的股票列表响应体。",
)
def get_stock_list_v2(
    service: Annotated[StockServiceV2, Depends(get_stock_service_v2)],
) -> StockListResponse:
    # 路由层只负责异常转换，具体取数与组装交给 service 层。
    try:
        data = service.get_stock_list()
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return StockListResponse(
        **success_response(data=data.model_dump(), msg="获取股票列表成功")
    )


# 获取财务关键指标（tushare fina_indicator_vip）：按期限拉全市场，或按 ts_code 拉单只股票
@router.get(
    "/stock-data-single",
    response_model=StockIndicatorResponse,
    # 未返回的字段不输出 null：tushare 默认只返回部分列，全量输出会带一堆恒为 null 的键
    response_model_exclude_none=True,
    summary="获取财务关键指标（全市场 / 单只股票）",
    description=(
        "拉取财务关键指标（tushare fina_indicator_vip），支持两种口径：\n\n"
        "**1）全市场口径（不传 `ts_code`）**\n"
        "一次调用返回某期限下所有股票，一行 = 一只股票的一个报告期"
        "（`period=20250930` 实测约 7175 行 / 5811 只股票）。\n"
        "此时期限条件至少传一个，可组合使用：\n"
        "- `period`：指定单个报告期，如 `20250930`（推荐）\n"
        "- `start_date` / `end_date`：报告期区间\n"
        "- `ann_date`：公告日期\n\n"
        "**2）单只股票口径（传 `ts_code`）**\n"
        "只返回这一只股票的报告期序列，**可以不带期限条件**（单只股票全历史也就一两百行）；"
        "也可以再叠加上面的期限条件做筛选。\n\n"
        "⚠️ 全市场口径下 tushare 单次最多返回 12000 行，**跨多期查询会被静默截断**。"
        "响应里的 `truncated=true` 表示已触及该上限，应改用 `period` 按单期分批拉取。\n\n"
        "`fields` 可选，用于指定返回字段：默认只返回 tushare 文档中标 Y 的字段（实测约 106 列），"
        "需要标 N 的字段（如 `rd_exp` 研发投入）时必须显式指定。\n\n"
        "返回字段为 tushare 原生英文名，常见含义：\n"
        "- `ts_code`：TS 代码（全市场口径下区分记录的关键字段，`fields` 里不要排除）\n"
        "- `eps`：基本每股收益，`bps`：每股净资产，`ocfps`：每股经营现金流\n"
        "- `roe` / `roe_waa` / `roe_dt`：净资产收益率 / 加权 / 扣非\n"
        "- `netprofit_margin`：销售净利率，`grossprofit_margin`：销售毛利率\n"
        "- `debt_to_assets`：资产负债率，`current_ratio`：流动比率\n"
        "- `netprofit_yoy`：归母净利润同比增长率，`tr_yoy`：营业总收入同比增长率\n"
        "- 以 `q_` 开头的是单季度口径\n\n"
        "查不到数据（如该报告期尚未披露）时返回空列表，不视为错误。"
    ),
    response_description="返回标准化的关键指标响应体。",
)
def get_stock_data_single_v2(
    service: Annotated[StockServiceV2, Depends(get_stock_service_v2)],
    ts_code: Annotated[
        str | None,
        Query(
            description=(
                "TS 股票代码，如 `600519.SH`。传了就只查这一只股票（可不带期限条件）；"
                "不传则按期限拉全市场。"
            ),
            examples=["600519.SH"],
        ),
    ] = None,
    period: Annotated[
        str | None,
        Query(
            description="指定报告期（每个季度最后一天的日期），如 `20250930` 表示三季报。",
            examples=["20250930"],
        ),
    ] = None,
    ann_date: Annotated[
        str | None,
        Query(
            description="公告日期，格式 YYYYMMDD。",
            examples=["20251031"],
        ),
    ] = None,
    start_date: Annotated[
        str | None,
        Query(
            description="报告期开始日期，格式 YYYYMMDD。跨多期可能触发 12000 行截断。",
            examples=["20250101"],
        ),
    ] = None,
    end_date: Annotated[
        str | None,
        Query(
            description="报告期结束日期，格式 YYYYMMDD。跨多期可能触发 12000 行截断。",
            examples=["20251231"],
        ),
    ] = None,
    fields: Annotated[
        str | None,
        Query(
            description=(
                "指定返回字段，逗号分隔。不传时只返回 tushare 默认字段（文档中标 Y 的那些）；"
                "需要标 N 的字段（如 `rd_exp` 研发投入）时必须显式指定。"
            ),
            examples=["ts_code,end_date,eps,roe,rd_exp"],
        ),
    ] = None,
) -> StockIndicatorResponse:
    # 路由层只负责参数接收与异常转换，取数逻辑在 service 层。
    try:
        data = service.get_stock_indicators(
            ts_code=ts_code,
            ann_date=ann_date,
            start_date=start_date,
            end_date=end_date,
            period=period,
            fields=fields,
        )
    except InvalidQueryError as exc:
        # 缺少期限条件 / 日期区间颠倒，属于参数错误
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return StockIndicatorResponse(
        **success_response(data=data.model_dump(), msg="获取关键指标成功")
    )


# 获取分红送股数据（tushare dividend）
@router.get(
    "/get-share-out-bonus",
    response_model=ShareOutBonusResponse,
    # 大量日期字段在方案没走到该节点时为空，全量输出会带一堆恒为 null 的键
    response_model_exclude_none=True,
    summary="获取分红送股数据",
    description=(
        "获取分红送股（tushare dividend），一行 = 一只股票某分红年度的某条进度记录。\n\n"
        "**必须至少给一个定位条件**（`ts_code` / `ann_date` / `record_date` / `ex_date` / "
        "`imp_ann_date`），全为空时 tushare 直接报「参数校验失败」；"
        "`div_proc` 只能作为附加过滤，不能单独使用。\n\n"
        "常用查法：\n"
        "- `ts_code=600519.SH`：单只股票的历史分红（实测约 90 行）\n"
        "- `ann_date=20250815`：某公告日全市场的分红公告（实测约 210 行）\n\n"
        "⚠️ 同一 `end_date`（分红年度）通常有多条 `div_proc`：预披露 / 预案 / 股东大会通过 / 实施，"
        "**要取最终方案应筛 `div_proc=实施`**。\n"
        "（`div_proc` 由本服务在返回结果上本地筛选——tushare 该接口不接受它作为入参。）\n\n"
        "⚠️ tushare 单次最多返回 3000 行，`truncated=true` 表示已触及该上限，"
        "应缩小查询范围后分批取。\n\n"
        "返回字段为 tushare 原生英文名：\n"
        "- `ts_code` / `end_date` / `ann_date` / `div_proc`：TS 代码 / 分红年度 / 公告日 / 进度\n"
        "- `stk_div`：每股送转合计，`stk_bo_rate`：每股送股，`stk_co_rate`：每股转增\n"
        "- `cash_div`：每股分红（税后），`cash_div_tax`：每股分红（税前）\n"
        "- `record_date` / `ex_date` / `pay_date` / `div_listdate` / `imp_ann_date`："
        "股权登记日 / 除权除息日 / 派息日 / 红股上市日 / 实施公告日\n"
        "- `base_date` / `base_share`：基准日 / 基准股本（万股），tushare 默认不返回这两列\n\n"
        "查不到数据时返回空列表，不视为错误。"
    ),
    response_description="返回标准化的分红送股响应体。",
)
def get_share_out_bonus_v2(
    service: Annotated[StockServiceV2, Depends(get_stock_service_v2)],
    ts_code: Annotated[
        str | None,
        Query(description="TS 股票代码，如 `600519.SH`。", examples=["600519.SH"]),
    ] = None,
    ann_date: Annotated[
        str | None,
        Query(description="公告日（预案、决案），格式 YYYYMMDD。", examples=["20250815"]),
    ] = None,
    record_date: Annotated[
        str | None,
        Query(description="股权登记日期，格式 YYYYMMDD。", examples=["20260619"]),
    ] = None,
    ex_date: Annotated[
        str | None,
        Query(description="除权除息日，格式 YYYYMMDD。", examples=["20260622"]),
    ] = None,
    imp_ann_date: Annotated[
        str | None,
        Query(description="实施公告日，格式 YYYYMMDD。", examples=["20260613"]),
    ] = None,
    div_proc: Annotated[
        str | None,
        Query(
            description=(
                "实施进度过滤：预披露 / 预案 / 股东大会通过 / 实施。"
                "由本服务在返回结果上本地筛选（tushare 不接受该入参），"
                "所以只能作为附加条件，不能单独使用。"
            ),
            examples=["实施"],
        ),
    ] = None,
) -> ShareOutBonusResponse:
    # 路由层只负责参数接收与异常转换，取数逻辑在 service 层。
    try:
        data = service.get_share_out_bonus(
            ts_code=ts_code,
            ann_date=ann_date,
            record_date=record_date,
            ex_date=ex_date,
            imp_ann_date=imp_ann_date,
            div_proc=div_proc,
        )
    except InvalidQueryError as exc:
        # 缺少定位条件，属于参数错误
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return ShareOutBonusResponse(
        **success_response(data=data.model_dump(), msg="获取分红送股数据成功")
    )


# 获取日线行情（tushare daily）
@router.get(
    "/get-stock-price",
    response_model=StockPriceResponse,
    # 亏损股 PE 为空，全量输出会带一堆恒为 null 的键
    response_model_exclude_none=True,
    summary="获取每日指标（估值 / 换手 / 股本市值）",
    description=(
        "获取每日指标（tushare daily_basic），一行 = 一只股票的一个交易日。\n\n"
        "**注意：这不是日线的开高低收**。本接口只给收盘价 + 换手率/量比 + PE/PB/PS/股息率 + 股本/市值；"
        "要开盘价、最高/最低价、成交量额请用 daily 系列接口。\n\n"
        "参数组合决定查询口径：\n"
        "- **全部不传**：返回最近一个交易日的全市场数据（实测 5580 行），用于同步当日数据\n"
        "- `trade_date=20261209`：指定交易日的全市场；非交易日返回空列表（不报错）\n"
        "- `ts_code=600519.SH`：**只返回该股最近 1 个交易日**（daily_basic 不返回全历史！）\n"
        "- `ts_code` + `start_date` / `end_date`：单只股票的一段每日指标\n\n"
        "⚠️ tushare 单次最多返回 6000 行，**跨多日区间 × 全市场会被静默截断**"
        "（实测跨 2 天就触顶，只拿得到最近两天）。响应里的 `truncated=true` 表示已触及该上限，"
        "应改为按 `trade_date` 单日同步。\n\n"
        "字段口径（tushare 原始单位，不做换算）：\n"
        "- `close`：当日收盘价（元）\n"
        "- `turnover_rate` / `turnover_rate_f`：换手率（%），分别按无限售流通股 / 自由流通股计算\n"
        "- `volume_ratio`：量比（VOL / MA）\n"
        "- `pe` / `pe_ttm`：市盈率（亏损为空，不是 0）；`pb`：市净率；`ps` / `ps_ttm`：市销率\n"
        "- `dv_ratio` / `dv_ttm`：股息率（%），后者为 TTM 口径\n"
        "- `total_share` / `float_share` / `free_share`：总股本 / 流通股本 / 自由流通股本（**万股**）\n"
        "- `total_mv` / `circ_mv`：总市值 / 流通市值（**万元**）"
    ),
    response_description="返回标准化的每日指标响应体。",
)
def get_stock_price_v2(
    service: Annotated[StockServiceV2, Depends(get_stock_service_v2)],
    ts_code: Annotated[
        str | None,
        Query(
            description=(
                "TS 股票代码，如 `600519.SH`（与 `trade_date` 二选一）。"
                "只传它时返回最近 1 个交易日；要历史请叠加区间。"
            ),
            examples=["600519.SH"],
        ),
    ] = None,
    trade_date: Annotated[
        str | None,
        Query(description="交易日期（YYYYMMDD），如 `20261209`。", examples=["20261209"]),
    ] = None,
    start_date: Annotated[
        str | None,
        Query(
            description="开始日期（YYYYMMDD）。跨多日 × 全市场可能触发 6000 行截断。",
            examples=["20261201"],
        ),
    ] = None,
    end_date: Annotated[
        str | None,
        Query(
            description="结束日期（YYYYMMDD）。跨多日 × 全市场可能触发 6000 行截断。",
            examples=["20261208"],
        ),
    ] = None,
) -> StockPriceResponse:
    # 路由层只负责参数接收与异常转换，取数逻辑在 service 层。
    try:
        data = service.get_stock_price(
            ts_code=ts_code,
            trade_date=trade_date,
            start_date=start_date,
            end_date=end_date,
        )
    except InvalidQueryError as exc:
        # 日期区间颠倒，属于参数错误
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return StockPriceResponse(
        **success_response(data=data.model_dump(), msg="获取每日指标成功")
    )


# 获取历史日线（tushare daily）
@router.get(
    "/get-stock-daily",
    response_model=DailyPriceResponse,
    response_model_exclude_none=True,
    summary="获取历史日线（开高低收 / 成交量额）",
    description=(
        "获取历史日线（tushare daily），一行 = 一只股票的一个交易日。\n\n"
        "与 `/get-stock-price`（daily_basic 每日指标）的区别：本接口是开高低收与成交量额，"
        "不含 PE/PB/换手率/市值等估值指标。\n\n"
        "参数组合：\n"
        "- `ts_code` + `start_date` / `end_date`：单只股票的一段历史日线（最常用）\n"
        "- `trade_date`：某个交易日的全市场日线；非交易日返回空列表（不报错）\n"
        "- `ts_code` 不传日期：该股最近若干个交易日\n"
        "- 全部不传：上游默认返回最近交易日全市场\n\n"
        "返回字段（tushare 原始单位，不做换算）：\n"
        "- `open` / `high` / `low` / `close`：开盘价 / 最高价 / 最低价 / 收盘价（元）\n"
        "- `pre_close`：昨收价【除权价】；`change`：涨跌额；`pct_chg`：涨跌幅（%），"
        "基于除权后的昨收计算\n"
        "- `vol`：成交量（手，不包含盘后成交量）；`amount`：成交额（千元，不包含盘后成交额）\n"
        "- `ah_vol`：盘后成交量（手）；`ah_amount`：盘后成交额（千元）。"
        "tushare 默认不返回这两个字段，本接口已通过 `fields` 显式请求\n\n"
        "⚠️ tushare 单次最多返回 6000 行，超过会被截断；响应里的 `truncated=true` "
        "表示已触及上限，应缩小日期区间后分批取。"
    ),
    response_description="返回标准化的历史日线响应体。",
)
def get_stock_daily_v2(
    service: Annotated[StockServiceV2, Depends(get_stock_service_v2)],
    ts_code: Annotated[
        str | None,
        Query(
            description="TS 股票代码，如 `600519.SH`。",
            examples=["600519.SH"],
        ),
    ] = None,
    trade_date: Annotated[
        str | None,
        Query(description="交易日期（YYYYMMDD），如 `20261209`。", examples=["20261209"]),
    ] = None,
    start_date: Annotated[
        str | None,
        Query(
            description="开始日期（YYYYMMDD）。与 `end_date` 配合查区间。",
            examples=["20260101"],
        ),
    ] = None,
    end_date: Annotated[
        str | None,
        Query(
            description="结束日期（YYYYMMDD）。与 `start_date` 配合查区间。",
            examples=["20261231"],
        ),
    ] = None,
) -> DailyPriceResponse:
    # 路由层只负责参数接收与异常转换，取数逻辑在 service 层。
    try:
        data = service.get_stock_daily(
            ts_code=ts_code,
            trade_date=trade_date,
            start_date=start_date,
            end_date=end_date,
        )
    except InvalidQueryError as exc:
        # 日期区间颠倒，属于参数错误
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return DailyPriceResponse(
        **success_response(data=data.model_dump(), msg="获取历史日线成功")
    )


# 获取历史股东人数（tushare stk_holdernumber）
@router.get(
    "/get-shareholder-total",
    response_model=ShareholderTotalResponse,
    # holder_num 偶有空值，全量输出会带 null 键
    response_model_exclude_none=True,
    summary="获取历史股东人数",
    description=(
        "获取历史股东户数（tushare stk_holdernumber），"
        "一行 = 一只股票一个报告期末的股东户数。\n\n"
        "参数都是可选的，组合决定查询口径：\n"
        "- `ts_code=600519.SH`：单只股票的全部历史（实测 108 行，按报告期倒序）\n"
        "- `ts_code` + `enddate=20260930`：精确到某一期（1 行）\n"
        "- `enddate=20260930`：某一报告期的全市场\n"
        "- `start_date` / `end_date`：按**公告日**区间过滤（单周约 1785 行）\n"
        "- 全不传：全市场最新一批（约 5500 行）\n\n"
        "⚠️ 注意两个名字相近但含义不同的参数：\n"
        "- `enddate`：**截止日期**（报告期末，如 `20260930`）\n"
        "- `end_date`：**公告结束日期**（与 `start_date` 组成公告日区间）\n\n"
        "⚠️ tushare 单次最多返回 5500 行（实测：各种全市场口径都停在这个数），"
        "`truncated=true` 表示已触及上限、数据可能不完整，"
        "应缩小公告日区间或改用 `ts_code` / `enddate` 精确定位后分批取。\n\n"
        "返回字段：`ts_code` TS 代码，`ann_date` 公告日期，"
        "`end_date` 截止日期（报告期末），`holder_num` 股东户数。\n\n"
        "查不到数据时返回空列表，不视为错误。"
    ),
    response_description="返回标准化的股东户数响应体。",
)
def get_shareholder_total_v2(
    service: Annotated[StockServiceV2, Depends(get_stock_service_v2)],
    ts_code: Annotated[
        str | None,
        Query(description="TS 股票代码，如 `600519.SH`。", examples=["600519.SH"]),
    ] = None,
    ann_date: Annotated[
        str | None,
        Query(description="公告日期（YYYYMMDD），单日。", examples=["20261031"]),
    ] = None,
    enddate: Annotated[
        str | None,
        Query(
            description="截止日期（报告期末，YYYYMMDD）。注意区别于 `end_date`。",
            examples=["20260930"],
        ),
    ] = None,
    start_date: Annotated[
        str | None,
        Query(
            description="公告开始日期（YYYYMMDD）。",
            examples=["20261101"],
        ),
    ] = None,
    end_date: Annotated[
        str | None,
        Query(
            description="公告结束日期（YYYYMMDD）。注意区别于 `enddate`。",
            examples=["20261130"],
        ),
    ] = None,
) -> ShareholderTotalResponse:
    # 路由层只负责参数接收与异常转换，取数逻辑在 service 层。
    try:
        data = service.get_shareholder_total(
            ts_code=ts_code,
            ann_date=ann_date,
            enddate=enddate,
            start_date=start_date,
            end_date=end_date,
        )
    except InvalidQueryError as exc:
        # 公告日区间颠倒，属于参数错误
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return ShareholderTotalResponse(
        **success_response(data=data.model_dump(), msg="获取股东户数成功")
    )


# 获取利润表（tushare income_vip）
@router.get(
    "/get-income-statement",
    response_model=IncomeStatementResponse,
    # 大量科目在具体公司/行业下为空，全量输出会带一堆恒为 null 的键
    response_model_exclude_none=True,
    summary="获取利润表（单只股票）",
    description=(
        "获取上市公司利润表（tushare income_vip），"
        "一行 = 一只股票一个报告期的一种报表类型。\n\n"
        "**只支持按单只股票查询**：`ts_code` 必填（tushare 该接口文档也是 Y）。\n\n"
        "参数说明：\n"
        "- `ts_code`：TS 股票代码，如 `600519.SH`\n"
        "- `period`：报告期（每个季度最后一天的日期，如 `20171231` 表示年报、"
        "`20250930` 表示三季报）\n"
        "- `start_date` / `end_date`：**报告期**开始/结束日期区间（YYYYMMDD），不是公告日\n"
        "- `report_type`：报表类型，只支持以下两种；不传时按 tushare 默认（1）\n"
        "  - `1`：合并报表 —— 累计口径（一季度=Q1，中报=Q1+Q2，年报=全年）\n"
        "  - `2`：单季合并 —— 单季口径（只含本季度）\n\n"
        "⚠️ 容易混淆的是两个 `end_date`：\n"
        "- 入参 `end_date`：**报告期**区间的结束日期\n"
        "- 返回字段 `end_date`：报告期（如 `20260930` 表示三季报）\n\n"
        "返回字段（tushare 原生英文名），常用科目：\n"
        "- 表头：`ts_code` / `ann_date` / `f_ann_date` / `end_date` 报告期 / "
        "`report_type` / `comp_type` 公司类型 / `end_type` 报告期类型\n"
        "- 每股：`basic_eps` 基本每股收益，`diluted_eps` 稀释每股收益\n"
        "- 收入：`total_revenue` 营业总收入，`revenue` 营业收入\n"
        "- 成本费用：`total_cogs` 营业总成本，`oper_cost` 营业成本，`sell_exp` 销售费用，"
        "`admin_exp` 管理费用，`fin_exp` 财务费用，`rd_exp` 研发费用\n"
        "- 利润：`operate_profit` 营业利润，`total_profit` 利润总额，`income_tax` 所得税费用，"
        "`n_income` 净利润（含少数股东损益），`n_income_attr_p` 归母净利润\n"
        "- 其他：`ebit` / `ebitda`，`update_flag` 更新标识（1 最新 / 0 修正前）\n\n"
        "文档标 N 的 10 个字段（如 `oth_income` 其他收益、`credit_impa_loss` 信用减值损失）"
        "默认不返回，字段定义保留但通常为 null。\n\n"
        "⚠️ `truncated=true` 表示返回行数触及单次上限 10000，应缩小公告日区间后分批取。\n\n"
        "查不到数据时返回空列表，不视为错误。"
    ),
    response_description="返回标准化的利润表响应体。",
)
def get_income_statement_v2(
    service: Annotated[StockServiceV2, Depends(get_stock_service_v2)],
    ts_code: Annotated[
        str,
        Query(
            description="TS 股票代码（必填），如 `600519.SH`。",
            examples=["600519.SH"],
        ),
    ],
    period: Annotated[
        str | None,
        Query(
            description=(
                "报告期（每个季度最后一天的日期），如 `20171231` 表示年报、"
                "`20250930` 表示三季报。"
            ),
            examples=["20250930"],
        ),
    ] = None,
    start_date: Annotated[
        str | None,
        Query(
            description="报告期开始日期（YYYYMMDD）。注意是报告期，不是公告日。",
            examples=["20260101"],
        ),
    ] = None,
    end_date: Annotated[
        str | None,
        Query(
            description="报告期结束日期（YYYYMMDD）。注意是报告期，不是公告日。",
            examples=["20261231"],
        ),
    ] = None,
    report_type: Annotated[
        str | None,
        Query(
            description=(
                "报表类型：`1` 合并报表（累计口径，tushare 默认）/ `2` 单季合并（单季口径）。"
                "只支持 1 和 2。"
            ),
            examples=["1"],
        ),
    ] = None,
) -> IncomeStatementResponse:
    # 路由层只负责参数接收与异常转换，取数逻辑在 service 层。
    try:
        data = service.get_income_statement(
            ts_code=ts_code,
            period=period,
            start_date=start_date,
            end_date=end_date,
            report_type=report_type,
        )
    except InvalidQueryError as exc:
        # ts_code 为空 / 日期区间颠倒 / report_type 非法，属于参数错误
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return IncomeStatementResponse(
        **success_response(data=data.model_dump(), msg="获取利润表成功")
    )


# 获取资产负债表（tushare balancesheet_vip）
@router.get(
    "/get-balance-sheet",
    response_model=BalanceSheetResponse,
    # 大量科目在具体公司/行业下为空，全量输出会带一堆恒为 null 的键
    response_model_exclude_none=True,
    summary="获取资产负债表（单只股票）",
    description=(
        "获取上市公司资产负债表（tushare balancesheet_vip），"
        "一行 = 一只股票一个报告期的一种报表类型。\n\n"
        "**只支持按单只股票查询**：`ts_code` 必填（tushare 该接口文档也是 Y）。\n\n"
        "参数说明：\n"
        "- `ts_code`：TS 股票代码，如 `600519.SH`\n"
        "- `period`：报告期（每个季度最后一天的日期，如 `20171231` 表示年报、"
        "`20170630` 表示半年报、`20170930` 表示三季报）\n"
        "- `start_date` / `end_date`：**公告日**开始/结束日期区间（YYYYMMDD）\n"
        "- `report_type`：报表类型，只支持以下两种；不传时按 tushare 默认（1）\n"
        "  - `1`：合并报表\n"
        "  - `2`：单季合并\n\n"
        "返回字段（tushare 原生英文名），常用科目：\n"
        "- 表头：`ts_code` / `ann_date` / `f_ann_date` / `end_date` 报告期 / "
        "`report_type` / `comp_type` 公司类型 / `end_type` 报告期类型\n"
        "- 资产：`total_assets` 资产总计，`total_cur_assets` 流动资产合计，"
        "`total_nca` 非流动资产合计，`money_cap` 货币资金，`accounts_receiv` 应收账款，"
        "`inventories` 存货，`fix_assets` 固定资产，`goodwill` 商誉\n"
        "- 负债：`total_liab` 负债合计，`total_cur_liab` 流动负债合计，`total_ncl` 非流动负债合计，"
        "`st_borr` 短期借款，`lt_borr` 长期借款，`acct_payable` 应付账款\n"
        "- 权益：`total_hldr_eqy_exc_min_int` 股东权益合计(不含少数股东权益)，"
        "`total_hldr_eqy_inc_min_int` 股东权益合计(含少数股东权益)，"
        "`minority_int` 少数股东权益，`total_liab_hldr_eqy` 负债及股东权益总计\n"
        "- 其他：`update_flag` 更新标识（1 最新 / 0 修正前）\n\n"
        "文档标 N 的 6 个字段（如 `use_right_assets` 使用权资产、`lease_liab` 租赁负债）"
        "默认不返回，字段定义保留但通常为 null。\n\n"
        "⚠️ `truncated=true` 表示返回行数触及单次上限 10000，应改用 `period` 按单期分批取。\n\n"
        "查不到数据时返回空列表，不视为错误。"
    ),
    response_description="返回标准化的资产负债表响应体。",
)
def get_balance_sheet_v2(
    service: Annotated[StockServiceV2, Depends(get_stock_service_v2)],
    ts_code: Annotated[
        str,
        Query(
            description="TS 股票代码（必填），如 `600519.SH`。",
            examples=["600519.SH"],
        ),
    ],
    period: Annotated[
        str | None,
        Query(
            description=(
                "报告期（每个季度最后一天的日期），如 `20171231` 表示年报、"
                "`20170630` 表示半年报、`20170930` 表示三季报。"
            ),
            examples=["20250930"],
        ),
    ] = None,
    report_type: Annotated[
        str | None,
        Query(
            description=(
                "报表类型：`1` 合并报表 / `2` 单季合并。只支持 1 和 2；"
                "不传时按 tushare 默认（1）。"
            ),
            examples=["1"],
        ),
    ] = None,
    start_date: Annotated[
        str | None,
        Query(
            description="公告日开始日期（YYYYMMDD）。",
            examples=["20260101"],
        ),
    ] = None,
    end_date: Annotated[
        str | None,
        Query(
            description="公告日结束日期（YYYYMMDD）。",
            examples=["20261231"],
        ),
    ] = None,
) -> BalanceSheetResponse:
    # 路由层只负责参数接收与异常转换，取数逻辑在 service 层。
    try:
        data = service.get_balance_sheet(
            ts_code=ts_code,
            period=period,
            report_type=report_type,
            start_date=start_date,
            end_date=end_date,
        )
    except InvalidQueryError as exc:
        # ts_code 为空 / 日期区间颠倒 / report_type 非法，属于参数错误
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return BalanceSheetResponse(
        **success_response(data=data.model_dump(), msg="获取资产负债表成功")
    )


# 获取现金流量表（tushare cashflow_vip）
@router.get(
    "/get-cashflow-statement",
    response_model=CashflowResponse,
    # 大量科目在具体公司/行业下为空，全量输出会带一堆恒为 null 的键
    response_model_exclude_none=True,
    summary="获取现金流量表（单只股票）",
    description=(
        "获取上市公司现金流量表（tushare cashflow_vip），"
        "一行 = 一只股票一个报告期的一种报表类型。\n\n"
        "**只支持按单只股票查询**：`ts_code` 必填（tushare 该接口文档也是 Y）。\n\n"
        "参数说明：\n"
        "- `ts_code`：TS 股票代码，如 `600519.SH`\n"
        "- `period`：报告期（每个季度最后一天的日期，如 `20171231` 表示年报、"
        "`20170630` 表示半年报、`20170930` 表示三季报）\n"
        "- `start_date` / `end_date`：**公告日**开始/结束日期区间（YYYYMMDD）\n"
        "- `report_type`：报表类型，只支持以下两种；不传时按 tushare 默认（1）\n"
        "  - `1`：合并报表\n"
        "  - `2`：单季合并\n\n"
        "返回字段（tushare 原生英文名），常用科目：\n"
        "- 表头：`ts_code` / `ann_date` / `f_ann_date` / `end_date` 报告期 / "
        "`comp_type` 公司类型 / `report_type` / `end_type` 报告期类型\n"
        "- 经营活动：`c_inf_fr_operate_a` 经营活动现金流入小计，"
        "`st_cash_out_act` 经营活动现金流出小计，`n_cashflow_act` 经营活动产生的现金流量净额\n"
        "- 投资活动：`stot_inflows_inv_act` 投资活动现金流入小计，"
        "`stot_out_inv_act` 投资活动现金流出小计，`n_cashflow_inv_act` 投资活动产生的现金流量净额\n"
        "- 筹资活动：`stot_cash_in_fnc_act` 筹资活动现金流入小计，"
        "`stot_cashout_fnc_act` 筹资活动现金流出小计，`n_cash_flows_fnc_act` 筹资活动产生的现金流量净额\n"
        "- 汇总：`eff_fx_flu_cash` 汇率变动对现金的影响，`n_incr_cash_cash_equ` 现金及现金等价物净增加额，"
        "`c_cash_equ_beg_period` 期初余额，`c_cash_equ_end_period` 期末余额\n"
        "- 其他：`update_flag` 更新标识（1 最新）\n\n"
        "⚠️ `truncated=true` 表示返回行数触及单次上限 10000，应改用 `period` 按单期分批取。\n\n"
        "查不到数据时返回空列表，不视为错误。"
    ),
    response_description="返回标准化的现金流量表响应体。",
)
def get_cashflow_statement_v2(
    service: Annotated[StockServiceV2, Depends(get_stock_service_v2)],
    ts_code: Annotated[
        str,
        Query(
            description="TS 股票代码（必填），如 `600519.SH`。",
            examples=["600519.SH"],
        ),
    ],
    period: Annotated[
        str | None,
        Query(
            description=(
                "报告期（每个季度最后一天的日期），如 `20171231` 表示年报、"
                "`20170630` 表示半年报、`20170930` 表示三季报。"
            ),
            examples=["20250930"],
        ),
    ] = None,
    report_type: Annotated[
        str | None,
        Query(
            description=(
                "报表类型：`1` 合并报表 / `2` 单季合并。只支持 1 和 2；"
                "不传时按 tushare 默认（1）。"
            ),
            examples=["1"],
        ),
    ] = None,
    start_date: Annotated[
        str | None,
        Query(
            description="公告日开始日期（YYYYMMDD）。",
            examples=["20260101"],
        ),
    ] = None,
    end_date: Annotated[
        str | None,
        Query(
            description="公告日结束日期（YYYYMMDD）。",
            examples=["20261231"],
        ),
    ] = None,
) -> CashflowResponse:
    # 路由层只负责参数接收与异常转换，取数逻辑在 service 层。
    try:
        data = service.get_cashflow_statement(
            ts_code=ts_code,
            period=period,
            report_type=report_type,
            start_date=start_date,
            end_date=end_date,
        )
    except InvalidQueryError as exc:
        # ts_code 为空 / 日期区间颠倒 / report_type 非法，属于参数错误
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return CashflowResponse(
        **success_response(data=data.model_dump(), msg="获取现金流量表成功")
    )


# 获取申万行业分类（tushare index_classify）
@router.get(
    "/get-industry-classify",
    response_model=IndustryClassifyResponse,
    response_model_exclude_none=True,
    summary="获取申万行业分类",
    description=(
        "获取申万行业分类树（tushare index_classify），一行 = 一个申万行业节点。\n\n"
        "参数均可选：\n"
        "- `index_code`：指数代码，如 `801010.SI`\n"
        "- `level`：行业分级，`L1` 一级 / `L2` 二级 / `L3` 三级\n"
        "- `parent_code`：父级行业代码（查该行业的下级分类）\n\n"
        "分类版本固定为 `SW2021`（申万2021版），不提供 `src` 入参。\n\n"
        "返回字段：`index_code` 指数代码、`industry_name` 行业名称、`level` 分级、"
        "`industry_code` 行业代码、`is_pub` 是否发布、`parent_code` 父级代码。\n\n"
        "查不到数据时返回空列表，不视为错误。"
    ),
    response_description="返回标准化的申万行业分类响应体。",
)
def get_industry_classify_v2(
    service: Annotated[StockServiceV2, Depends(get_stock_service_v2)],
    index_code: Annotated[
        str | None,
        Query(description="指数代码，如 `801010.SI`。", examples=["801010.SI"]),
    ] = None,
    level: Annotated[
        str | None,
        Query(description="行业分级：`L1` 一级 / `L2` 二级 / `L3` 三级。", examples=["L1"]),
    ] = None,
    parent_code: Annotated[
        str | None,
        Query(description="父级行业代码，如 `801010.SI`。", examples=["801010.SI"]),
    ] = None,
) -> IndustryClassifyResponse:
    try:
        data = service.get_industry_classify(
            index_code=index_code,
            level=level,
            parent_code=parent_code,
        )
    except InvalidQueryError as exc:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return IndustryClassifyResponse(
        **success_response(data=data.model_dump(), msg="获取申万行业分类成功")
    )


# 获取申万行业成分（tushare index_member_all）
@router.get(
    "/get-industry-member",
    response_model=IndustryMemberResponse,
    response_model_exclude_none=True,
    summary="获取申万行业成分",
    description=(
        "获取申万行业成分股（tushare index_member_all），"
        "一行 = 一只股票在一个申万行业中的归属记录（含纳入/剔除日期）。\n\n"
        "参数均可选：\n"
        "- `l1_code` / `l2_code` / `l3_code`：申万一/二/三级行业代码，如 `801010.SI`\n"
        "- `ts_code`：TS 股票代码，如 `600519.SH`\n"
        "- `is_new`：是否最新，`Y` 是 / `N` 否（只取当前最新成分传 `Y`）\n\n"
        "返回字段：`l1_code`/`l1_name`、`l2_code`/`l2_name`、`l3_code`/`l3_name`、"
        "`ts_code` 股票代码、`name` 股票名称、`in_date` 纳入日期、`out_date` 剔除日期、"
        "`is_new` 是否最新。\n\n"
        "⚠️ `truncated=true` 表示返回行数触及单次上限 10000，应缩小行业范围或加 `is_new=Y` 后分批取。\n\n"
        "查不到数据时返回空列表，不视为错误。"
    ),
    response_description="返回标准化的申万行业成分响应体。",
)
def get_industry_member_v2(
    service: Annotated[StockServiceV2, Depends(get_stock_service_v2)],
    l1_code: Annotated[
        str | None,
        Query(description="申万一级行业代码，如 `801010.SI`。", examples=["801010.SI"]),
    ] = None,
    l2_code: Annotated[
        str | None,
        Query(description="申万二级行业代码。", examples=["801011.SI"]),
    ] = None,
    l3_code: Annotated[
        str | None,
        Query(description="申万三级行业代码。", examples=["801011.SI"]),
    ] = None,
    ts_code: Annotated[
        str | None,
        Query(description="TS 股票代码，如 `600519.SH`。", examples=["600519.SH"]),
    ] = None,
    is_new: Annotated[
        str | None,
        Query(description="是否最新：`Y` 是 / `N` 否。", examples=["Y"]),
    ] = None,
) -> IndustryMemberResponse:
    try:
        data = service.get_industry_member(
            l1_code=l1_code,
            l2_code=l2_code,
            l3_code=l3_code,
            ts_code=ts_code,
            is_new=is_new,
        )
    except InvalidQueryError as exc:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return IndustryMemberResponse(
        **success_response(data=data.model_dump(), msg="获取申万行业成分成功")
    )
