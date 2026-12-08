package com.example.StocktKtService.model.reptilecall

import io.swagger.v3.oas.annotations.media.Schema

/**
 * 全量同步的任务类型。
 *
 * 成员名就是落库的 task_type 值，也是账本的幂等键之一，**不要改已有成员名**：
 * 改名等于把已有账本行变成孤儿，`selectByCode` 会同时看到新旧两套记录。
 * label 只用于返回给调用方展示，随便调整。
 */
@Schema(description = "全量同步任务类型")
enum class StockSyncTaskType(val label: String) {

    @Schema(description = "股东户数")
    SHAREHOLDER_TOTAL("股东户数"),

    @Schema(description = "历史分红")
    SHARE_OUT_BONUS("历史分红"),

    @Schema(description = "关键指标")
    FINANCIAL_INDICATOR("关键指标"),

    /**
     * 日线行情（stock_price_daily）。
     *
     * 排最后是因为它最贵：首轮要补 2015 年至今约 2800 行（分 7 批 upsert），
     * 之后靠「库里已覆盖到 endDate 就跳过上游」几乎零成本，只多一条 MAX(trade_date) 查询。
     * 口径固定为不复权（adjust=''）：前/后复权是算收益率的衍生视图，需要时单独调接口补。
     */
    @Schema(description = "日线行情")
    PRICE_DAILY("日线行情")
}

/**
 * 单只股票全量同步结果（POST /api/v1/reptile/sync-stock-full 的响应体）。
 *
 * 刻意做成「聚合 + 明细」而不是直接抛异常：
 * 各块任务写互不相关的表，一块失败不影响其他块的成果。
 * 如果整只股票因为一块失败就返回 500，调用方会以为「什么都没做」，
 * 实际上是「几块已更新、一块待补」，这属于信息误导。
 *
 * success 只在全部块都成功时为 true；失败的那块通过 items 里的 errorMsg 定位，
 * 之后调对应的单接口（/sync-shareholder-total、/sync-share-out-bonus、
 * /sync-stock-indicator、/stock-price-history）补数即可，不需要再跑一次全量。
 */
@Schema(description = "单只股票全量同步结果")
data class AsyncSigleStockFullDataResult(
    @get:Schema(description = "归一化后的 6 位股票代码", example = "600519")
    val code: String,

    @get:Schema(description = "全部任务是否都成功；部分失败为 false")
    val success: Boolean,

    @get:Schema(description = "任务总数", example = "3")
    val totalTasks: Int,

    @get:Schema(description = "成功任务数", example = "2")
    val successTasks: Int,

    @get:Schema(description = "失败任务数", example = "1")
    val failedTasks: Int,

    @get:Schema(description = "总耗时（毫秒）", example = "8421")
    val costMs: Long,

    @get:Schema(description = "各块任务的执行明细，顺序固定，与任务清单一致")
    val items: List<AsyncSigleStockFullDataSubResult>
)

/**
 * 单块任务的执行结果。
 *
 * ok=true 时 result 有值、errorMsg 为 null；ok=false 时相反。
 * 失败原因只放「给用户看的文案」，上游原始报文/堆栈在日志里，这里不拼进来。
 */
@Schema(description = "单块任务执行结果")
data class AsyncSigleStockFullDataSubResult(
    @get:Schema(description = "任务类型，如 SHAREHOLDER_TOTAL", example = "SHAREHOLDER_TOTAL")
    val taskType: String,

    @get:Schema(description = "任务中文名", example = "股东户数")
    val taskLabel: String,

    @get:Schema(description = "本块是否成功")
    val ok: Boolean,

    @get:Schema(description = "成功时的落库统计；失败时为 null")
    val result: SyncResult? = null,

    @get:Schema(description = "失败原因；成功时为 null", example = "调用股东户数接口超时")
    val errorMsg: String? = null,

    @get:Schema(description = "本块耗时（毫秒）", example = "2103")
    val costMs: Long = 0
)

/**
 * 同步账本的一行状态（GET /api/v1/reptile/sync-task-status 的响应元素）。
 *
 * 用途是「手动重试前的定损」：看这只股票哪块停在 FAILED、哪块停在 RUNNING，
 * 然后只去调对应单接口补数，而不是整只股票重跑一遍。
 *
 * 时间字段刻意用 String 而不是 LocalDateTime：项目没配 Jackson 的日期序列化，
 * 直接吐 LocalDateTime 会变成 [2026,12,7,10,30,0] 这种数组，前端解析成本更高。
 */
@Schema(description = "同步账本状态")
data class StockSyncTaskStatusResult(
    @get:Schema(description = "股票代码", example = "600519")
    val code: String,

    @get:Schema(description = "任务类型", example = "SHAREHOLDER_TOTAL")
    val taskType: String,

    @get:Schema(description = "任务中文名；枚举中已不存在该类型时原样返回 taskType", example = "股东户数")
    val taskLabel: String,

    @get:Schema(
        description = "执行状态：RUNNING（执行中或被中断，结果不可信）/ SUCCESS / FAILED",
        example = "SUCCESS"
    )
    val status: String,

    @get:Schema(description = "最近一次写入条数", example = "68")
    val saved: Int,

    @get:Schema(description = "最近一次被跳过的脏行数", example = "0")
    val skipped: Int,

    @get:Schema(description = "最近一次分批写入批次数", example = "1")
    val batches: Int,

    @get:Schema(description = "最近一次耗时（毫秒）", example = "1832")
    val costMs: Long,

    @get:Schema(description = "失败原因；成功时为 null")
    val errorMsg: String? = null,

    @get:Schema(description = "累计执行次数（含手动重试）", example = "3")
    val attemptCount: Int = 1,

    @get:Schema(description = "最近一次开始时间", example = "2026-12-07 10:30:00")
    val startedAt: String? = null,

    @get:Schema(description = "最近一次结束时间；RUNNING 时为空", example = "2026-12-07 10:30:12")
    val finishedAt: String? = null,

    @get:Schema(
        description = "最近一次全部块都成功的时间；从没成功过为 null。这是「数据新鲜度」，" +
            "轮转调度按它排队，不要和 finishedAt（最近一次尝试）混用",
        example = "2026-12-07 10:30:12"
    )
    val lastSuccessAt: String? = null
)
