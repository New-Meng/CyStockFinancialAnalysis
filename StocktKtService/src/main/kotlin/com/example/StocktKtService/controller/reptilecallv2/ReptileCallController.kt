package com.example.StocktKtService.controller.reptilecallv2

import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.model.reptilecallv2.IndicatorFullSyncSnapshot
import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockSyncLedgerEntity
import com.example.StocktKtService.service.reptilecallv2.ShareOutBonusSyncService
import com.example.StocktKtService.service.reptilecallv2.ShareholderTotalSyncService
import com.example.StocktKtService.service.reptilecallv2.StockCodeNameSyncService
import com.example.StocktKtService.service.reptilecallv2.StockIndicatorFullSyncService
import com.example.StocktKtService.service.reptilecallv2.StockIndicatorSyncService
import com.example.StocktKtService.service.reptilecallv2.StockPriceSyncService
import com.example.StocktKtService.service.reptilecallv2.SyncLedgerService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 爬虫服务调用入口 **v2**：同步股票基础信息、关键指标（单期 / 全量逐期）、
 * 日线行情、历史股东户数、分红送股。
 *
 * 为什么单开一个包而不是在 v1 的 controller 里加个 /v2/xxx 的路径：
 * v2 的字段口径与 v1 不兼容（tushare 原生字段 vs 同花顺汇总后的 code/type/bourse），
 * 分包能让「哪些接口走新口径」一眼看清；等 v2 完整替代 v1 时，删掉整个 reptilecallv2 目录即可，
 * 不会留下一堆需要逐个判断归属的混编路由。
 *
 * 路径前缀 /api/v2/reptile 与 Python 服务的 /api/v2 呼应，但两者是独立的 API：
 * 本服务的 v2 仍是对外业务接口（拉取 + 落库），不是对 Python v2 的透传。
 *
 * 类名与 v1 的 ReptileCallController 相同、包不同，Spring 默认 bean 名会撞车，
 * 所以显式命名 reptileCallControllerV2。
 */
