from datetime import date
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, HTTPException, Query, status

from app.api.deps import get_stock_service
from app.core.response import success_response
from app.schemas.v1.stock import (
    StockPriceResponse,
    StockQuoteResponse,
    StockShareOutBonusResponse,
    StockNameCodeListResponse,
    StockShareholderTotalResponse,
    StockFinancialReportsResponse
)
from app.services.v1.stock_service import StockDataUnavailableError, StockService

router = APIRouter(prefix="/stocks", tags=["股票-v1"])

@router.get(
    "/get-stock-list",
    response_model=StockNameCodeListResponse,
    summary="获取股票列表",
    response_description="返回标准化的股票列表响应体。",
)
def get_stock_list(
    stock_service: StockService = Depends(get_stock_service),
) -> StockNameCodeListResponse:
    return success_response(data=stock_service.get_stock_name_code(), msg="获取股票列表成功")


@router.get(
    "/stock-data-single",
    response_model=StockQuoteResponse,
    summary="获取股票关键指标",
    description=(
        "根据股票代码查询同花顺关键指标数据。\n\n"
        "数据来源为 akshare（stock_financial_key_indicator_ths，按报告期），"
        "symbol 支持 `600519`、`sh600519`、`600519.SH` 等写法。\n\n"
        "返回结果中的 `items[*].metric_name` 为 akshare 原始指标名，常见含义如下：\n"
        "- `assets_debt_ratio`：资产负债率\n"
        "- `basic_eps`：基本每股收益\n"
        "- `business_cycle`：营业周期\n"
        "- `calc_per_net_assets`：每股净资产\n"
        "- `calculate_operating_income_total_yoy_growth_ratio`：营业总收入同比增长率\n"
        "- `calculate_parent_holder_net_profit_yoy_growth_ratio`：归母净利润同比增长率\n"
        "- `conservative_quick_ratio`：保守速动比率\n"
        "- `current_ratio`：流动比率\n"
        "- `deduct_net_profit_yoy_growth_ratio`：扣非净利润同比增长率\n"
        "- `equity_ratio`：产权比率\n"
        "- `index_deduct_holder_net_profit`：扣非净利润\n"
        "- `index_full_diluted_roe`：净资产收益率-摊薄\n"
        "- `index_per_operating_cash_flow_net`：每股经营现金流\n"
        "- `index_weighted_avg_roe`：净资产收益率-加权\n"
        "- `inventory_turnover_days`：存货周转天数\n"
        "- `inventory_turnover_ratio`：存货周转率\n"
        "- `operating_income_total`：营业总收入\n"
        "- `parent_holder_net_profit`：归母净利润\n"
        "- `per_capital_reserve`：每股资本公积金\n"
        "- `per_undistributed_profits`：每股未分配利润\n"
        "- `quick_ratio`：速动比率\n"
        "- `receive_accounts_turnover_days`：应收账款周转天数\n"
        "- `sale_gross_margin`：销售毛利率\n"
        "- `sale_net_interest_ratio`：销售净利率"
    ),
    response_description="返回标准化的股票数据响应体。",
)
def get_stock_data_single(
    service: Annotated[StockService, Depends(get_stock_service)],
    symbol: Annotated[
        str,
        Query(
            ...,
            description="股票代码，例如 `600519`、`000001`。",
            min_length=1,
            examples=["600519"],
        ),
    ],
    market: Annotated[
        str,
        Query(
            description="市场标识，默认 `CN` 表示 A 股市场。",
            examples=["CN"],
        ),
    ] = "CN",
    include_meta: Annotated[
        bool,
        Query(
            description="是否返回数据来源等元信息，便于调用方联调时确认数据出处。",
        ),
    ] = True,
) -> StockQuoteResponse:
    # 路由层只负责参数接收和异常转换，具体取数与组装交给 service 层。
    try:
        data = service.get_stock_data_single(
            symbol=symbol, market=market, include_meta=include_meta
        )
    except ValueError as exc:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return StockQuoteResponse(
        **success_response(data=data.model_dump(), msg="获取关键指标成功")
    )


