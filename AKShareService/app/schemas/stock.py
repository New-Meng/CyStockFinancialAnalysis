from datetime import date
from typing import Any

from pydantic import BaseModel, Field

# 获取名称和code码的响应模型
class StockCodeMapName(BaseModel):
    code: str = Field(description="股票代码。", examples=["600519"])
    name: str = Field(description="股票名称。", examples=["贵州茅台"])
    type: str = Field(
        description="股票类型：`A`=A 股，`B`=B 股。",
        examples=["A", "B"],
    )
    bourse: str = Field(
        description="交易所标识：`sh`=上交所，`sz`=深交所，`bj`=北交所。",
        examples=["sh", "sz", "bj"],
    )
    bourse_name: str = Field(
        description="交易所中文全称。",
        examples=["上海证券交易所"],
    )

class StockNameCodeListData(BaseModel):
    items: list[StockCodeMapName] = Field(description="股票名称和代码映射列表。")
    total: int = Field(description="总记录数。", examples=[1000])

class StockNameCodeListResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取股票名称和代码映射成功"])
    data: StockNameCodeListData = Field(description="股票名称和代码映射数据主体。")


class StockQuoteMeta(BaseModel):
    source: str = Field(description="数据来源说明。", examples=["akshare"])
    note: str = Field(
        description="补充说明，便于调用方确认数据口径。",
        examples=["同花顺关键指标（akshare.stock_financial_key_indicator_ths，按报告期）。"],
    )


class StockQuoteData(BaseModel):
    symbol: str = Field(description="股票代码。", examples=["600519"])
    market: str = Field(description="市场标识。", examples=["CN"])
    indicator: str = Field(description="财报查询口径。", examples=["按报告期"])
    items: list[dict[str, Any]] = Field(description="akshare 原始关键指标记录列表。")
    meta: StockQuoteMeta | None = Field(
        default=None,
        description="股票元信息。只有在 include_meta=true 时返回。",
    )


class StockQuoteResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取关键指标成功"])
    data: StockQuoteData = Field(description="股票数据主体。")

    model_config = {
        "json_schema_extra": {
            "example": {
                "code": 0,
                "msg": "获取关键指标成功",
                "data": {
                    "symbol": "600519",
                    "market": "CN",
                    "indicator": "按报告期",
                    "items": [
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
                    ],
                    "meta": {
                        "source": "akshare",
                        "note": "同花顺关键指标（akshare.stock_financial_key_indicator_ths，按报告期）。",
                    },
                },
            }
        }
    }


class StockShareOutBonusItem(BaseModel):
    """历史分红详情单条记录。

    字段名为英文（Swagger 展示英文字段名）；中文含义见各字段 description。
    service 层负责把 akshare 中文列名映射为这里的英文字段名。
    注意：日期字段是 datetime.date；分红总额/比率为带单位的字符串（如 "7.07亿"、"35.86%"），
    因此用 str 而非 float。
    """

    report_period: str = Field(description="报告期。", examples=["2003年报"])
    board_date: date | None = Field(default=None, description="董事会日期。")
    shareholder_meeting_notice_date: date | None = Field(
        default=None, description="股东大会预案公告日期。"
    )
    implementation_notice_date: date | None = Field(
        default=None, description="实施公告日。"
    )
    bonus_plan: str | None = Field(default=None, description="分红方案说明。")
    a_share_record_date: date | None = Field(default=None, description="A股股权登记日。")
    a_share_ex_dividend_date: date | None = Field(default=None, description="A股除权除息日。")
    total_bonus: str | None = Field(default=None, description="分红总额（含单位，如 7.07亿）。")
    plan_progress: str | None = Field(default=None, description="方案进度。")
    dividend_payout_ratio: str | None = Field(
        default=None, description="股利支付率（如 35.86%）。"
    )
    pre_tax_dividend_yield: str | None = Field(
        default=None, description="税前分红率（如 1.01%）。"
    )


