package com.example.StocktKtService.model.reptilecallv2.query

import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockIndustryClassifyEntity
import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockIndustryMemberEntity
import com.fasterxml.jackson.annotation.JsonProperty
import io.swagger.v3.oas.annotations.media.Schema

/**
 * 申万行业 v2 查询出参模型（对应 stock_industry_classify_v2 / stock_industry_member_v2）。
 *
 * 字段保留 tushare 原始英文语义并转 camelCase（与其它 v2 查询接口一致），
 * 日期保持字符串原样（YYYYMMDD）；分页外壳复用公共的 PageResult，不在此重复定义 total/page/size/pages。
 */

/**
 * 申万行业分类条目（一行 = 一个行业节点 L1/L2/L3）。
 */
@Schema(description = "申万行业分类条目（v2）")
data class IndustryClassifyItem(
    @get:Schema(description = "指数代码，行业唯一标识（对应列 index_code）", example = "801010.SI")
    val indexCode: String,

    @get:Schema(description = "行业名称（对应列 industry_name）", example = "农林牧渔")
    val industryName: String,

    @get:Schema(description = "行业分级：L1 一级 / L2 二级 / L3 三级（对应列 level）", example = "L1")
    val level: String,

    @get:Schema(description = "行业代码，如 110000（对应列 industry_code）", example = "110000")
    val industryCode: String? = null,

    @get:Schema(description = "父级行业代码（原样存上游 parent_code，是上级的 industry_code 而不是上级 index_code；一级行业为 0）", example = "110000")
    val parentCode: String? = null,

    // Kotlin 对 is 开头的属性生成 isPub() 而不是 getIsPub()，Jackson 默认不认作 String 属性，必须显式声明
    @get:JsonProperty("isPub")
    @get:Schema(description = "是否发布：Y 是 / N 否（对应列 is_pub）", example = "Y")
    val isPub: String? = null
) {
    companion object {
        /** 实体 → 出参的统一转换 */
        fun from(entity: StockIndustryClassifyEntity): IndustryClassifyItem = IndustryClassifyItem(
            indexCode = entity.indexCode,
            industryName = entity.industryName,
            level = entity.level,
            industryCode = entity.industryCode,
            parentCode = entity.parentCode,
            isPub = entity.isPub
        )
    }
}

/**
 * 申万行业成分股条目（一行 = 一只股票当前的一/二/三级行业归属）。
 */
@Schema(description = "申万行业成分股条目（v2）")
data class IndustryMemberItem(
    @get:Schema(description = "股票代码（对应列 ts_code）", example = "600519.SH")
    val tsCode: String,

    @get:Schema(description = "股票名称（对应列 name）", example = "贵州茅台")
    val name: String? = null,

    @get:Schema(description = "申万一级行业代码（对应列 l1_code）", example = "801120.SI")
    val l1Code: String? = null,

    @get:Schema(description = "申万一级行业名称（对应列 l1_name）", example = "食品饮料")
    val l1Name: String? = null,

    @get:Schema(description = "申万二级行业代码（对应列 l2_code）", example = "801124.SI")
    val l2Code: String? = null,

    @get:Schema(description = "申万二级行业名称（对应列 l2_name）", example = "白酒Ⅱ")
    val l2Name: String? = null,

    @get:Schema(description = "申万三级行业代码（对应列 l3_code）", example = "801125.SI")
    val l3Code: String? = null,

    @get:Schema(description = "申万三级行业名称（对应列 l3_name）", example = "白酒Ⅲ")
    val l3Name: String? = null,

    @get:Schema(description = "纳入日期，YYYYMMDD（对应列 in_date）", example = "20211119")
    val inDate: String? = null,

    @get:Schema(description = "剔除日期，YYYYMMDD（当前成分为空，对应列 out_date）", example = "20211119")
    val outDate: String? = null,

    // 同 isPub：is 开头属性需显式声明 JSON 名
    @get:JsonProperty("isNew")
    @get:Schema(description = "是否最新：Y 是 / N 否（本表只存当前成分，恒为 Y，对应列 is_new）", example = "Y")
    val isNew: String? = null
) {
    companion object {
        /** 实体 → 出参的统一转换 */
        fun from(entity: StockIndustryMemberEntity): IndustryMemberItem = IndustryMemberItem(
            tsCode = entity.tsCode,
            name = entity.name,
            l1Code = entity.l1Code,
            l1Name = entity.l1Name,
            l2Code = entity.l2Code,
            l2Name = entity.l2Name,
            l3Code = entity.l3Code,
            l3Name = entity.l3Name,
            inDate = entity.inDate,
            outDate = entity.outDate,
            isNew = entity.isNew
        )
    }
}
