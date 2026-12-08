package com.example.StocktKtService.controller.reptilecall

import com.example.StocktKtService.model.reptilecall.AsyncSigleStockFullDataResult
import com.example.StocktKtService.model.reptilecall.StockBatchRunSnapshot
import com.example.StocktKtService.model.reptilecall.StockSyncTaskStatusResult
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.service.reptilecall.ReptileCallService
import com.example.StocktKtService.service.reptilecall.StockBatchSyncService
import com.example.StocktKtService.service.reptilecall.StockDataSyncService
import com.example.StocktKtService.service.reptilecall.StockFullSyncService
import com.example.StocktKtService.service.reptilecall.StockPriceHistoryService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

/**
 * 爬虫服务调用入口：只做路由，业务逻辑全在 service 层。
 *
 * 返回值是业务对象，HTTP 响应体由 GlobalResponseAdvice 自动包成 ApiResult，
 * 所以这里不出现 code / success 之类的字段。
 *
 * 为什么同步类接口全是 POST：它们有写库副作用，不满足 GET 的安全/幂等语义，
 * 浏览器预取、代理缓存、链接预览都可能误触发一次真实爬虫请求。
 * 入参用 query 参数而不是 body，是为了让这些「查一只股票」的调用可以直接在
 * Swagger / 浏览器地址栏里拼出来联调。
 */