# 获取历史分红数据
@router.get(
    "/get-share-out-bonus",
    response_model=StockShareOutBonusResponse,
    summary="获取历史分红数据",
)
def get_share_out_bonus(
    service: Annotated[StockService, Depends(get_stock_service)],
    symbol: Annotated[
        str,
        Query(
            ...,
            description="股票代码，例如 `600519`、`000001`。",
            min_length=1,
            examples=["600519"],
        ),
    ],
) -> StockShareOutBonusResponse:
    try:
        data = service.get_share_out_bonus(symbol=symbol)
    except ValueError as exc:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return StockShareOutBonusResponse(
        **success_response(data=data.model_dump(), msg="获取历史分红数据成功")
    )


# 获取指定时间的股价
@router.get(
    "/get-stock-price",
    response_model=StockPriceResponse,
    summary="获取指定时间的股价",
)
def get_stock_price(
    service: Annotated[StockService, Depends(get_stock_service)],
    symbol: Annotated[
        str,
        Query(
            ...,
            description="股票代码，例如 `600519`、`000001`。",
            min_length=1,
            examples=["600519"],
        ),
    ],
    start_date: Annotated[
        date | None,
        Query(description="开始日期，默认当天。"),
    ] = None,
    end_date: Annotated[
        date | None,
        Query(description="结束日期，默认当天。"),
    ] = None,
    adjust: Annotated[
        Literal["", "qfq", "hfq"],
        Query(description="复权方式：空字符串=不复权，`qfq`=前复权，`hfq`=后复权。"),
    ] = "",
) -> StockPriceResponse:
    try:
        data = service.get_stock_price(
            symbol=symbol,
            start_date=start_date,
            end_date=end_date,
            adjust=adjust,
        )
    except ValueError as exc:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return StockPriceResponse(
        **success_response(data=data.model_dump(), msg="获取指定时间的股价成功")
    )

@router.get(
    "/get-shareholder-total",
    response_model=StockShareholderTotalResponse,
    summary="获取股东总数",
)
def get_shareholder_total(
    service: Annotated[StockService, Depends(get_stock_service)],
    symbol: Annotated[
        str,
        Query(
            ...,
            description="股票代码，例如 `600519`、`000001`。",
            min_length=1,
            examples=["600519"],
        ),
    ],
) -> StockShareholderTotalResponse:
    try:
        data = service.get_shareholder_total(symbol=symbol)
    except ValueError as exc:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return StockShareholderTotalResponse(
        **success_response(data=data.model_dump(), msg="获取股东总数成功")
    )


@router.get(
    "/get-financial-reports",
    response_model=StockFinancialReportsResponse,
    summary="获取三大财务报表",
    description=(
        "根据股票代码查询同花顺三大财务报表。\n\n"
        "数据来源为 akshare（stock_balance_sheet_ths / stock_profit_sheet_ths / "
        "stock_cash_flow_sheet_ths）。\n\n"
        "三张表分别放在 data 的 `balance_sheet`、`profit_sheet`、`cash_flow_sheet` 字段中，"
        "记录为 akshare 原始长表结构，列名映射与清洗由调用方完成。"
    ),
)
def get_financial_reports(
    service: Annotated[StockService, Depends(get_stock_service)],
    symbol: Annotated[
        str,
        Query(
            ...,
            description="股票代码，例如 `600519`、`000001`。",
            min_length=1,
            examples=["600519"],
        ),
    ],
    indicator: Annotated[
        str,
        Query(
            description=(
                "财报查询口径，默认 `按报告期`。"
                "可选：`按报告期`/`一季度`/`二季度`/`三季度`/`四季度`/`按年度`。"
            ),
            examples=["按报告期"],
        ),
    ] = "按报告期",
) -> StockFinancialReportsResponse:
    try:
        data = service.get_financial_reports(symbol=symbol, indicator=indicator)
    except ValueError as exc:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)
        ) from exc
    except StockDataUnavailableError as exc:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY, detail=str(exc)
        ) from exc

    return StockFinancialReportsResponse(
        **success_response(data=data.model_dump(), msg="获取三大财务报表成功")
    )