@Tag(name = "爬虫服务调用-v2", description = "v2 口径（tushare 数据源）的同步接口，字段原封不动落库")
@RestController("reptileCallControllerV2")
@RequestMapping("/api/v2/reptile")
class ReptileCallController(
    private val stockCodeNameSyncService: StockCodeNameSyncService,
    private val stockIndicatorSyncService: StockIndicatorSyncService,
    private val stockIndicatorFullSyncService: StockIndicatorFullSyncService,
    private val stockPriceSyncService: StockPriceSyncService,
    private val shareholderTotalSyncService: ShareholderTotalSyncService,
    private val shareOutBonusSyncService: ShareOutBonusSyncService,
    private val syncLedgerService: SyncLedgerService
) {

    /**
     * 全量同步股票基础信息到 stock_code_name_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/get-stock-list` 一致：**无入参**
     * （Python 侧默认查 list_status='L'，即在市股票），所以这里也不开放过滤条件，
     * 避免两边口径不一致。
     *
     * 出参与 v1 的同步接口保持同一套 SyncResult：total / saved / skipped / batches / costMs，
     * 调用方不需要为 v2 记第二种结构。
     */
    @Operation(
        summary = "全量同步股票基础信息（v2）",
        // 显式指定 operationId：v1 也有一个同名方法 syncStockList，
        // springdoc 默认按方法名生成，两个会重复，谁被改名成 xxx_1 取决于扫描顺序。
        // 生成客户端或做接口自动化时，名字必须稳定，所以这里写死。
        operationId = "syncStockListV2",
        description = "调用 Python 服务 /api/v2/stocks/get-stock-list（tushare stock_basic）拉取全量名单，" +
            "按 ts_code 幂等写入 stock_code_name_v2，返回同步统计。" +
            "接口返回的 17 个字段全部原样落库（含 YYYYMMDD 格式的上市/退市日期），" +
            "仅跳过 ts_code / symbol / name 为空的脏记录（三列是唯一键或 NOT NULL，缺了无法入库）"
    )
    @PostMapping("/sync-stock-list")
    fun syncStockList(): SyncResult = stockCodeNameSyncService.syncStockList()

    /**
     * 同步某个期限的全市场财务关键指标（v2）到 stock_financial_indicator_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/stock-data-single` 对齐：**没有股票代码入参**，
     * period / startDate / endDate / annDate 至少传一个（都是 YYYYMMDD），推荐只传 period。
     * 刻意不开放 fields 参数：落库是整行 upsert，上游少给的列会覆盖掉库里已有的值。
     *
     * 一次调用会写入数千只股票的数据（一个报告期约 7000 行），耗时远高于按股票同步。
     *
     * 出参与 v1 的同步接口同一套 SyncResult：total 是上游返回的原始行数，
     * saved 是可入库行数，skipped 是 ts_code / end_date 缺失或重复被丢掉的记录数。
     */
    @Operation(
        summary = "同步关键指标（v2，按期限拉全市场）",
        operationId = "syncStockIndicatorV2",
        description = "调用 Python 服务 /api/v2/stocks/stock-data-single（tushare fina_indicator_vip）" +
            "拉取指定期限的全市场关键指标宽表，按 (ts_code, end_date) 幂等写入 stock_financial_indicator_v2。" +
            "接口返回的指标字段原样落库；skipped 包含两类：ts_code / end_date 缺失的脏记录，" +
            "以及同一 (股票, 报告期) 的重复记录（上游会给 update_flag=1/0 两条，优先保留更新版）。" +
            "period / startDate / endDate / annDate 至少传一个，格式 YYYYMMDD；" +
            "跨多期会触发上游 12000 行截断，建议一次一个 period"
    )
    @PostMapping("/sync-stock-indicator")
    fun syncStockIndicator(
        @Parameter(description = "指定报告期，格式 YYYYMMDD；如 20250930 表示三季报（推荐，一次一期）", example = "20250930")
        @RequestParam("period", required = false) period: String?,

        @Parameter(description = "报告期起，格式 YYYYMMDD", example = "20250101")
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(description = "报告期止，格式 YYYYMMDD", example = "20251231")
        @RequestParam("endDate", required = false) endDate: String?,

        @Parameter(description = "公告日期，格式 YYYYMMDD", example = "20251030")
        @RequestParam("annDate", required = false) annDate: String?
    ): SyncResult = stockIndicatorSyncService.syncStockIndicator(
        period = period,
        startDate = startDate,
        endDate = endDate,
        annDate = annDate
    )

    /**
     * 全量逐期同步关键指标（v2）：给定区间 → 展开成报告期 → 一期一期拉。
     *
     * **为什么不在一个请求里同步跑完**：47 个报告期按 5~15 秒/期估要 4~12 分钟，
     * 远超常见网关的 60 秒超时。被掐断后调用方既拿不到结果，也不知道服务端写到第几期。
     * 所以这里 submit 到后台线程池后**立即返回快照**，进度靠 /sync-stock-indicator/status 轮询。
     *
     * 为什么不接受「一次拉完整个区间」：tushare 单次上限 12000 行，
     * 单期全市场约 5600 行，两三期就触顶并被静默截断，所以逐期是唯一可行做法。
     */
    @Operation(
        summary = "全量逐期同步关键指标（v2，异步）",
        operationId = "syncStockIndicatorFullV2",
        description = "把 startDate~endDate 展开成报告期列表（只取季度末 03-31 / 06-30 / 09-30 / 12-31），" +
            "逐期调用 stock_financial_indicator_v2 的同步逻辑，期与期之间等 1~3 秒。" +
            "startDate 不传默认 2015-01-01，endDate 不传默认今天（传未来会收敛到今天）；" +
            "2015-01-01 至今约 47 期，按实测每期 20~25 秒估约 15~20 分钟。" +
            "接口立即返回 RUNNING 快照，进度用 /sync-stock-indicator/status 查，" +
            "中途可用 /sync-stock-indicator/stop 停止（当前这一期跑完才停，已入库的期不会回滚）。" +
            "单期失败不会中断整轮，失败期列在 failedList 里，用 /sync-stock-indicator?period=xxx 补"
    )
    @PostMapping("/sync-stock-indicator/full")
    fun syncStockIndicatorFull(
        @Parameter(
            description = "起始日期，支持 yyyy-MM-dd 或 yyyyMMdd；不传默认 2015-01-01",
            example = "2015-01-01"
        )
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(
            description = "结束日期，支持 yyyy-MM-dd 或 yyyyMMdd；不传默认今天，传未来会被收敛到今天",
            example = "2026-12-09"
        )
        @RequestParam("endDate", required = false) endDate: String?
    ): IndicatorFullSyncSnapshot = stockIndicatorFullSyncService.start(startDate, endDate)

    /**
     * 请求停止全量逐期同步。
     *
     * **只能协作式停止**：当前这一期（可能正在 HTTP 请求或落库）跑完才退出，最坏多等一期（约 20 秒）。
     * 不用 Thread.interrupt() 强杀：RestTemplate 的阻塞读不一定响应中断，强杀更容易漏掉连接释放，
     * 而且会留下「库里写了一半、状态显示已停」的不一致。
     *
     * 幂等：没在跑时返回当前快照（IDLE + 上一轮结果），不报错。
     */
    @Operation(
        summary = "停止全量逐期同步关键指标（v2）",
        operationId = "stopStockIndicatorFullV2",
        description = "置停止标志后立即返回快照（state=STOPPING）。当前正在跑的那一期会完整跑完才退出，" +
            "之后 state 变回 IDLE、stopPending=false。已写入的期保留（幂等 upsert，下次重跑覆盖）。" +
            "未在执行时直接返回 IDLE 快照，不会报错"
    )
    @PostMapping("/sync-stock-indicator/stop")
    fun stopStockIndicatorFull(): IndicatorFullSyncSnapshot = stockIndicatorFullSyncService.stop()

    /**
     * 查询全量逐期同步的进度。
     *
     * 只读、无副作用，所以用 GET。start / stop 返回的都是同一个结构，
     * 调用方只需一套解析逻辑。
     */
    @Operation(
        summary = "查询全量逐期同步关键指标（v2）的进度",
        operationId = "getStockIndicatorFullStatusV2",
        description = "返回当前进度快照。state=IDLE 且 finishedAt 非空表示上一轮已结束，" +
            "此时 donePeriods/failedPeriods/savedRows 保留的是上一轮的最终结果（下一次 start 才清零）。" +
            "从未启动过时各计数为 0、startedAt 为 null"
    )
    @GetMapping("/sync-stock-indicator/status")
    fun getStockIndicatorFullStatus(): IndicatorFullSyncSnapshot = stockIndicatorFullSyncService.snapshot()

    /**
     * 同步日线行情（v2）到 stock_price_daily_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/get-stock-price` 对齐（日期都是 YYYYMMDD）：
     * tsCode / tradeDate / startDate / endDate 全部可选，组合决定口径 ——
     * 全不传是「最近一个交易日的全市场」（实测 5579 行），这在 tushare 的 daily 接口里是合法的默认行为。
     *
     * 与 v1 的 /api/v1/reptile/sync-stock-price 的区别：
     * v1 按 6 位 code 拉、带 sh/ 前缀、支持 qfq/hfq 三套复权，返回的是腾讯口径；
     * v2 按 ts_code 拉、只有不复权价格，表也是独立的 stock_price_daily_v2。
     *
     * 出参与其它同步接口同一套 SyncResult。
     */
    @Operation(
        summary = "同步日线行情（v2）",
        operationId = "syncStockPriceV2",
        description = "调用 Python 服务 /api/v2/stocks/get-stock-price（tushare daily），" +
            "按 (ts_code, trade_date) 幂等写入 stock_price_daily_v2，返回同步统计。" +
            "tsCode 不传则按交易日拉全市场；tradeDate 传非交易日上游返回空列表（不报错，saved=0）。" +
            "只有不复权口径（tushare daily 不提供复权价）；vol 单位是手、amount 单位是千元，均为上游原始口径。" +
            "skipped = 缺 ts_code / trade_date 的脏行 + 同一 (股票, 交易日) 的重复行。" +
            "上游单次上限 6000 行，跨多日 × 全市场会被截断（响应里的 truncated），建议按 tradeDate 单日同步"
    )
    @PostMapping("/sync-stock-price")
    fun syncStockPrice(
        @Parameter(description = "TS 代码，如 600519.SH；不传则按交易日拉全市场", example = "600519.SH")
        @RequestParam("tsCode", required = false) tsCode: String?,

        @Parameter(description = "交易日，格式 YYYYMMDD；非交易日返回空列表", example = "20261208")
        @RequestParam("tradeDate", required = false) tradeDate: String?,

        @Parameter(description = "开始日期，格式 YYYYMMDD；与 tsCode 搭配取单只股票的一段日线", example = "20260101")
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(description = "结束日期，格式 YYYYMMDD", example = "20261208")
        @RequestParam("endDate", required = false) endDate: String?
    ): SyncResult = stockPriceSyncService.syncStockPrice(tsCode, tradeDate, startDate, endDate)

    /**
     * 同步历史股东户数（v2）到 stock_shareholder_total_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/get-shareholder-total` 对齐。
     * **注意两个只差一个下划线的参数**（上游原样定义，这里不改名）：
     * - enddate：截止日期（报告期末，20260930）
     * - endDate：公告结束日期，与 startDate 组成公告日区间
     *
     * 全不传是「全市场最新一批」（约 5500 行）。上游单次上限就是 5500 行，
     * 全市场口径必然触顶，需要按公告日区间或报告期分批拉。
     *
     * 出参与其它同步接口同一套 SyncResult：total 是上游原始行数，
     * saved 是可入库行数，skipped 是缺 ts_code / end_date 或同键重复被丢掉的条数。
     */
    @Operation(
        summary = "同步历史股东户数（v2）",
        operationId = "syncShareholderTotalV2",
        description = "调用 Python 服务 /api/v2/stocks/get-shareholder-total（tushare stk_holdernumber），" +
            "按 (ts_code, end_date) 幂等写入 stock_shareholder_total_v2，返回同步统计。" +
            "tsCode 传单只股票（含全部历史），enddate 传某个报告期末拉全市场，" +
            "startDate + endDate 按**公告日**区间过滤（注意 enddate 与 endDate 含义不同）。" +
            "holder_num 上游偶发为空，落库保持 NULL（不写 0，避免把「未知」当成「零股东」）。" +
            "上游单次上限实测 5500 行，全市场口径容易触顶（响应里的 truncated）"
    )
    @PostMapping("/sync-shareholder-total")
    fun syncShareholderTotal(
        @Parameter(description = "TS 代码，如 600519.SH", example = "600519.SH")
        @RequestParam("tsCode", required = false) tsCode: String?,

        @Parameter(description = "公告日期（单日），格式 YYYYMMDD", example = "20261031")
        @RequestParam("annDate", required = false) annDate: String?,

        @Parameter(description = "截止日期（报告期末），注意区别于 endDate", example = "20260930")
        @RequestParam("enddate", required = false) enddate: String?,

        @Parameter(description = "公告开始日期，格式 YYYYMMDD", example = "20261101")
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(description = "公告结束日期，注意区别于 enddate", example = "20261130")
        @RequestParam("endDate", required = false) endDate: String?
    ): SyncResult = shareholderTotalSyncService.syncShareholderTotal(
        tsCode, annDate, enddate, startDate, endDate
    )

    /**
     * 同步分红送股（v2）到 stock_share_out_bonus_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/get-share-out-bonus` 对齐。
     * **定位条件至少给一个**（tsCode / annDate / recordDate / exDate / impAnnDate），
     * 全空时上游直接报参数校验失败，所以这里先挡成 400。
     * divProc 只是附加过滤（Python 侧在返回结果上本地筛），不能单独使用。
     *
     * 落库按 (ts_code, end_date, div_proc) 分行：同一分红年度的
     * 预披露 / 预案 / 股东大会通过 / 实施 各占一行，取最终方案请筛 div_proc='实施'。
     */
    @Operation(
        summary = "同步分红送股（v2）",
        operationId = "syncShareOutBonusV2",
        description = "调用 Python 服务 /api/v2/stocks/get-share-out-bonus（tushare dividend），" +
            "按 (ts_code, end_date, div_proc) 幂等写入 stock_share_out_bonus_v2，返回同步统计。" +
            "tsCode / annDate / recordDate / exDate / impAnnDate 至少传一个（日期格式 YYYYMMDD），" +
            "divProc（预披露/预案/股东大会通过/实施）只能作为附加过滤。" +
            "同一分红年度会保留多条进度记录，只有 div_proc='实施' 那条的 exDate / cashDiv 是最终值。" +
            "skipped 包含两类：缺 ts_code / end_date 的脏行，以及同一 (股票, 年度, 进度) 的重复行" +
            "（上游对同一公告日会给出数值微差的两条，这里保留第一条）"
    )
    @PostMapping("/sync-share-out-bonus")
    fun syncShareOutBonus(
        @Parameter(description = "TS 代码，如 600519.SH（推荐，单只股票全历史约 90 行）", example = "600519.SH")
        @RequestParam("tsCode", required = false) tsCode: String?,

        @Parameter(description = "公告日（预案、决案），格式 YYYYMMDD", example = "20260815")
        @RequestParam("annDate", required = false) annDate: String?,

        @Parameter(description = "股权登记日，格式 YYYYMMDD", example = "20260619")
        @RequestParam("recordDate", required = false) recordDate: String?,

        @Parameter(description = "除权除息日，格式 YYYYMMDD", example = "20260622")
        @RequestParam("exDate", required = false) exDate: String?,

        @Parameter(description = "实施公告日，格式 YYYYMMDD", example = "20260613")
        @RequestParam("impAnnDate", required = false) impAnnDate: String?,

        @Parameter(description = "实施进度过滤：预披露 / 预案 / 股东大会通过 / 实施（只能附加使用）", example = "实施")
        @RequestParam("divProc", required = false) divProc: String?
    ): SyncResult = shareOutBonusSyncService.syncShareOutBonus(
        tsCode, annDate, recordDate, exDate, impAnnDate, divProc
    )

    /**
     * 查询同步账本（stock_sync_ledger_v2）。
     *
     * 四种同步（关键指标 / 股东户数 / 分红送股 / 日线行情）每执行一次就落一条，
     * 无论成功失败。失败可追溯不靠内存快照（下次 start 就清空）也不靠日志
     * （本项目只输出到控制台），只靠这张表。
     *
     * 两种用法：
     * - 传 batchId：查「某一轮」的全部期，典型场景是拿 status 里的 batchId 回看失败期；
     * - 不传：按 taskType / status 查最近 N 条，典型场景是「分红送股最近有没有失败过」。
     */
    @Operation(
        summary = "查询 v2 同步账本",
        operationId = "getSyncLedgerV2",
        description = "逐次执行流水的只读查询。status 三态：SUCCESS=有数据入库 / EMPTY=上游 0 行（不算失败）/ FAILED=重试后仍失败；" +
            "attempts=2 且 SUCCESS 表示「重试救回来了」。batchId、taskType、status、limit 全部可选"
    )
    @GetMapping("/sync-ledger")
    fun getSyncLedger(
        @Parameter(description = "批次 id；传了就忽略 taskType/status/limit，返回该批全部记录", example = "INDICATOR-20261209-171230-A3F9")
        @RequestParam("batchId", required = false) batchId: String?,

        @Parameter(description = "任务类型：INDICATOR / SHAREHOLDER_TOTAL / SHARE_OUT_BONUS / PRICE_DAILY", example = "INDICATOR")
        @RequestParam("taskType", required = false) taskType: String?,

        @Parameter(description = "状态：SUCCESS / EMPTY / FAILED", example = "FAILED")
        @RequestParam("status", required = false) status: String?,

        @Parameter(description = "条数上限，默认 50，最大 500", example = "50")
        @RequestParam("limit", required = false) limit: Int?
    ): List<StockSyncLedgerEntity> =
        if (!batchId.isNullOrBlank()) {
            syncLedgerService.listByBatch(batchId.trim())
        } else {
            syncLedgerService.listRecent(taskType, status, limit)
        }
}
