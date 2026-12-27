package com.example.StocktKtService.mybatis.entity.reptilecallv2

/**
 * 申万行业成分股 v2 实体，对应表 stock_industry_member_v2。
 *
 * 一行 = 一只股票当前的申万行业归属（含一/二/三级行业代码与名称），字段与
 * `GET /api/v2/stocks/get-industry-member`（tushare index_member_all，固定 is_new=Y）返回的字段一一对应。
 *
 * 字段用 var + 全默认值，理由同其它 v2 实体（MyBatis 需要无参构造与 setter）。
 * 不映射 created_at / updated_at（数据库维护）。
 */
data class StockIndustryMemberEntity(
    /** 自增主键，insert 时不写 */
    var id: Long? = null,

    /** 股票代码，如 600519.SH */
    var tsCode: String = "",

    /** 股票名称 */
    var name: String? = null,

    /** 申万一级行业代码，如 801010.SI */
    var l1Code: String? = null,

    /** 申万一级行业名称 */
    var l1Name: String? = null,

    /** 申万二级行业代码 */
    var l2Code: String? = null,

    /** 申万二级行业名称 */
    var l2Name: String? = null,

    /** 申万三级行业代码 */
    var l3Code: String? = null,

    /** 申万三级行业名称 */
    var l3Name: String? = null,

    /** 纳入日期，原始格式 YYYYMMDD */
    var inDate: String? = null,

    /** 剔除日期，原始格式 YYYYMMDD（当前成分为空） */
    var outDate: String? = null,

    /** 是否最新：Y 是 / N 否（本表只同步 is_new=Y） */
    var isNew: String? = null
)
