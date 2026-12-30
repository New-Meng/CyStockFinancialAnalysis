package com.example.StocktKtService.model.reptilecallv2.task

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.model.PageResult
import com.fasterxml.jackson.annotation.JsonUnwrapped
import io.swagger.v3.oas.annotations.media.Schema

/**
 * 全量同步任务 v2 的模型（对应三张任务表：sync_task_v2 / sync_task_detail_v2 / sync_checkpoint_v2）。
 *
 * 枚举成员名就是落库值（task_type / status），与建表注释、SQL 里写死的字符串必须一致：
 * 改成员名等于让历史任务行变成「不认识的类型」，查询/重跑分支都会退化，所以只增不改。
 */

/**
 * 任务类型（数据域）。
 *
 * @property label 中文名，只用于展示
 * @property needsDateRange 是否接收 startDate / endDate（默认 20150101~今天，晚于今天截断）：
 *   - 每日指标 / 关键指标按时间窗口展开明细，必须接收；
 *   - 利润表 / 资产负债表 / 现金流量表按股票逐只展开，但每只都带同一份时间窗口
 *     （利润表窗口是报告期区间，资产负债表 / 现金流量表是公告日区间），成功收尾后水位记录窗口止日；
 *   - 历史股东户数 / 分红送股是「可选时间窗口」：不传日期 = 按股票逐只拉全历史（全量，syncMode=FULL）；
 *     传了 startDate/endDate = 按公告日（ann_date）逐日展开、每日拉全市场（区间更新，syncMode=RANGE），
 *     两种模式成功后都把水位推进到 data_end_date（全量=创建当天，区间=窗口止日）；
 *   - 股票基础信息 / 申万行业是一次全市场快照（1 条明细 ALL），不接收时间参数；
 *     申万行业一条明细内部依次同步行业分类树与当前成分股。
 *   - 衍生指标是纯本地重算：按报告期（季度末）展开明细，读本地分红/利润表/每日指标写回
 *     stock_financial_indicator_v2 的分红字段；接收时间窗口但不推进水位（advancesCheckpoint=false）。
 *
 * @property needsDateRange 是否接收 startDate / endDate
 * @property advancesCheckpoint 任务成功后是否推进 sync_checkpoint_v2 水位；衍生指标可随时全量重算，不推进
 */
@Schema(description = "全量同步任务类型")
enum class SyncTaskType(
    val label: String,
    val needsDateRange: Boolean = false,
    val advancesCheckpoint: Boolean = true
) {

    @Schema(description = "股票基础信息（全市场快照，一次调用）")
    STOCK_BASIC("股票基础信息"),

    @Schema(description = "每日指标（daily_basic，按交易日逐日拉全市场）")
    PRICE_DAILY("每日指标", true),

    @Schema(description = "关键指标（fina_indicator_vip，按报告期逐期拉全市场）")
    FINANCIAL_INDICATOR("关键指标", true),

    @Schema(description = "历史股东户数（不传日期按股票逐只拉全历史；传 startDate/endDate 按公告日逐日展开增量）")
    SHAREHOLDER_TOTAL("历史股东户数", true),

    @Schema(description = "分红送股（不传日期按股票逐只拉全历史；传 startDate/endDate 按公告日逐日展开增量，ann_date + imp_ann_date 双通道）")
    SHARE_OUT_BONUS("分红送股", true),

    @Schema(description = "利润表（income_vip，按股票逐只同步；窗口为报告期区间，默认 20150101~今天；合并报表 report_type=1 与单季合并 report_type=2 一起落库）")
    INCOME_STATEMENT("利润表", true),

    @Schema(description = "资产负债表（balancesheet_vip，按股票逐只同步；窗口为公告日区间，默认 20150101~今天；合并报表 report_type=1 与单季合并 report_type=2 一起落库）")
    BALANCE_SHEET("资产负债表", true),

    @Schema(description = "现金流量表（cashflow_vip，按股票逐只同步；窗口为公告日区间，默认 20150101~今天；合并报表 report_type=1 与单季合并 report_type=2 一起落库）")
    CASHFLOW_STATEMENT("现金流量表", true),

    @Schema(description = "申万行业（index_classify + index_member_all 固定 is_new=Y，一次全市场快照，1 条明细；分类表与成分表各自整表替换，不推进水位）")
    INDUSTRY("申万行业"),

    @Schema(description = "衍生指标（纯本地重算：按报告期从分红送股、利润表、每日指标计算 fenhongtotal 分红总额（元，税前）与 fenhonglv 分红率（%）并写回 stock_financial_indicator_v2；不调上游，不推进水位）")
    DERIVED_METRIC("衍生指标", needsDateRange = true, advancesCheckpoint = false);

    companion object {
        /** 入参解析：空 / 不认识的值一律 400，并把可选值列出来，避免调用方靠猜 */
        fun parse(raw: String?): SyncTaskType {
            val text = raw?.trim()?.uppercase().orEmpty()
            if (text.isEmpty()) {
                throw BizException.badRequest(
                    "任务类型 taskType 不能为空，可选值：" + values().joinToString(" / ") { it.name }
                )
            }
            return values().firstOrNull { it.name == text }
                ?: throw BizException.badRequest(
                    "不支持的任务类型：$raw，可选值：" +
                        values().joinToString(" / ") { "${it.name}（${it.label}）" }
                )
        }
    }
}