class StockShareOutBonusData(BaseModel):
    symbol: str = Field(description="股票代码。", examples=["600519"])
    items: list[StockShareOutBonusItem] = Field(description="历史分红详情记录列表。")


class StockShareOutBonusResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取历史分红数据成功"])
    data: StockShareOutBonusData = Field(description="历史分红数据主体。")


class StockPriceData(BaseModel):
    symbol: str = Field(description="股票代码。", examples=["600519"])
    adjust: str = Field(description="复权方式。", examples=[""])
    start_date: str = Field(description="开始日期，格式 YYYYMMDD。", examples=["20250101"])
    end_date: str = Field(description="结束日期，格式 YYYYMMDD。", examples=["20250131"])
    items: list[dict[str, Any]] = Field(description="akshare 原始股价记录列表。")


class StockPriceResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取指定时间的股价成功"])
    data: StockPriceData = Field(description="股价数据主体。")



# 股东数量数据模型定义
class StockShareholderTotalItem(BaseModel):
    """股东户数详情单条记录。

    字段名为英文（Swagger 展示英文字段名）；中文含义见各字段 description。
    service 层负责把 akshare 中文列名映射为这里的英文字段名。
    日期字段用 date（akshare 返回的是日期对象，直接声明 str 会校验失败）。
    """

    end_date: date = Field(description="股东户数统计截止日。", examples=["2013-03-31"])
    interval_change_rate: float | None = Field(default=None, description="区间涨跌幅（%）。")
    holder_num: int | None = Field(default=None, description="本次股东户数。")
    prev_holder_num: int | None = Field(default=None, description="上次股东户数。")
    holder_num_change: int | None = Field(default=None, description="股东户数增减。")
    holder_num_ratio: float | None = Field(default=None, description="股东户数增减比例（%）。")
    avg_market_cap: float | None = Field(default=None, description="户均持股市值。")
    avg_hold_num: float | None = Field(default=None, description="户均持股数量。")
    total_market_cap: float | None = Field(default=None, description="总市值。")
    total_shares: float | None = Field(default=None, description="总股本。")
    share_change: int | None = Field(default=None, description="股本变动。")
    change_reason: str | None = Field(default=None, description="股本变动原因。")
    notice_date: date | None = Field(default=None, description="股东户数公告日期。")
    code: str = Field(description="股票代码。", examples=["600900"])
    name: str = Field(description="股票名称。", examples=["长江电力"])


class StockShareholderTotalData(BaseModel):
    symbol: str = Field(description="股票代码。", examples=["600519"])
    items: list[StockShareholderTotalItem] = Field(description="股东户数详情记录列表。")
    total: int = Field(description="总记录数。", examples=[1000])


class StockShareholderTotalResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取股东总数成功"])
    data: StockShareholderTotalData = Field(description="股东总数数据主体。")


# 三大财务报表获取
class StockFinancialReportsData(BaseModel):
    """三大财务报表数据主体。

    三张表用独立字段承载而不是堆叠成一个列表：报表数量固定且语义互斥，
    独立字段能让下游（Kotlin 服务）直接按名取用，无需再按标记位过滤。
    字段值均为 akshare 原始长表记录，字段清洗在消费端完成。
    """

    symbol: str = Field(description="股票代码。", examples=["600519"])
    balance_sheet: list[dict[str, Any]] = Field(
        default_factory=list, description="资产负债表记录列表。"
    )
    profit_sheet: list[dict[str, Any]] = Field(
        default_factory=list, description="利润表记录列表。"
    )
    cash_flow_sheet: list[dict[str, Any]] = Field(
        default_factory=list, description="现金流量表记录列表。"
    )


class StockFinancialReportsResponse(BaseModel):
    code: int = Field(description="业务状态码，0 表示成功。", examples=[0])
    msg: str = Field(description="接口处理结果说明。", examples=["获取三大财务报表成功"])
    data: StockFinancialReportsData = Field(description="三大财务报表数据主体。")