package com.example.StocktKtService.controller.reptilecallv2.task

import com.example.StocktKtService.common.model.PageResult
import com.example.StocktKtService.model.reptilecallv2.task.SyncCheckpointSnapshot
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskFailedDetailPage
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskSnapshot
import com.example.StocktKtService.service.reptilecallv2.task.SyncTaskService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 全量同步任务 v2 接口：创建 / 开始 / 暂停 / 状态 / 失败明细 / 重跑 / 列表。
 *
 * 与 ReptileCallController（单次同步接口）分开一个 controller：
 * 单次接口是「调一次上游并同步返回 SyncResult」，这里是「长任务编排」，
 * 出参、生命周期、报错语义都不同，混在一个类里只会让两边越来越难读。
 *
 * 参数用 query/form 参数（@RequestParam），与项目其它接口一致（不是 JSON body）。
 * bean 名显式写成 syncTaskControllerV2：与 v1 同名类靠包区分，避免 Spring 默认短名冲突。
 */
@Tag(name = "全量同步任务-v2", description = "全量同步任务：创建任务→开始/暂停→查状态/失败明细→原任务就地重跑失败明细")
@RestController("syncTaskControllerV2")
@RequestMapping("/api/v2/reptile/sync-task")
class SyncTaskController(
    private val syncTaskService: SyncTaskService
) {

    @Operation(
        summary = "创建全量同步任务（v2）",
        operationId = "createSyncTaskV2",
        description = "创建任务并一次性展开全部明细（任务落 PENDING，调用 /start 才开始执行）。" +
            "taskType 可选：STOCK_BASIC（股票基础信息，1 条明细）、PRICE_DAILY（每日指标，按工作日逐日展开）、" +
            "FINANCIAL_INDICATOR（关键指标，按季度末报告期逐期展开）、" +
            "SHAREHOLDER_TOTAL（历史股东户数，按股票逐只展开）、SHARE_OUT_BONUS（分红送股，按股票逐只展开）。" +
            "startDate/endDate 仅 PRICE_DAILY 与 FINANCIAL_INDICATOR 接收：格式 YYYYMMDD，" +
            "startDate 不传默认 20150101，endDate 不传默认今天（晚于今天按今天截断）。" +
            "其余三类任务不接受时间参数，传了返回 400"
    )
    @PostMapping("/create")
    fun create(
        @Parameter(description = "任务名称（必填，最长 128 字符）", example = "每日指标全量初始化")
        @RequestParam("taskName", required = false) taskName: String?,

        @Parameter(
            description = "任务类型：STOCK_BASIC / PRICE_DAILY / FINANCIAL_INDICATOR / SHAREHOLDER_TOTAL / SHARE_OUT_BONUS",
            example = "PRICE_DAILY"
        )
        @RequestParam("taskType", required = false) taskType: String?,

        @Parameter(description = "开始日期 YYYYMMDD；仅 PRICE_DAILY / FINANCIAL_INDICATOR 支持，默认 20150101", example = "20150101")
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(description = "结束日期 YYYYMMDD；仅 PRICE_DAILY / FINANCIAL_INDICATOR 支持，默认今天", example = "20261224")
        @RequestParam("endDate", required = false) endDate: String?
    ): SyncTaskSnapshot = syncTaskService.createTask(taskName, taskType, startDate, endDate)

    @Operation(
        summary = "查询同步水位（v2）",
        operationId = "getSyncCheckpointV2",
        description = "按任务类型查询 sync_checkpoint_v2 里最近一次成功同步留下的水位（data_type=taskType、scope_key=ALL）。" +
            "前端切换任务类型时调用：把 cursorDate（yyyy-MM-dd，水位当天，重叠一天防漏）回填到开始日期，结束日期保持今天，" +
            "再走 /create 创建任务。仅 PRICE_DAILY / FINANCIAL_INDICATOR 支持按水位增量更新（supportsIncremental=true）；" +
            "无水位记录时 cursorDate 等字段为 null，前端按全量默认窗口处理"
    )
    @GetMapping("/checkpoint")
    fun checkpoint(
        @Parameter(
            description = "任务类型：STOCK_BASIC / PRICE_DAILY / FINANCIAL_INDICATOR / SHAREHOLDER_TOTAL / SHARE_OUT_BONUS",
            example = "PRICE_DAILY"
        )
        @RequestParam("taskType", required = false) taskType: String?
    ): SyncCheckpointSnapshot = syncTaskService.checkpoint(taskType)

    @Operation(
        summary = "开始 / 续跑同步任务（v2）",
        operationId = "startSyncTaskV2",
        description = "把 PENDING / PAUSED（或上次进程遗留的 RUNNING）任务提交后台执行，立即返回 RUNNING 快照。" +
            "同一时刻全局只允许一个任务执行，已有任务在跑（或存在别的遗留 RUNNING 任务）返回 409。" +
            "已结束（SUCCESS / PARTIAL_SUCCESS / FAILED）的任务不能直接 start，" +
            "有失败明细请先调 /retry 就地重置失败明细（任务回到 PENDING）再 start"
    )
    @PostMapping("/start")
    fun start(
        @Parameter(description = "任务号", example = "PRC20261224190000-7F3A")
        @RequestParam("taskNo", required = false) taskNo: String?
    ): SyncTaskSnapshot = syncTaskService.start(taskNo)

    @Operation(
        summary = "暂停同步任务（v2）",
        operationId = "pauseSyncTaskV2",
        description = "执行中调用：只置暂停标志并立即返回（pausePending=true），当前这条明细跑完后停止，" +
            "任务置 PAUSED、未执行明细保留 PENDING，可再次调用 /start 原任务续跑。" +
            "对 PENDING 或上次进程遗留的 RUNNING 任务直接置 PAUSED；对已 PAUSED / 终态任务幂等返回当前快照"
    )
    @PostMapping("/pause")
    fun pause(
        @Parameter(description = "任务号", example = "PRC20261224190000-7F3A")
        @RequestParam("taskNo", required = false) taskNo: String?
    ): SyncTaskSnapshot = syncTaskService.pause(taskNo)

    @Operation(
        summary = "查询同步任务状态（v2）",
        operationId = "getSyncTaskStatusV2",
        description = "返回任务快照：状态、各类明细计数、行数汇总、时间与错误信息。执行中也实时更新进度计数"
    )
    @GetMapping("/status")
    fun status(
        @Parameter(description = "任务号", example = "PRC20261224190000-7F3A")
        @RequestParam("taskNo", required = false) taskNo: String?
    ): SyncTaskSnapshot = syncTaskService.snapshot(taskNo)

    @Operation(
        summary = "查询失败明细（v2）",
        operationId = "getSyncTaskFailedDetailsV2",
        description = "按明细 id 升序分页返回该任务 status=FAILED 的明细（股票/报告期/交易日等业务键与失败原因），" +
            "用于排查「哪些失败了」；响应含 total（失败总数）、page、size、pages（总页数）、items。" +
            "page 从 1 开始默认 1，size 默认 20、范围 1~200；重跑用 /retry 就地重置这些失败明细"
    )
    @GetMapping("/failed-details")
    fun failedDetails(
        @Parameter(description = "任务号", example = "HLD20261224190000-7F3A")
        @RequestParam("taskNo", required = false) taskNo: String?,

        @Parameter(description = "页码，从 1 开始，默认 1", example = "1")
        @RequestParam("page", required = false) page: Int?,

        @Parameter(description = "每页条数，默认 20，范围 1~200", example = "20")
        @RequestParam("size", required = false) size: Int?
    ): SyncTaskFailedDetailPage = syncTaskService.failedDetails(taskNo, page, size)

    @Operation(
        summary = "重跑失败明细（v2，原任务就地重置）",
        operationId = "retrySyncTaskV2",
        description = "仅对已结束（PARTIAL_SUCCESS / FAILED）且存在 FAILED 明细的任务可用：" +
            "在原任务上把 FAILED 明细重置为 PENDING、任务状态打回 PENDING，已 SUCCESS / EMPTY 的明细不动；" +
            "不新建任务，返回同一 taskNo 的 PENDING 快照（需再调用 /start 继续执行）。" +
            "重跑成功后同一任务直接变 SUCCESS、failed_count 归 0"
    )
    @PostMapping("/retry")
    fun retry(
        @Parameter(description = "任务号", example = "HLD20261224190000-7F3A")
        @RequestParam("taskNo", required = false) taskNo: String?
    ): SyncTaskSnapshot = syncTaskService.retry(taskNo)

    @Operation(
        summary = "查询同步任务列表（v2）",
        operationId = "listSyncTasksV2",
        description = "分页返回任务列表（按任务 id 倒序），可按 status / taskType / 创建时间段过滤。" +
            "响应含 total（总数）、page、size、pages（总页数）、items（当前页）；page 从 1 开始，size 默认 20、范围 1~100。" +
            "startTime / endTime 按任务创建时间（created_at）过滤，闭区间；支持 yyyy-MM-dd、yyyy-MM-dd HH:mm:ss、yyyyMMdd，" +
            "只传日期时 endTime 覆盖当天全天"
    )
    @GetMapping("/list")
    fun list(
        @Parameter(description = "状态过滤：PENDING / RUNNING / PAUSED / SUCCESS / PARTIAL_SUCCESS / FAILED / CANCELED")
        @RequestParam("status", required = false) status: String?,

        @Parameter(description = "任务类型过滤：STOCK_BASIC / PRICE_DAILY / FINANCIAL_INDICATOR / SHAREHOLDER_TOTAL / SHARE_OUT_BONUS")
        @RequestParam("taskType", required = false) taskType: String?,

        @Parameter(description = "创建时间起（含），支持 yyyy-MM-dd / yyyy-MM-dd HH:mm:ss / yyyyMMdd", example = "2026-12-01")
        @RequestParam("startTime", required = false) startTime: String?,

        @Parameter(description = "创建时间止（含），支持 yyyy-MM-dd / yyyy-MM-dd HH:mm:ss / yyyyMMdd；只传日期表示到当天 23:59:59", example = "2026-12-25")
        @RequestParam("endTime", required = false) endTime: String?,

        @Parameter(description = "页码，从 1 开始，默认 1", example = "1")
        @RequestParam("page", required = false) page: Int?,

        @Parameter(description = "每页条数，默认 20，范围 1~100", example = "20")
        @RequestParam("size", required = false) size: Int?
    ): PageResult<SyncTaskSnapshot> = syncTaskService.list(status, taskType, startTime, endTime, page, size)
}
