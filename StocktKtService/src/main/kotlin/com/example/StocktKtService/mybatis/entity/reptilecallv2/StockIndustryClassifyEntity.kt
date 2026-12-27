package com.example.StocktKtService.mybatis.entity.reptilecallv2

/**
 * 申万行业分类 v2 实体，对应表 stock_industry_classify_v2。
 *
 * 一行 = 一个申万行业节点（L1 一级 / L2 二级 / L3 三级），字段与
 * `GET /api/v2/stocks/get-industry-classify`（tushare index_classify）返回的 6 个字段一一对应，不做转换。
 *
 * 字段用 var + 全默认值：Kotlin 全默认值的 data class 会生成无参构造，
 * MyBatis 才能反射创建实例；纯 val 没有 setter，以后 select 回实体会直接失败。
 *
 * 刻意不映射 created_at / updated_at：两列由数据库默认值和 ON UPDATE 维护，应用侧不参与写入。
 */
data class StockIndustryClassifyEntity(
    /** 自增主键，insert 时不写 */
    var id: Long? = null,

    /** 指数代码，行业唯一标识，如 801010.SI */
    var indexCode: String = "",

    /** 行业代码，如 110000 */
    var industryCode: String? = null,

    /** 行业名称，如 农林牧渔 */
    var industryName: String = "",

    /** 行业分级：L1 一级 / L2 二级 / L3 三级 */
    var level: String = "",

    /** 父级行业代码（上级行业的 index_code；一级行业为空） */
    var parentCode: String? = null,

    /** 是否发布：Y 是 / N 否 */
    var isPub: String? = null
)