@Tag(name = "爬虫服务调用", description = "调用 Python akshare 爬虫服务，爬取股票数据并幂等落库")
@RestController
@RequestMapping("/api/v1/reptile")
class ReptileCallController(
    private val reptileCallService: ReptileCallService,
    private val stockDataSyncService: StockDataSyncService,
    private val stockFullSyncService: StockFullSyncService,
    private val stockBatchSyncService: StockBatchSyncService,
    private val stockPriceHistoryService: StockPriceHistoryService
) {

    @Operation(
        summary = "查询单个股票的主营信息",
        description = "调用 akshare 服务查询单只股票的主营业务信息；当前为 mock 阶段，data 固定返回 true"
    )
    @GetMapping("/single-stock")
    fun singleStock(): Boolean = reptileCallService.querySingleStock()

    /**
     * 全量同步股票代码名称映射到本地库。
     */
    @Operation(
        summary = "全量同步 AB 股代码名称映射",
        description = "调用 akshare 的 /get-stock-list 拉取全量名单，按 code 幂等写入 stock_code_name，返回同步统计"
    )
    @PostMapping("/sync-stock-list")
    fun syncStockList(): SyncResult = reptileCallService.syncStockList()

    @Operation(
        summary = "同步股东户数",
        description = "调用三方 /get-shareholder-total 拉取该股票全部历史股东户数，" +
            "按 (code, end_date) 幂等写入 stock_shareholder_total。" +
            "该股票正在全量同步时本接口不执行，返回业务码 409 并提示「正在全量同步」"
    )
    @PostMapping("/sync-shareholder-total")
    fun syncShareholderTotal(
        @Parameter(description = "股票代码，支持 600519 / sh600519 / 600519.SH", required = true, example = "600519")
        @RequestParam("symbol") symbol: String
    ): SyncResult = stockDataSyncService.syncShareholderTotal(symbol)

    @Operation(
        summary = "同步指定区间的日线行情",
        description = "调用三方 /get-stock-price 拉取该股票在区间内的日线行情，" +
            "按 (code, trade_date, adjust) 幂等写入 stock_price_daily。" +
            "该股票正在全量同步时本接口不执行，返回业务码 409 并提示「正在全量同步」"
    )
    @PostMapping("/sync-stock-price")
    fun syncStockPrice(
        @Parameter(description = "股票代码，支持 600519 / sh600519 / 600519.SH", required = true, example = "600519")
        @RequestParam("symbol") symbol: String,

        @Parameter(description = "开始日期，格式 yyyy-MM-dd；不传由三方默认成当天", example = "2025-01-01")
        @RequestParam("startDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        startDate: LocalDate?,

        @Parameter(description = "结束日期，格式 yyyy-MM-dd；不传由三方默认成当天", example = "2025-12-31")
        @RequestParam("endDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        endDate: LocalDate?,

        @Parameter(description = "复权方式：不传=不复权，qfq=前复权，hfq=后复权", example = "")
        @RequestParam("adjust", required = false, defaultValue = "") adjust: String
    ): SyncResult = stockDataSyncService.syncStockPrice(symbol, startDate, endDate, adjust)

    /**
     * 获取历史股价（增量落库 stock_price_daily），只返回落库统计。
     *
     * 为什么是 POST：它会往 stock_price_daily 增量写数据，有写副作用，不满足 GET 的
     * 安全/幂等语义——浏览器预取、代理缓存、链接预览都可能误触发一次真实爬虫请求。
     * 但入参语义与 Python 侧 GET /api/v1/stocks/get-stock-price 一致
     * （symbol / start_date / end_date / adjust）。
     *
     * 增量规则（历史股价不会变，所以已入库的不回填）：
     * - stock_price_daily 已有该股票数据 → 从最近一次数据的交易日续拉到 endDate；
     * - 没有数据、用户也没传 startDate → 从 2015-01-01 起拉全量；
     * - 库里已覆盖到 endDate → 不再调上游，落库统计全为 0。
     *
     * 出参就是 SyncResult：saved 是本次更新了多少条；不回明细（单只十年 2500+ 行，
     * 塞进响应体没必要），要明细直接查 stock_price_daily。
     */
    @Operation(
        summary = "获取历史股价（增量落库）",
        description = "调用三方 /get-stock-price 拉取日线行情并幂等写入 stock_price_daily，返回落库统计。" +
            "查询前先看库里这只股票最新交易日：有数据就从最近一次数据续拉到 endDate，" +
            "没有数据且未传 startDate 时默认从 2015-01-01 起；" +
            "库里已覆盖到 endDate 时直接跳过上游（saved=0）。" +
            "历史股价不会变，已入库的部分不重复回填；该股票正在全量同步时返回业务码 409"
    )
    @PostMapping("/stock-price-history")
    fun stockPriceHistory(
        @Parameter(description = "股票代码，支持 600519 / sh600519 / 600519.SH", required = true, example = "600519")
        @RequestParam("symbol") symbol: String,

        @Parameter(
            description = "开始日期，格式 yyyy-MM-dd；不传时按库里最近一次数据，库里没有数据则为 2015-01-01",
            example = "2015-01-01"
        )
        @RequestParam("startDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        startDate: LocalDate?,

        @Parameter(description = "结束日期，格式 yyyy-MM-dd；不传为今天", example = "2026-12-08")
        @RequestParam("endDate", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        endDate: LocalDate?,

        @Parameter(description = "复权方式：不传=不复权，qfq=前复权，hfq=后复权", example = "")
        @RequestParam("adjust", required = false, defaultValue = "") adjust: String
    ): SyncResult = stockPriceHistoryService.fetchHistory(symbol, startDate, endDate, adjust)

    @Operation(
        summary = "同步关键指标（按报告期）",
        description = "调用三方 /stock-data-single 拉取该股票的关键指标长表，" +
            "按 (code, report_date, metric_name) 幂等写入 stock_financial_indicator。" +
            "该股票正在全量同步时本接口不执行，返回业务码 409 并提示「正在全量同步」"
    )
    @PostMapping("/sync-stock-indicator")
    fun syncStockIndicator(
        @Parameter(description = "股票代码，支持 600519 / sh600519 / 600519.SH", required = true, example = "600519")
        @RequestParam("symbol") symbol: String
    ): SyncResult = stockDataSyncService.syncStockIndicator(symbol)

    @Operation(
        summary = "同步历史分红",
        description = "调用三方 /get-share-out-bonus 拉取该股票全部历史分红明细，" +
            "按 (code, report_period) 幂等写入 stock_share_out_bonus。" +
            "该股票正在全量同步时本接口不执行，返回业务码 409 并提示「正在全量同步」"
    )
    @PostMapping("/sync-share-out-bonus")
    fun syncShareOutBonus(
        @Parameter(description = "股票代码，支持 600519 / sh600519 / 600519.SH", required = true, example = "600519")
        @RequestParam("symbol") symbol: String
    ): SyncResult = stockDataSyncService.syncShareOutBonus(symbol)

    /**
     * 单只股票全量同步：股东户数 + 历史分红 + 关键指标 + 日线行情，串行跑一遍。
     *
     * 同步阻塞执行。之所以不做成异步任务：各块加起来约 15~40 秒（日线首轮补历史更多），
     * 同步返回能让调用方一次拿到完整结果，不需要再引入任务查询与轮询。
     * 但请确认网关/客户端超时大于这个量级 —— 一旦被掐断，响应体不可信，
     * 要以 /sync-task-status 查到的账本状态为准。
     *
     * 部分成功不报错：success=false，items 里失败那块带 errorMsg，
     * 之后调对应的单接口补数即可，不用整只股票重跑。
     */
    @Operation(
        summary = "单只股票全量同步",
        description = "按任务清单依次同步股东户数、历史分红、关键指标、日线行情并落库。" +
            "日线走增量：库里已有就从最近一次交易日续拉，没有就从 2015-01-01 起拉，已覆盖到今天则不打上游。" +
            "各块独立成败，返回逐块明细；失败的块可调对应单接口补数。" +
            "执行过程逐块写入 stock_sync_task 账本，可用 /sync-task-status 查看"
    )
    @PostMapping("/sync-stock-full")
    fun syncStockFull(
        @Parameter(description = "股票代码，支持 600519 / sh600519 / 600519.SH", required = true, example = "600519")
        @RequestParam("symbol") symbol: String
    ): AsyncSigleStockFullDataResult = stockFullSyncService.syncAll(symbol)

    /**
     * 查同步账本：这只股票每块任务最近一次的执行状态。
     *
     * 定位是「手动重试前的定损」——看清哪块 FAILED、哪块停在 RUNNING（被中断），
     * 只补那一块，别整只股票重来。只读，不改任何数据。
     */
    @Operation(
        summary = "查询单只股票同步账本",
        description = "返回该股票每块任务最近一次执行状态（RUNNING / SUCCESS / FAILED）、" +
            "落库条数、失败原因、累计执行次数。用于失败后定位需要补哪一块"
    )
    @GetMapping("/sync-task-status")
    fun syncTaskStatus(
        @Parameter(description = "股票代码，支持 600519 / sh600519 / 600519.SH", required = true, example = "600519")
        @RequestParam("symbol") symbol: String
    ): List<StockSyncTaskStatusResult> = stockFullSyncService.queryTaskStatus(symbol)

    /**
     * 启动一轮批量同步：**全量跑一遍 + 补一轮失败的**，两阶段跑完即结束。
     *
     * **不阻塞**：提交到后台线程池后立即返回 RUNNING 快照。一轮可能是几个小时
     * （5659 只 × 每只间隔），如果在这里同步执行，请求必被网关截断，而截断后响应体不可信。
     *
     * **支持断点续跑**：游标表 stock_sync_batch_cursor 里有一行，说明上一轮没跑完，
     * 本次会接着它跑；跑完（FINISHED）那行会被删除，下次 start 就是全新一轮。
     * 所以「暂停 → 再点开始」不会再从头扫一遍。
     *
     * 进度与结果以 /sync-batch/status 为准。重复调用会拿到业务码 409（body 的 code），不排队。
     *
     * 注意错误码的位置：按本项目的全局约定，HTTP 状态码恒为 200，成功与否看响应体里的 code。
     * 所以「已有批次在执行」是 `code=409`，HTTP 仍是 200 —— 客户端不要按 HTTP 状态码判冲突，
     * 否则会全部漏判（详见 ErrorCode 与 GlobalExceptionHandler 的约定说明）。
     */
    @Operation(
        summary = "启动批量同步（全量 + 失败重试，支持续跑）",
        description = "按 stock_sync_task.last_success_at 水位线取出「本轮开始前未成功过」的全部股票（不设条数上限），" +
            "逐只执行全量同步（股东户数/历史分红/关键指标/日线行情），每只之间等待「传入秒数 + 随机 2~5 秒」。" +
            "第一阶段跑完后，从账本里捞出本轮 FAILED / RUNNING 的股票再补跑一轮，" +
            "第二轮间隔 = 传入秒数 + 10 秒（同样叠加 2~5 秒抖动）；第二轮跑完不论是否还有失败都结束。" +
            "本轮起点落在 stock_sync_batch_cursor 里：中途暂停或进程重启后再调本接口会接着跑，" +
            "只有跑完（FINISHED）才清空游标、下次从头开始。" +
            "立即返回 RUNNING 快照，不阻塞请求；用 /sync-batch/status 查进度，/sync-batch/pause 暂停。" +
            "错误码统一放在 body 的 code 里（HTTP 恒为 200）：" +
            "已有批次在执行 code=409；入参越界 code=400；" +
            "股票列表未初始化（stock_code_name 为空）code=503，需先调 /sync-stock-list"
    )
    @PostMapping("/sync-batch/start")
    fun startBatchSync(
        @Parameter(
            description = "每只股票之间的基础间隔（秒）。实际等待 = 本值 + 随机 2~5 秒；" +
                "第二阶段重试时 = 本值 + 10 秒，再叠加同样的抖动。不传用配置默认值",
            example = "3"
        )
        @RequestParam("intervalSeconds", required = false) intervalSeconds: Int?,

        @Parameter(
            description = "强制丢弃未完成的游标、从头开始。日常不需要传；" +
                "仅用于「上一轮卡在一批永远失败的股票上，想彻底重来」这类人工干预",
            example = "false"
        )
        @RequestParam("restart", required = false, defaultValue = "false") restart: Boolean
    ): StockBatchRunSnapshot = stockBatchSyncService.start(intervalSeconds, restart)

    /**
     * 暂停批量同步。
     *
     * 语义是「不再开始新的，当前这只跑完就停」：不 kill 线程、不打断正在进行的 HTTP 调用。
     * 等待间隔期间按 1 秒切片检查，所以真正停下的延迟 ≈ 单只耗时（通常 1~2 秒，最坏 60 秒）。
     *
     * 暂停不会丢进度：游标保留在 stock_sync_batch_cursor 里，再调 start 会接着跑。
     *
     * 幂等：空闲时调用返回 IDLE，不报错。
     */
    @Operation(
        summary = "暂停批量同步",
        description = "置停止标志，当前这只股票跑完后循环退出，剩余候选不再处理（也不会进入第二阶段重试）。" +
            "立即返回 STOPPING（或空闲时的 IDLE），不等待收尾完成。" +
            "进度不会丢：再次调用 /sync-batch/start 会从「本轮还没成功的」接着跑，不需要恢复接口"
    )
    @PostMapping("/sync-batch/pause")
    fun pauseBatchSync(): StockBatchRunSnapshot = stockBatchSyncService.pause()

    /**
     * 查批量同步状态。
     *
     * IDLE / RUNNING / STOPPING 三态，附带当前阶段（1=全量 2=重试）、
     * 当前阶段的计数、正在处理的代码，以及最近一次汇总（两个阶段的结果 + 退出原因）。
     */
    @Operation(
        summary = "查询批量同步状态",
        description = "返回当前状态（IDLE / RUNNING / STOPPING）、当前阶段（1=全量 2=失败重试）、" +
            "当前阶段的候选/已处理/成功/失败/跳过数量、正在处理的股票代码、已耗时，" +
            "以及最近一次结束汇总（含两个阶段各自的统计与退出原因：FINISHED / STOPPED / FAILED）。只读"
    )
    @GetMapping("/sync-batch/status")
    fun batchSyncStatus(): StockBatchRunSnapshot = stockBatchSyncService.snapshot()
}
