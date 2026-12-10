package com.example.StocktKtService.controller.reptilecallv2

import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.model.reptilecallv2.IndicatorFullSyncSnapshot
import com.example.StocktKtService.model.reptilecallv2.StockAllSyncSnapshot
import com.example.StocktKtService.model.reptilecallv2.StockIncrementalSnapshot
import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockSyncLedgerEntity
import com.example.StocktKtService.service.reptilecallv2.ShareOutBonusSyncService
import com.example.StocktKtService.service.reptilecallv2.ShareholderTotalSyncService
import com.example.StocktKtService.service.reptilecallv2.StockAllSyncService
import com.example.StocktKtService.service.reptilecallv2.StockCodeNameSyncService
import com.example.StocktKtService.service.reptilecallv2.StockIncrementalSyncService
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
 * 每日指标、历史股东户数、分红送股。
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
    private val stockAllSyncService: StockAllSyncService,
    private val stockIncrementalSyncService: StockIncrementalSyncService,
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

        @Parameter(
            description = "股票代码，如 600519.SH。传了就只同步这一只（可不带任何期限条件）；" +
                "不传则按期限拉全市场",
            example = "600519.SH"
        )
        @RequestParam("tsCode", required = false) tsCode: String?,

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
        annDate = annDate,
        tsCode = tsCode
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
     * 增量刷新关键指标（v2）：窗口由服务端按「账本水位 + 库内每期行数」自动算出。
     *
     * 三种用法：
     * · 什么都不传 —— 最近 2 期无条件重刷，更早的缺口自动往前补（补到连续两期都有数据为止）；
     * · `period=20260930` —— 只跑这一期，跳过推算（手工补某一期）；
     * · `lookbackPeriods` / `maxGapPeriods` —— 微调自动窗口。
     *
     * 水位为什么以「库内每期行数」为准而不是账本：账本说跑过、库里却是空壳
     * （上游截断/落库中断）只有行数看得出来；反过来账本被清理过、库里数据还在的情况，
     * 只看账本会把 47 期全判成缺口。数据本身才是最终事实。
     *
     * 编排、账本、进度、停止全部复用 full 那一套，status / stop 两个接口通用。
     */
    @Operation(
        summary = "增量刷新关键指标（v2，异步；窗口自动推算）",
        operationId = "syncStockIndicatorIncrementalV2",
        description = "不传 period 时窗口自动推算：锚点是「今天之前的最后一个季度末」，" +
            "最近 lookbackPeriods 期（默认 2）无条件重刷（最新期在披露期内行数仍在增长），" +
            "更早的缺口按库内每期行数（< 1000 行视为空壳）自动往前补，" +
            "遇到连续 2 期都有数据才停，最多补 maxGapPeriods 期（默认 12）。" +
            "传 period=yyyyMMdd 则只跑这一期（必须是 03-31/06-30/09-30/12-31，其它日期上游返回 0 行）。" +
            "每期约 20~25 秒；缺口超过上限返回 400 并提示改用 full。" +
            "表内无任何数据时返回 400，请先用 /sync-stock-indicator/full 做初始全量。" +
            "其余行为（立即返回 RUNNING 快照、status 轮询、stop 协作式停止、失败不中断）与 full 完全一致"
    )
    @PostMapping("/sync-stock-indicator/incremental")
    fun syncStockIndicatorIncremental(
        @Parameter(
            description = "只跑这一期，格式 yyyyMMdd 且必须是季度末（20260331/20260630/20260930/20261231）；" +
                "传了就忽略 lookbackPeriods / maxGapPeriods",
            example = "20260930"
        )
        @RequestParam("period", required = false) period: String?,

        @Parameter(
            description = "基础重刷期数（最近 N 期无条件重扫），范围 2~5，不传默认 2；" +
                "1 期会漏掉上一期补披露，故不允许 —— 只想跑一期请用 period",
            example = "2"
        )
        @RequestParam("lookbackPeriods", required = false) lookbackPeriods: Int?,

        @Parameter(
            description = "自动往前补的缺口上限期数，默认 12，范围 1~40；超过上限不会截断，而是 400 提示改用 full",
            example = "12"
        )
        @RequestParam("maxGapPeriods", required = false) maxGapPeriods: Int?
    ): IndicatorFullSyncSnapshot =
        stockIndicatorFullSyncService.startIncremental(period, lookbackPeriods, maxGapPeriods)

    /**
     * 单只股票的关键指标定点更新（同步返回，不进后台队列）。
     *
     * 为什么单独一个端点而不是塞进 incremental：返回类型根本不同 ——
     * incremental 是「多期长任务」，必须立即返回快照再去轮询；单股就是一次上游请求
     * （实测 600519.SH 全历史 197 行 / 104 期、约 0.5 秒），同步返回结果最直观。
     *
     * 单股口径允许不带任何期限条件：上游对 `ts_code` 是「这一只的全历史」，
     * 实测 197 行远低于 12000 行上限，不存在截断风险。
     *
     * 落库与全市场走同一张表、同一段 upsert，指标字段集也相同（都是 tushare 默认列），
     * 所以单股重跑不会把全市场刷出来的值改坏。
     */
    @Operation(
        summary = "单只股票的关键指标定点更新（v2，同步）",
        operationId = "syncStockIndicatorByStockV2",
        description = "传 tsCode 只同步这一只股票（可再叠加 period 只同步某一期）。" +
            "不传 period 时拉该股全历史（实测 600519.SH 197 行 / 104 期，约 0.5 秒）。" +
            "崩溃/改数据后定点修复用，不占增量窗口、也不推进水位。" +
            "记账维度是 INDICATOR_STOCK（task_key = tsCode[|期号]），与「一期全市场」的 INDICATOR 分开，" +
            "不会干扰增量水位判断。与其它同步任务互斥，撞上时返回 409"
    )
    @PostMapping("/sync-stock-indicator/stock")
    fun syncStockIndicatorByStock(
        @Parameter(description = "股票代码，如 600519.SH（后缀必须大写）", example = "600519.SH")
        @RequestParam("tsCode") tsCode: String,

        @Parameter(
            description = "可选，只同步该股的这一期；不传则拉全历史",
            example = "20260930"
        )
        @RequestParam("period", required = false) period: String?
    ): SyncResult = stockIndicatorSyncService.syncStockIndicator(period = period, tsCode = tsCode)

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
     * 同步每日指标（v2）到 stock_price_daily_v2。
     *
     * 入参与 Python 侧 `GET /api/v2/stocks/get-stock-price` 对齐（日期都是 YYYYMMDD）：
     * tsCode / tradeDate / startDate / endDate 全部可选，组合决定口径 ——
     * 全不传是「最近一个交易日的全市场」（实测 5580 行），这在 tushare 的 daily_basic 接口里是合法的默认行为。
     *
     * **口径变化**：这里同步的是 tushare **daily_basic（每日指标）**，
     * 只有收盘价 + 换手/量比 + PE/PB/PS/股息率 + 股本/市值，
     * **不包含开高低收、成交量额**（要 K 线请另接 daily）。
     * 股本/市值的单位是万股 / 万元，入库保持原值不做换算。
     *
     * 一个容易踩的坑：只传 tsCode 不传日期时，上游只返回**最近 1 个交易日**，
     * 不是全历史；补历史必须同时给 startDate / endDate。
     *
     * 与 v1 的 /api/v1/reptile/sync-stock-price 的区别：
     * v1 按 6 位 code 拉、带 sh/ 前缀、支持 qfq/hfq 三套复权的腾讯日线；
     * v2 按 ts_code 拉、只给当日指标，表也是独立的 stock_price_daily_v2。
     *
     * 出参与其它同步接口同一套 SyncResult。
     */
    @Operation(
        summary = "同步每日指标（v2）",
        operationId = "syncStockPriceV2",
        description = "调用 Python 服务 /api/v2/stocks/get-stock-price（tushare daily_basic），" +
            "按 (ts_code, trade_date) 幂等写入 stock_price_daily_v2，返回同步统计。" +
            "内容是收盘价 + 换手率/量比 + PE/PB/PS/股息率 + 股本/市值，" +
            "**不含开高低收与成交量额**（那是 tushare daily 的口径，不在本表）。" +
            "tsCode 不传则按交易日拉全市场；只传 tsCode 时上游只给最近 1 个交易日，" +
            "补历史需同时传 startDate / endDate。" +
            "tradeDate 传非交易日上游返回空列表（不报错，saved=0）。" +
            "股本单位是万股、市值单位是万元，入库保持上游原值不做换算。" +
            "skipped = 缺 ts_code / trade_date 的脏行 + 同一 (股票, 交易日) 的重复行。" +
            "上游单次上限 6000 行，跨 2 天以上的全市场区间就会截断（响应里的 truncated），建议按 tradeDate 单日同步"
    )
    @PostMapping("/sync-stock-price")
    fun syncStockPrice(
        @Parameter(description = "TS 代码，如 600519.SH；不传则按交易日拉全市场", example = "600519.SH")
        @RequestParam("tsCode", required = false) tsCode: String?,

        @Parameter(description = "交易日，格式 YYYYMMDD；非交易日返回空列表", example = "20261209")
        @RequestParam("tradeDate", required = false) tradeDate: String?,

        @Parameter(
            description = "开始日期，格式 YYYYMMDD；与 tsCode 搭配取单只股票的一段指标（只传 tsCode 时上游只给最近 1 天）",
            example = "20260101"
        )
        @RequestParam("startDate", required = false) startDate: String?,

        @Parameter(description = "结束日期，格式 YYYYMMDD", example = "20261209")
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
     * 合计同步（v2）：循环 `stock_code_name_v2` 全表，逐股同步股东户数 / 分红送股。
     *
     * **为什么是逐股而不是按期拉全市场**：一只股票的股东户数全历史实测只有 108 行、
     * 分红 90 行，一次请求就能拿全；按报告期拉全市场要 47 次请求、每期数千行，
     * 还得应对 12000 行截断。那个思路只适用于「一期全市场」的指标接口。
     *
     * **耗时**：实测 0.46 秒/单元，5583 只 × 2 类 = 11166 个单元 ≈ 1.5 小时、约 100 万行。
     * 所以异步执行，启动接口只返回快照，进度靠 /sync-stock-all/status 轮询。
     *
     * **断点续跑**：把上一轮快照里的 batchId 原样传回来，账本里已 SUCCESS/EMPTY 的单元
     * 会被跳过，只补没跑成功的。1.5 小时的任务没有这个能力等于随时可能白跑。
     */
    @Operation(
        summary = "合计同步股东户数与分红送股（v2，异步）",
        operationId = "syncStockAllV2",
        description = "循环 stock_code_name_v2 全表，逐股拉取并落库。每只股票两类数据都跑完才进入下一只，" +
            "所以中途停止时不会出现「所有股票都有一半数据」的偏态。" +
            "taskTypes 不传默认两类都跑（SHAREHOLDER_TOTAL / SHARE_OUT_BONUS），可用逗号分隔指定顺序；" +
            "日线行情不在支持范围（1600 万行、约 5 小时，需单独评估）。" +
            "startDate 是**报告期末**下限（默认 2015-01-01）：tushare 的日期参数语义不一致" +
            "（股东户数的 start_date 指公告日、分红没有区间参数），所以在落库前本地过滤，不用上游参数。" +
            "实测 0.46 秒/单元，11166 个单元 ≈ 1.5 小时、约 100 万行；单股失败不中断整轮，失败单元可用同一个 batchId 重跑补齐。"
    )
    @PostMapping("/sync-stock-all")
    fun syncStockAll(
        @Parameter(
            description = "任务类型，逗号分隔；默认 SHAREHOLDER_TOTAL,SHARE_OUT_BONUS",
            example = "SHAREHOLDER_TOTAL,SHARE_OUT_BONUS"
        )
        @RequestParam("taskTypes", required = false) taskTypes: List<String>?,

        @Parameter(
            description = "断点续跑：传上一轮的 batchId，已 SUCCESS/EMPTY 的单元自动跳过；不传新建一批",
            example = "SHAREHOLDER_TOTAL-20261209-190500-A1B2"
        )
        @RequestParam("batchId", required = false) batchId: String?,

        @Parameter(
            description = "报告期末下限，支持 yyyy-MM-dd 或 yyyyMMdd；不传默认 2015-01-01",
            example = "2015-01-01"
        )
        @RequestParam("startDate", required = false) startDate: String?
    ): StockAllSyncSnapshot = stockAllSyncService.start(taskTypes, batchId, startDate)

    /**
     * 请求停止合计同步。
     *
     * 协作式：当前这只股票的两类数据跑完才退出（最坏多等两次读超时）。
     * 不用 Thread.interrupt() 强杀：RestTemplate 阻塞读不一定响应中断，
     * 强杀更容易留下「库里写了一半、状态显示已停」的不一致。
     */
    @Operation(
        summary = "停止 v2 合计同步",
        operationId = "stopStockAllV2",
        description = "置停止标志后立即返回快照（state=STOPPING）。当前这只股票跑完才退出，之后变回 IDLE。" +
            "已写入的数据保留（幂等 upsert）。未在执行时直接返回 IDLE 快照，不报错"
    )
    @PostMapping("/sync-stock-all/stop")
    fun stopStockAll(): StockAllSyncSnapshot = stockAllSyncService.stop()

    /**
     * 查询合计同步的进度。
     *
     * 只读、无副作用，所以用 GET。start / stop 返回同一个结构，调用方只需一套解析逻辑。
     */
    @Operation(
        summary = "查询 v2 合计同步的进度",
        operationId = "getStockAllStatusV2",
        description = "返回当前进度快照。state=IDLE 且 finishedAt 非空表示上一轮已结束，" +
            "此时各计数保留的是上一轮最终结果（下一次 start 才清零）。" +
            "totalUnits = 股票数 × 任务类型数；resumedUnits 是断点续跑跳过的单元数。" +
            "failures 最多保留 200 条，真实失败数看 failedUnits"
    )
    @GetMapping("/sync-stock-all/status")
    fun getStockAllStatus(): StockAllSyncSnapshot = stockAllSyncService.snapshot()

    /**
     * 增量同步（v2）：按**公告日**从上游补最近的股东户数 / 分红送股。
     *
     * 与上面的合计同步是「日常 / 建库」的分工：
     * - 合计同步循环 5583 只股票、11166 个单元、约 1.5 小时，**只在首次建库或大修时跑**；
     * - 本接口按公告日拉全市场，一天最多 3 次请求（股东户数 1 次 + 分红公告日 / 实施公告日各 1 次），
     *   **每个交易日收盘后跑一次，秒级完成**。
     *
     * 为什么分红要扫两个通道：tushare dividend 里一行是一个进度，
     * 「预案」那行的 ann_date 永远停在预案日，后续推进到「实施」只改 imp_ann_date。
     * 只扫 ann_date 会永久漏掉所有实施数据 —— 而股息率计算恰恰只用「实施」那一行。
     */
    @Operation(
        summary = "增量同步股东户数与分红送股（v2，按公告日，异步）",
        operationId = "syncStockAllIncrementalV2",
        description = "按公告日拉全市场，不再循环股票名单：每个交易日跑一次即可。" +
            "股东户数走 ann_date（单日全市场实测 73 行），分红走 ann_date + imp_ann_date 双通道" +
            "（单日实测 267 行，含预披露/预案/股东大会通过/实施四个进度）。" +
            "最近 lookbackDays 天总是重扫（当天盘后新增的公告，下午再跑一次也能抓到）；" +
            "更早的缺口会自适应往前补，连续 3 天账本都已成功才停，上限 365 天。" +
            "需要先有一次全量基线，否则 400。" +
            "记账粒度是「天 × 维度」，task_key 就是 yyyyMMdd，可用 /sync-ledger 按维度回看。" +
            "一轮通常 3~30 秒，所以不提供停止接口；进度看 /sync-stock-all/incremental/status"
    )
    @PostMapping("/sync-stock-all/incremental")
    fun syncStockAllIncremental(
        @Parameter(
            description = "逻辑任务类型，逗号分隔；默认两类都跑",
            example = "SHAREHOLDER_TOTAL,SHARE_OUT_BONUS"
        )
        @RequestParam("taskTypes", required = false) taskTypes: List<String>?,

        @Parameter(
            description = "基础回看天数（最近 N 天总是重扫），默认 7，范围 1~365",
            example = "7"
        )
        @RequestParam("lookbackDays", required = false) lookbackDays: Int?,

        @Parameter(
            description = "按季度期数表达回看深度（1 期 ≈ 92 天），与 lookbackDays 取较大者；" +
                "365 天上限内约 3 期",
            example = "2"
        )
        @RequestParam("lookbackPeriods", required = false) lookbackPeriods: Int?,

        @Parameter(
            description = "批次 id，仅用于审计；增量续跑不依赖它（跳过逻辑靠账本自动判定）",
            example = "INCREMENTAL-20261210-101500-A1B2"
        )
        @RequestParam("batchId", required = false) batchId: String?
    ): StockIncrementalSnapshot =
        stockIncrementalSyncService.start(taskTypes, lookbackDays, lookbackPeriods, batchId)

    /**
     * 查询增量同步的进度。
     *
     * 只读、无副作用用 GET；与 start 返回同一结构。
     * 增量**刻意没有 stop 端点**：一轮通常 3~30 秒，没人需要中断它；真要中止重启服务即可，
     * 账本按「天 × 维度」记账，重启后再调一次，已成功的天自动跳过。
     */
    @Operation(
        summary = "查询 v2 增量同步的进度",
        operationId = "getStockAllIncrementalStatusV2",
        description = "返回当前进度快照。pendingDates 是待跑天数，extraDays 是因历史缺口被自动补上的天数" +
            "（0 表示只有例行的最近几天重扫）。state 只有 IDLE / RUNNING 两种（增量不提供停止）。" +
            "state=IDLE 且 finishedAt 非空表示上一轮已结束，各计数保留上一轮最终结果（下一次 start 才清零）"
    )
    @GetMapping("/sync-stock-all/incremental/status")
    fun getStockAllIncrementalStatus(): StockIncrementalSnapshot = stockIncrementalSyncService.snapshot()

    /**
     * 查询同步账本（stock_sync_ledger_v2）。
     *
     * 四种同步（关键指标 / 股东户数 / 分红送股 / 每日指标）每执行一次就落一条，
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
