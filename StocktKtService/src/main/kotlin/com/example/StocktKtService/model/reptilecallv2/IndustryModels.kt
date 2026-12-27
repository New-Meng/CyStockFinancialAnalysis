package com.example.StocktKtService.model.reptilecallv2

import com.example.StocktKtService.model.reptilecall.AkshareResponse
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty

/**
 * 申万行业（行业分类 + 成分股）的 **v2 报文模型**（与 reptilecallv2/AkshareClient 一一对应）。
 *
 * 对应 Python 服务两个接口：
 *  - GET /api/v2/stocks/get-industry-classify （tushare index_classify，一行 = 一个行业节点 L1/L2/L3）
 *  - GET /api/v2/stocks/get-industry-member   （tushare index_member_all，一行 = 一只股票在一个行业中的归属）
 *
 * 与其它 v2 模型同一套约定：
 * 1. 字段全部可空：上游对非必显列返回 null，缺字段不能让整包反序列化失败；
 * 2. 全部保持 String?：行业代码/日期（YYYYMMDD）/level（L1/L2/L3）/is_pub（Y/N）都是文本，原样接收，
 *    整形与过滤交给 SyncService；
 * 3. @JsonIgnoreProperties(ignoreUnknown = true)：Python 侧开了 extra="allow"，
 *    tushare 新增列会原样透传，未知键必须忽略；
 * 4. data 带 total + truncated：truncated=true 表示返回行数触及上游单次上限（分类 6000 / 成分 10000），
 *    数据可能不完整 —— SyncService 会直接报错，绝不会把截断数据当完整快照落库。
 *
 * 内部模型，只用于反序列化，不对外暴露；同步接口出参仍是 SyncResult，查询接口出参见 query 包。
 */

// ============================ 申万行业分类 get-industry-classify（tushare index_classify） ============================

/**
 * 单条申万行业分类（一行 = 一个行业节点）。
 *
 * 字段与 Python 侧 IndustryClassifyItem 完全一致：
 * index_code 指数代码 / industry_name 行业名称 / level 分级 / industry_code 行业代码 /
 * is_pub 是否发布 / parent_code 父级行业代码。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareIndustryClassifyItem(
    /** 指数代码，行业唯一标识，如 801010.SI */
    @JsonProperty("index_code") val indexCode: String? = null,
    /** 行业名称，如 农林牧渔 */
    @JsonProperty("industry_name") val industryName: String? = null,
    /** 行业分级：L1 一级 / L2 二级 / L3 三级 */
    @JsonProperty("level") val level: String? = null,
    /** 行业代码，如 110000 */
    @JsonProperty("industry_code") val industryCode: String? = null,
    /** 是否发布：Y 是 / N 否 */
    @JsonProperty("is_pub") val isPub: String? = null,
    /** 父级行业代码（上级行业的 index_code；一级行业为空） */
    @JsonProperty("parent_code") val parentCode: String? = null
)

/**
 * 行业分类 data 主体。
 *
 * 实测结构：{"code":0,"msg":"获取申万行业分类成功","data":{"items":[...],"total":389,"truncated":false}}
 */
data class AkshareIndustryClassifyData(
    @JsonProperty("items") val items: List<AkshareIndustryClassifyItem>? = null,
    @JsonProperty("total") val total: Int? = null,
    @JsonProperty("truncated") val truncated: Boolean? = null
)

data class AkshareIndustryClassifyResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareIndustryClassifyData? = null
) : AkshareResponse

// ============================ 申万行业成分 get-industry-member（tushare index_member_all） ============================

/**
 * 单条申万行业成分（一行 = 一只股票在一个申万行业中的归属记录，含纳入/剔除日期）。
 *
 * 字段与 Python 侧 IndustryMemberItem 完全一致：
 * l1_code/l1_name、l2_code/l2_name、l3_code/l3_name、ts_code、name、in_date、out_date、is_new。
 * 一行同时带一/二/三级行业代码与名称：一只股票当前（is_new=Y）的正常情况就是一行、一条完整三级归属链。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class AkshareIndustryMemberItem(
    /** 申万一级行业代码，如 801010.SI */
    @JsonProperty("l1_code") val l1Code: String? = null,
    /** 申万一级行业名称 */
    @JsonProperty("l1_name") val l1Name: String? = null,
    /** 申万二级行业代码 */
    @JsonProperty("l2_code") val l2Code: String? = null,
    /** 申万二级行业名称 */
    @JsonProperty("l2_name") val l2Name: String? = null,
    /** 申万三级行业代码 */
    @JsonProperty("l3_code") val l3Code: String? = null,
    /** 申万三级行业名称 */
    @JsonProperty("l3_name") val l3Name: String? = null,
    /** 股票代码，如 600519.SH */
    @JsonProperty("ts_code") val tsCode: String? = null,
    /** 股票名称 */
    @JsonProperty("name") val name: String? = null,
    /** 纳入日期，YYYYMMDD */
    @JsonProperty("in_date") val inDate: String? = null,
    /** 剔除日期，YYYYMMDD（当前成分为空） */
    @JsonProperty("out_date") val outDate: String? = null,
    /** 是否最新：Y 是 / N 否 */
    @JsonProperty("is_new") val isNew: String? = null
)

/**
 * 行业成分 data 主体。
 *
 * truncated=true 表示返回行数触及上游单次上限 10000（不传 is_new 拉全量历史时可能触发），
 * 应缩小行业范围或加 is_new=Y 后再取 —— 同步任务固定传 is_new=Y（当前成分约 5500 行）。
 */
data class AkshareIndustryMemberData(
    @JsonProperty("items") val items: List<AkshareIndustryMemberItem>? = null,
    @JsonProperty("total") val total: Int? = null,
    @JsonProperty("truncated") val truncated: Boolean? = null
)

data class AkshareIndustryMemberResponse(
    @JsonProperty("code") override val code: Int? = null,
    @JsonProperty("msg") override val msg: String? = null,
    @JsonProperty("data") val data: AkshareIndustryMemberData? = null
) : AkshareResponse