/** 任务主状态（sync_task_v2.status） */
@Schema(description = "同步任务状态")
enum class SyncTaskStatus {
    PENDING,          // 已创建、明细已展开，等待开始
    RUNNING,          // 执行中（也是进程被杀后「结果不可信、可续跑」的信号）
    PAUSED,           // 已暂停：保留未执行明细，可再次 start 原任务续跑
    SUCCESS,          // 全部明细成功（含 EMPTY 空结果）
    PARTIAL_SUCCESS,  // 有成功/空结果，也有失败明细（可 retry 就地重置失败明细后重新开始）
    FAILED,           // 全部明细失败，或任务级异常
    CANCELED          // 人工取消（预留）
}

/** 明细状态（sync_task_detail_v2.status） */
@Schema(description = "同步任务明细状态")
enum class SyncTaskDetailStatus {
    PENDING,   // 待执行
    RUNNING,   // 执行中（进程中断会停在这里，下次 start 重置为 PENDING）
    SUCCESS,   // 上游有数据且已落库
    EMPTY,     // 上游正常返回 0 行（非交易日/无公告等），不算失败、不参与重跑
    FAILED     // 失败（可重跑）
}

/**
 * 任务状态快照（create / start / pause / status / retry / list 的统一出参）。
 *
 * 时间一律返回 String（yyyy-MM-dd HH:mm:ss）：项目没配 Jackson 的 LocalDateTime 序列化，
 * 直接吐 LocalDateTime 会变成数组，前端还得再拼。
 */
@Schema(description = "同步任务状态快照")
data class SyncTaskSnapshot(
    @get:Schema(description = "任务主键 id", example = "1")
    val id: Long,

    @get:Schema(description = "业务任务号；重跑/查状态/查失败明细都用它", example = "STK20261224190000-7F3A")
    val taskNo: String,

    @get:Schema(description = "任务名称", example = "每日指标全量初始化")
    val taskName: String,

    @get:Schema(description = "任务类型：STOCK_BASIC / PRICE_DAILY / FINANCIAL_INDICATOR / SHAREHOLDER_TOTAL / SHARE_OUT_BONUS / INCOME_STATEMENT / BALANCE_SHEET / CASHFLOW_STATEMENT / INDUSTRY / DERIVED_METRIC")
    val taskType: String,

    @get:Schema(description = "任务类型中文名", example = "每日指标")
    val taskTypeLabel: String,

    @get:Schema(description = "同步模式：FULL 全量（不传日期/固定窗口类任务）/ RANGE 按公告日区间更新（仅 SHAREHOLDER_TOTAL / SHARE_OUT_BONUS 传了 startDate/endDate 时）")
    val syncMode: String,

    @get:Schema(description = "任务状态：PENDING / RUNNING / PAUSED / SUCCESS / PARTIAL_SUCCESS / FAILED / CANCELED")
    val status: String,

    @get:Schema(description = "业务数据窗口起（每日指标=区间起；关键指标=首个报告期；其余为空）", example = "2015-01-01")
    val dataStartDate: String? = null,

    @get:Schema(description = "业务数据窗口止（每日指标=区间止；关键指标=最后报告期；公告/快照类=覆盖到的日期）", example = "2026-12-24")
    val dataEndDate: String? = null,

    @get:Schema(description = "明细总数", example = "3130")
    val detailCount: Int,

    @get:Schema(description = "成功明细数（有数据且已落库）", example = "3120")
    val successCount: Int,

    @get:Schema(description = "空结果明细数（上游正常返回 0 行：非交易日/无公告等）", example = "8")
    val emptyCount: Int,

    @get:Schema(description = "失败明细数（可调用 retry 就地重置为 PENDING 后重新开始）", example = "2")
    val failedCount: Int,

    @get:Schema(description = "待执行明细数（含当前正在执行的那一条）", example = "0")
    val pendingCount: Int,

    @get:Schema(description = "上游返回行数合计", example = "17400000")
    val totalRows: Long,

    @get:Schema(description = "可入库行数合计", example = "17390000")
    val savedRows: Long,

    @get:Schema(description = "过滤/去重跳过行数合计", example = "10000")
    val skippedRows: Long,

    @get:Schema(description = "任务被领取执行次数（含暂停后续跑）", example = "2")
    val attemptCount: Int,

    @get:Schema(description = "是否已收到暂停请求但尚未真正停下（仅对正在执行的任务为 true）")
    val pausePending: Boolean = false,

    @get:Schema(description = "历史字段：旧版「新建重跑任务」模式下指向原任务 id；现在 retry 在原任务上就地重置，恒为 null", example = "12")
    val retryOfTaskId: Long? = null,

    @get:Schema(description = "任务级错误/汇总提示；partial/failed 时会提示失败明细数", example = "有 2 条明细失败")
    val errorMsg: String? = null,

    @get:Schema(description = "最近一次开始执行时间", example = "2026-12-24 19:05:00")
    val startedAt: String? = null,

    @get:Schema(description = "最近一次结束时间（PAUSED / 未结束时为 null）", example = "2026-12-24 20:10:00")
    val finishedAt: String? = null,

    @get:Schema(description = "创建时间", example = "2026-12-24 19:00:00")
    val createdAt: String? = null,

    @get:Schema(description = "更新时间", example = "2026-12-24 19:05:00")
    val updatedAt: String? = null
)

