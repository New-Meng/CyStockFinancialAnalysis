package com.example.StocktKtService.model.reptilecall

import io.swagger.v3.oas.annotations.media.Schema
import javax.validation.constraints.NotBlank

/**
 * 爬虫接口的 mock 数据源（与 controller/reptilecall 目录镜像）。
 *
 * 当前 /single-stock 仍是 mock 阶段，出参只是一个布尔占位值，没有 DTO 可写，
 * 所以把 mock 值集中放在这里，Service 只依赖这一处，改数据不用翻业务代码。
 *
 * 接通真实服务后的替换步骤：
 * 1. 在本包新建 ReptileSingleStockResult（data class，字段对齐 akshare 的返回）；
 * 2. 把 ReptileCallService 的返回类型从 Boolean 换成该 DTO；
 * 3. 删除本 object。
 * Controller 的签名与包装逻辑都不用动：业务对象仍由 GlobalResponseAdvice 统一包成 ApiResult。
 */
object ReptileCallMockData {

    /** 单个股票主营信息查询的 mock 结果：固定 true */
    const val SINGLE_STOCK_SUCCESS: Boolean = true
}

/** 股票代码名称映射项，同时用于落库前的整形和接口出参 */
@Schema(description = "股票列表项")
data class StockCodeMapNameResult(
    @get:Schema(description = "股票代码", example = "600519") val code: String,
    @get:Schema(description = "股票名称", example = "贵州茅台") val name: String,
    @get:Schema(description = "证券类型 A/B", example = "A") val type: String,
    @get:Schema(description = "交易所代码 sh/sz/bj", example = "sh") val bourse: String,
    @get:Schema(description = "交易所名称", example = "上海证券交易所") val bourseName: String,
)

/**
 * 同步任务结果，五个同步接口共用一套统计口径。
 *
 * 刻意不返回 upsert 的 affected 行数：MySQL 对 ON DUPLICATE KEY UPDATE 的计数规则是
 * 新增算 1、更新算 2、值未变算 0，这个数字无法反推出「新增多少、更新多少」，
 * 直接暴露给调用方只会被误读。需要精确统计时要额外查一次已有键集合。
 *
 * total = saved + skipped 恒成立，调用方据此就能看出有没有丢数据。
 */
@Schema(description = "同步结果")
data class SyncResult(
    @get:Schema(description = "上游返回的原始条数", example = "5658")
    val total: Int,

    @get:Schema(description = "过滤去重后实际写入的条数", example = "5654")
    val saved: Int,

    @get:Schema(description = "因缺主键被跳过的条数（缺日期/缺指标名等）", example = "4")
    val skipped: Int,

    @get:Schema(description = "分批写入的批次数", example = "12")
    val batches: Int,

    @get:Schema(description = "耗时（毫秒）", example = "1832")
    val costMs: Long
)

// 单个股票查询入参
@Schema(description = "股票列表查询入参")
data class StockQueryParams(
    @field:NotBlank(message = "关键词不能为空")
    @get:Schema(description = "股票代码或名称", required = true, example = "600519")
    val symbol: String? = null,
)

// 单个股票主要信息查询 返回参数（字段待接入真实接口后补全）
@Schema(description = "单个股票主要信息")
data class StockMainInfoResult(
    @get:Schema(description = "主营收入", example = "10001.00") val aaa: String
)
