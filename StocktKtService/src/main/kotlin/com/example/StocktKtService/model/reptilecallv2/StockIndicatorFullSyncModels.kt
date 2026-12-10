package com.example.StocktKtService.model.reptilecallv2

import io.swagger.v3.oas.annotations.media.Schema

/**
 * 关键指标(v2)全量同步中「某一期失败」的明细。
 *
 * 单独列出来而不是只给一个 failedPeriods 计数：47 期里失败 3 期，
 * 调用方要知道是哪 3 期、为什么失败，才能用单期接口逐期补数。
 *
 * 空数据（上游返回 0 行）**不算失败**，不进这个列表 —— 见 [IndicatorFullSyncSnapshot.emptyPeriods]。
 */
@Schema(description = "关键指标(v2)全量同步的单期失败明细")
data class IndicatorPeriodFailure(
    @get:Schema(description = "失败的报告期，格式 YYYYMMDD", example = "20200930")
    val period: String,

    @get:Schema(
        description = "失败原因。上游异常翻译后的对外文案，最多 200 字符",
        example = "关键指标(v2)服务返回错误"
    )
    val errorMsg: String
)

/**
 * 关键指标(v2)表里「某一期已入库多少行」。
 *
 * 增量窗口算法用它识别**空壳期**：账本说这一期成功过、但库里只有几十行甚至 0 行
 * （典型成因：当时上游截断、或落库中途被打断），这种期不能算「已覆盖」，
 * 否则缺口会被永久固化 —— 账本上有记录、库里却没数据，是最难发现的一种残缺。
 *
 * 刻意**不用 data class + 构造器映射**：Kotlin 的 `Long` 在字节码里是原始类型 `J`，
 * 而 MyBatis 反射找的是 `<init>(LocalDate, Long)`（装箱），必然 NoSuchMethodException。
 * 用可变属性 + 无参构造，让 MyBatis 走 setter，绕开签名不匹配。
 */
data class IndicatorPeriodStat(
    @get:Schema(description = "报告期", example = "2026-09-30")
    var endDate: java.time.LocalDate? = null,

    @get:Schema(description = "该期已入库行数（约等于当期股票数）", example = "5600")
    var rowCount: Long = 0
)

/**
 * 关键指标(v2)全量同步的实时快照（full / stop / status 三个接口的统一响应体）。
 *
 * 三条路径都返回同一个结构，调用方只需要一套解析逻辑 —— 与 v1 的 StockBatchRunSnapshot 同构。
 *
 * **结束后不清零**：跑完（或停掉）时 done/failed/saved 这些计数保持最后一刻的值，
 * `state=IDLE` + `donePeriods=47` 就表示「上一轮跑完了 47 期」。
 * 只有下一次 start 才会重置。这样调用方不必额外调一次「拿结果」的接口。
 */
@Schema(description = "关键指标(v2)全量同步状态快照")
data class IndicatorFullSyncSnapshot(
    @get:Schema(description = "当前状态：IDLE=空闲 / RUNNING=执行中 / STOPPING=已受理停止，等当前期跑完", example = "RUNNING")
    val state: String,

    @get:Schema(
        description = "本轮批次 id，如 INDICATOR-20261209-171230-A3F9。" +
            "用它查账本 GET /sync-ledger?batchId=xxx 就能拿到每期的成功/失败与行数；" +
            "进程重启后内存快照会丢，但库里的账本不会",
        example = "INDICATOR-20261209-171230-A3F9"
    )
    val batchId: String? = null,

    @get:Schema(
        description = "本次实际生效的起始日期（yyyyMMdd）。不传时默认 20150101；空闲时为上一次的区间",
        example = "20150101"
    )
    val startDate: String? = null,

    @get:Schema(
        description = "本次实际生效的结束日期（yyyyMMdd）。不传时取今天；" +
            "传了未来日期会被收敛到今天，避免生成还没到的报告期",
        example = "20261209"
    )
    val endDate: String? = null,

    @get:Schema(description = "本期区间内的报告期总数（季度末 03-31/06-30/09-30/12-31）", example = "47")
    val totalPeriods: Int = 0,

    @get:Schema(
        description = "本轮窗口是怎么定出来的：FULL=日期区间（全量接口）/ PERIOD=手工指定单期 / AUTO=账本水位自动推算",
        example = "AUTO"
    )
    val mode: String? = null,

    @get:Schema(
        description = "本轮里「无条件重刷」的期数。最新几期在披露期内行数仍在增长，会计入这里",
        example = "2"
    )
    val basePeriods: Int = 0,

    @get:Schema(
        description = "本轮里「因为库里有缺口而往前补跑」的期数；= totalPeriods - basePeriods（不小于 0）",
        example = "4"
    )
    val gapPeriods: Int = 0,

    @get:Schema(
        description = "水位：库内已确认覆盖到的最新一期（本轮从它的下一期开始跑）。null 表示还没有任何已覆盖的期",
        example = "20260630"
    )
    val watermarkPeriod: String? = null,

    @get:Schema(description = "已处理期数（含成功、空数据、失败）", example = "12")
    val donePeriods: Int = 0,

    @get:Schema(description = "抛异常的期数；哪几期见 failedList", example = "2")
    val failedPeriods: Int = 0,

    @get:Schema(
        description = "上游返回 0 行的期数。多为「该期尚未披露」，属于正常情况，不计入失败",
        example = "1"
    )
    val emptyPeriods: Int = 0,

    @get:Schema(description = "正在处理的报告期；空闲时为 null", example = "20180930")
    val currentPeriod: String? = null,

    @get:Schema(description = "累计落库行数（各期 saved 之和）", example = "252000")
    val savedRows: Long = 0,

    @get:Schema(description = "累计跳过行数（各期脏记录/重复记录之和）", example = "96")
    val skippedRows: Long = 0,

    @get:Schema(description = "最近一期的耗时（毫秒），用来估算剩余时间", example = "8200")
    val lastPeriodCostMs: Long = 0,

    @get:Schema(
        description = "执行中=已耗时；空闲=上一轮的总耗时（毫秒）",
        example = "96000"
    )
    val elapsedMs: Long = 0,

    @get:Schema(description = "本次启动时间；从未启动过为 null", example = "2026-12-09 15:20:00")
    val startedAt: String? = null,

    @get:Schema(description = "上一轮的结束时间；还在跑或从未跑过为 null", example = "2026-12-09 15:22:40")
    val finishedAt: String? = null,

    @get:Schema(description = "是否已受理停止请求但尚未真正停下（当前这一期还没跑完）")
    val stopPending: Boolean = false,

    @get:Schema(description = "失败的期数明细，按发生顺序；无失败为空数组")
    val failedList: List<IndicatorPeriodFailure> = emptyList()
)