/** 失败明细条目：用于「哪些失败了、为什么失败」的排查 */
@Schema(description = "失败明细条目")
data class SyncTaskFailedDetailItem(
    @get:Schema(description = "明细 id", example = "101")
    val id: Long,

    @get:Schema(description = "任务内明细业务键", example = "TS:600519.SH")
    val bizKey: String,

    @get:Schema(description = "股票维度对应的 TS 代码（按日期/期次展开的明细为 null）", example = "600519.SH")
    val tsCode: String? = null,

    @get:Schema(description = "业务日期（交易日/报告期末；按股票全历史为 null）", example = "2026-09-30")
    val bizDate: String? = null,

    @get:Schema(description = "本次上游调用的入参快照（JSON 文本）", example = "{\"tsCode\":\"600519.SH\"}")
    val paramsJson: String? = null,

    @get:Schema(description = "该明细累计执行次数", example = "1")
    val attemptCount: Int,

    @get:Schema(description = "最近一次失败原因", example = "上游服务超时")
    val errorMsg: String? = null,

    @get:Schema(description = "最近一次开始时间", example = "2026-12-24 19:05:00")
    val startedAt: String? = null,

    @get:Schema(description = "最近一次结束时间", example = "2026-12-24 19:05:02")
    val finishedAt: String? = null,

    @get:Schema(description = "最近一次耗时（毫秒）", example = "2031")
    val costMs: Long
)

/**
 * 失败明细分页结果：任务元信息 + 通用分页数据。
 *
 * [page] 用 @JsonUnwrapped 平铺进响应，最终 JSON 仍是
 * { taskNo, taskName, taskStatus, total, page, size, pages, items }，
 * 分页字段本身复用公共的 [PageResult]，不在此重复定义。
 */
@Schema(description = "失败明细分页结果")
data class SyncTaskFailedDetailPage(
    @get:Schema(description = "任务号", example = "HLD20261224190000-7F3A")
    val taskNo: String,

    @get:Schema(description = "任务名称", example = "历史股东户数全量")
    val taskName: String,

    @get:Schema(description = "任务当前状态", example = "PARTIAL_SUCCESS")
    val taskStatus: String,

    @get:JsonUnwrapped
    @get:Schema(hidden = true)
    val page: PageResult<SyncTaskFailedDetailItem>
)

/**
 * 水位（检查点）快照，/checkpoint 出参。
 *
 * 前端按任务类型查询后，把 cursorDate 回填到开始日期（水位当天，重叠一天防漏），结束日期保持今天，
 * 再走 /create 创建任务；无记录（cursorDate=null）表示尚未成功同步过，按全量默认窗口处理。
 */
@Schema(description = "同步水位（检查点）快照")
data class SyncCheckpointSnapshot(
    @get:Schema(description = "任务类型 / 数据域", example = "PRICE_DAILY")
    val taskType: String,

    @get:Schema(description = "任务类型中文名", example = "每日指标")
    val taskTypeLabel: String,

    @get:Schema(description = "该类型是否支持按水位增量更新（STOCK_BASIC / INDUSTRY / DERIVED_METRIC 为 false；股东户数/分红送股默认全量，传日期即按公告日区间增量）", example = "true")
    val supportsIncremental: Boolean,

    @get:Schema(description = "水位线语义：TRADE_DATE 交易日 / END_DATE 报告期末 / SNAPSHOT 快照基准日；无记录为 null", example = "TRADE_DATE")
    val cursorName: String? = null,

    @get:Schema(description = "最近一次成功覆盖到的业务日期（yyyy-MM-dd），前端回填为开始日期；无记录为 null（尚无水位）", example = "2026-12-24")
    val cursorDate: String? = null,

    @get:Schema(description = "最近一次成功同步完成时间（yyyy-MM-dd HH:mm:ss）", example = "2026-12-24 19:00:00")
    val lastSuccessAt: String? = null,

    @get:Schema(description = "把水位推进到当前值的最新任务 id；无记录为 null", example = "12")
    val lastTaskId: Long? = null,

    @get:Schema(description = "水位记录最后更新时间（yyyy-MM-dd HH:mm:ss）", example = "2026-12-24 19:00:00")
    val updatedAt: String? = null
)
