package com.example.StocktKtService.mybatis.entity.reptilecallv2

/**
 * 股票基础信息 v2 实体，对应表 stock_code_name_v2。
 *
 * 「原封不动」是这个实体的核心约定：字段与 `GET /api/v2/stocks/get-stock-list`
 * 返回的 17 个 tushare 原生字段一一对应，不做任何转换。
 * 特别是 listDate / delistDate 保持 "YYYYMMDD" 字符串，
 * 不在这里转 LocalDate（表列也是 VARCHAR(8)，见 建表sql/stock.sql）。
 *
 * 字段用 var + 全默认值：Kotlin 全默认值的 data class 会生成无参构造，
 * MyBatis 才能反射创建实例；纯 val 没有 setter，以后 select 回实体会直接失败。
 *
 * 刻意不映射 created_at / updated_at：两列由数据库默认值和 ON UPDATE 维护，应用侧不参与写入。
 */
data class StockCodeNameEntity(
    /** 自增主键，insert 时不写 */
    var id: Long? = null,

    /** TS 代码，唯一键，如 600519.SH */
    var tsCode: String = "",

    /** 股票代码（不带交易所后缀），如 600519 */
    var symbol: String = "",

    /** 股票名称，如 贵州茅台 */
    var name: String = "",

    /** 地域 */
    var area: String? = null,

    /** 所属行业 */
    var industry: String? = null,

    /** 股票全称 */
    var fullname: String? = null,

    /** 英文全称 */
    var enname: String? = null,

    /** 拼音缩写 */
    var cnspell: String? = null,

    /** 市场类型：主板/创业板/科创板/CDR/北交所 */
    var market: String? = null,

    /** 交易所：SSE / SZSE / BSE */
    var exchange: String? = null,

    /** 交易货币，如 CNY */
    var currType: String? = null,

    /** 上市状态：L 上市 / D 退市 / G 过会未交易 / P 暂停上市 / UN 未上市 */
    var listStatus: String? = null,

    /** 上市日期，原始格式 YYYYMMDD */
    var listDate: String? = null,

    /** 退市日期，原始格式 YYYYMMDD */
    var delistDate: String? = null,

    /** 是否沪深港通标的：N 否 / H 沪股通 / S 深股通 */
    var isHs: String? = null,

    /** 实控人名称 */
    var actName: String? = null,

    /** 实控人企业性质 */
    var actEntType: String? = null,

    /**
     * 以下 6 个申万行业字段不属于 stock_code_name_v2 表本身：
     * 仅列表查询 selectPage 通过 LEFT JOIN stock_industry_member_v2 带出（当前最新归属），
     * 其它查询（图表 / 按代码查单只）不查这几列，保持 null。
     */
    /** 申万一级行业指数代码（如 801010.SI） */
    var swL1Code: String? = null,

    /** 申万一级行业名称 */
    var swL1Name: String? = null,

    /** 申万二级行业指数代码（如 801016.SI） */
    var swL2Code: String? = null,

    /** 申万二级行业名称 */
    var swL2Name: String? = null,

    /** 申万三级行业指数代码（如 850111.SI） */
    var swL3Code: String? = null,

    /** 申万三级行业名称 */
    var swL3Name: String? = null
)
