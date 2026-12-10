package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.client.reptilecallv2.AkshareClient
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.model.reptilecallv2.SyncLedgerTaskType
import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockFinancialIndicatorEntity
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockFinancialIndicatorMapper
import org.springframework.stereotype.Service
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 财务关键指标 v2 的同步：拉 tushare fina_indicator_vip → 原样写入 stock_financial_indicator_v2。
 *
 * 上游是**按期限拉全市场**（一个报告期返回约 7000 行 / 5800 只股票），没有股票代码入参，
 * 所以一次同步是一批股票而不是一只。
 *
 * 与 v1 的 StockDataSyncService.syncStockIndicator 并存，互不影响：
 *   · v1 走东财长表（报告期 × 指标），落库要按 metric_name 展开；
 *   · v2 走 tushare 宽表（一行 = 一只股票的一个报告期），落库是一期一行的整行 upsert。
 * 两种表形态的转换逻辑没有任何可复用的部分，所以单开一个 service 而不是塞进 v1。
 *
 * 「原样」的唯一例外是 end_date：它是唯一键的一部分，必须能解析成日期，
 * 解析不了的行（空值 / 非 YYYYMMDD）直接跳过并计入 skipped，不会静默吞掉。
 * ann_date 解析失败只置 null，不跳过整行 —— 公告日期缺失不影响这一期指标的价值。
 *
 * 不加 @Transactional：方法体里有读超时 20s 的 HTTP 调用，包事务等于占住一个 Hikari 连接
 * 最长 20 秒（池子只有 10 个）。每批 upsert 是单条 multi-values INSERT，本身原子且幂等可重跑。
 *
 * bean 名显式写成 stockIndicatorSyncServiceV2：与 v1 的 service 不冲突，
 * 但 v2 后续可能再加同类 service，显式命名省得以后排查 bean 名。
 */
@Service("stockIndicatorSyncServiceV2")
class StockIndicatorSyncService(
    private val akshareClient: AkshareClient,
    private val mapper: StockFinancialIndicatorMapper,
    private val ledger: SyncLedgerService
) {

    private val log = logger()

    /**
     * 单机互斥标记：一次同步是一个期限的全市场数据（约 7000 行 / 16MB），
     * 重复触发只会放大上游压力，并让两个事务批次交替写同一批主键。
     *
     * 由两条链路共享：单期接口（自己在方法入口抢放）和全量循环
     * （StockIndicatorFullSyncService 在整轮开始前抢、整轮结束后放）。
     * 共享而不是各用一把，是为了让「全量在跑时手工补一期」直接被 409 挡住——
     * 两条链路会打同一个上游接口、upsert 同一批主键。
     *
     * 刻意用**独立**的标记而不是复用 v1 的：v1 与 v2 是两张表、两个上游接口，
     * 同时跑互不干扰。仅对单实例有效，多实例部署要换分布式锁。
     */
    private val syncing = AtomicBoolean(false)

    /**
     * 同步某个期限的全市场财务关键指标（v2）—— 单期接口的入口，**带互斥锁**。
     *
     * tushare 这个接口是「一个期限 × 全市场」，没有股票代码入参，
     * 三个期限条件至少传一个；跨多期会触发上游 12000 行截断，故同步场景建议只传 period。
     *
     * @param period    指定报告期 YYYYMMDD，如 20250930（推荐）
     * @param startDate 报告期起 YYYYMMDD
     * @param endDate   报告期止 YYYYMMDD
     * @param annDate   公告日期 YYYYMMDD
     */
    fun syncStockIndicator(
        period: String? = null,
        startDate: String? = null,
        endDate: String? = null,
        annDate: String? = null,
        tsCode: String? = null
    ): SyncResult {
        val reqPeriod = requireCompactDate(period, "period")
        val reqStartDate = requireCompactDate(startDate, "startDate")
        val reqEndDate = requireCompactDate(endDate, "endDate")
        val reqAnnDate = requireCompactDate(annDate, "annDate")
        // 校验在这里再做一次（controller 也校过）：本方法也被 service 内部直调，
        // 不能假设调用方一定走过 HTTP 层的那道校验
        val reqTsCode = TsCode.require(tsCode)

        // 两种口径：
        // · 不传 tsCode —— 「一个期限 × 全市场」，必须给期限条件，否则会拉回一大段历史被 12000 行截断；
        // · 传 tsCode —— 只拉这一只股票，可以不带任何期限条件（实测全历史 197 行 / 104 期）。
        if (reqTsCode == null && listOfNotNull(reqPeriod, reqStartDate, reqEndDate, reqAnnDate).isEmpty()) {
            throw BizException.badRequest(
                "至少需要一个期限条件：period（推荐，如 20250930），或 annDate，或 startDate + endDate；" +
                    "或者传 tsCode 只同步单只股票（如 600519.SH）"
            )
        }

        // YYYYMMDD 是定长纯数字，字典序即时间序，直接比字符串即可，不用先转 LocalDate
        if (reqStartDate != null && reqEndDate != null && reqStartDate > reqEndDate) {
            throw BizException.badRequest("startDate 不能晚于 endDate")
        }

        if (!tryAcquire()) {
            throw BizException.conflict("关键指标(v2)同步正在执行中（可能是一次全量同步），请稍后再试")
        }
        try {
            // 记账 + 502 重试一次都在这层：单期接口与全量循环共用同一套语义。
            // 单股走独立维度（task_key = tsCode[|期号]），不与「一期全市场」混在同一个 task_type 里，
            // 否则增量水位查询「这一期全市场跑过没有」会命中单股的记录。
            val taskType = if (reqTsCode != null) SyncLedgerTaskType.INDICATOR_STOCK else SyncLedgerTaskType.INDICATOR
            val taskKey = if (reqTsCode != null) {
                SyncLedgerService.keyOf(reqTsCode, reqPeriod, reqStartDate, reqEndDate, reqAnnDate)
            } else {
                reqPeriod ?: SyncLedgerService.keyOf(reqStartDate, reqEndDate, reqAnnDate)
            }
            return ledger.record(taskType = taskType, batchId = null, taskKey = taskKey) {
                fetchAndSave(reqPeriod, reqStartDate, reqEndDate, reqAnnDate, reqTsCode)
            }
        } finally {
            release()
        }
    }

    /**
     * 单期同步，**无锁**：只给「全量逐期循环」用。
     *
     * 全量编排（StockIndicatorFullSyncService）在整轮开始前一次性 [tryAcquire]，
     * 然后每期调这个方法；若这里再抢一次锁，会自己把自己 409 掉。
     * 锁的持有者永远是外层，和 v1 的 StockFullSyncGuard.runAsOwner 是同一个思路。
     *
     * 记账在这一层做（而不是由编排层统一记）：这样「一期」就是账本里的一行，
     * 上一轮哪几期失败了可以直接 SELECT 出来补，不用翻日志。
     *
     * @param period  报告期 YYYYMMDD，如 20250930
     * @param batchId 全量编排传入的批次 id；单次调用传 null，由账本服务自生成
     */
    fun doSyncPeriod(period: String, batchId: String? = null): SyncResult {
        val reqPeriod = requireCompactDate(period, "period")
            ?: throw BizException.badRequest("period 不能为空，格式 YYYYMMDD，例如 20250930")
        return ledger.record(
            taskType = SyncLedgerTaskType.INDICATOR,
            batchId = batchId,
            taskKey = reqPeriod
        ) {
            fetchAndSave(reqPeriod, null, null, null)
        }
    }

    /**
     * 占用「关键指标(v2)同步」这把单实例锁。
     *
     * 全量编排要跨线程、跨多期持有它，所以用 AtomicBoolean 而不是 synchronized：
     * 抢锁的线程和放锁的线程不是同一个（HTTP 线程 submit、线程池线程跑完 release）。
     *
     * @return true = 抢到了；false = 已有同步在执行
     */
    fun tryAcquire(): Boolean = syncing.compareAndSet(false, true)

    /** 释放 [tryAcquire] 拿到的锁；未持有时调用是无害的（幂等） */
    fun release() {
        syncing.set(false)
    }

    /**
     * 拉一批 → 整形 → 落库。所有实际动作都在这里，调用方负责入参校验和加锁。
     *
     * @param reqTsCode 非空表示「单股口径」：只拉这一只股票，期限条件可全部为 null。
     *                  落库走同一张表、同一段 SQL —— 单股返回的字段集与全市场一致（都是 tushare 默认列），
     *                  不存在「单股写不全」的问题。
     */
    private fun fetchAndSave(
        reqPeriod: String?,
        reqStartDate: String?,
        reqEndDate: String?,
        reqAnnDate: String?,
        reqTsCode: String? = null
    ): SyncResult {
        val start = System.currentTimeMillis()
        // 日志里的「范围」标签：单股优先显示股票代码，其余按「期号 / 区间」退化
        val scope = reqTsCode ?: reqPeriod ?: "$reqStartDate~$reqEndDate"

        // 1) 拉取：日期与字段原样接收，不做整形
        val data = akshareClient.getStockIndicator(reqPeriod, reqStartDate, reqEndDate, reqAnnDate, reqTsCode)
        val raw = data.items ?: emptyList()

        // 触顶说明上游可能截断了数据（跨多期查询时尤甚），落库前先留个明确痕迹
        if (data.truncated == true) {
            log.warn(
                "上游返回触及单次上限 12000 行，数据可能不完整 scope={} 请改成按单期同步",
                scope
            )
        }

        // 2) 过滤 + 去重：
        //    · ts_code / end_date 是唯一键的两半，任一缺失都无法入库；
        //    · 上游对同一 (股票, 报告期) 会返回**两条**：update_flag=1 的更新版和 =0 的原始版
        //      （实测 93 组，值完全相同）。一期一行只能留一条，这里显式优先 update_flag=1，
        //      不依赖上游的返回顺序；两条都不是 1 时退回第一条。
        //    · 去重键必须是 (tsCode, endDate)：全市场一次返回数千只股票，
        //      只按 endDate 分组会把所有股票压成同一期的一条。
        //    被丢掉的重复记录计入 skipped，不会静默吞掉。
        val rows = raw.mapNotNull { item ->
            val tsCodeValue = item.tsCode?.trim().orEmpty()
            val endDateValue = item.endDate.toCompactDateOrNull()
            if (tsCodeValue.isEmpty() || endDateValue == null) return@mapNotNull null
            StockFinancialIndicatorEntity(
                tsCode = tsCodeValue,
                annDate = item.annDate.toCompactDateOrNull(),
                endDate = endDateValue,
                eps = item.eps,
                dtEps = item.dtEps,
                totalRevenuePs = item.totalRevenuePs,
                revenuePs = item.revenuePs,
                capitalResePs = item.capitalResePs,
                surplusResePs = item.surplusResePs,
                undistProfitPs = item.undistProfitPs,
                bps = item.bps,
                ocfps = item.ocfps,
                retainedps = item.retainedps,
                cfps = item.cfps,
                ebitPs = item.ebitPs,
                fcffPs = item.fcffPs,
                fcfePs = item.fcfePs,
                diluted2Eps = item.diluted2Eps,
                extraItem = item.extraItem,
                profitDedt = item.profitDedt,
                grossMargin = item.grossMargin,
                currentRatio = item.currentRatio,
                quickRatio = item.quickRatio,
                cashRatio = item.cashRatio,
                netdebt = item.netdebt,
                interestdebt = item.interestdebt,
                currentExint = item.currentExint,
                noncurrentExint = item.noncurrentExint,
                tangibleAsset = item.tangibleAsset,
                workingCapital = item.workingCapital,
                networkingCapital = item.networkingCapital,
                investCapital = item.investCapital,
                retainedEarnings = item.retainedEarnings,
                debtToAssets = item.debtToAssets,
                assetsToEqt = item.assetsToEqt,
                dpAssetsToEqt = item.dpAssetsToEqt,
                currentdebtToDebt = item.currentdebtToDebt,
                longdebToDebt = item.longdebToDebt,
                debtToEqt = item.debtToEqt,
                eqtToDebt = item.eqtToDebt,
                eqtToInterestdebt = item.eqtToInterestdebt,
                eqtToTalcapital = item.eqtToTalcapital,
                intToTalcap = item.intToTalcap,
                tangibleassetToDebt = item.tangibleassetToDebt,
                tangassetToIntdebt = item.tangassetToIntdebt,
                tangibleassetToNetdebt = item.tangibleassetToNetdebt,
                tbassetsToTotalassets = item.tbassetsToTotalassets,
                ocfToDebt = item.ocfToDebt,
                ocfToShortdebt = item.ocfToShortdebt,
                ocfToInterestdebt = item.ocfToInterestdebt,
                ocfToNetdebt = item.ocfToNetdebt,
                ebitToInterest = item.ebitToInterest,
                longdebtToWorkingcapital = item.longdebtToWorkingcapital,
                ebitdaToDebt = item.ebitdaToDebt,
                cashToLiqdebt = item.cashToLiqdebt,
                cashToLiqdebtWithinterest = item.cashToLiqdebtWithinterest,
                opToLiqdebt = item.opToLiqdebt,
                opToDebt = item.opToDebt,
                invTurn = item.invTurn,
                invturnDays = item.invturnDays,
                arTurn = item.arTurn,
                arturnDays = item.arturnDays,
                caTurn = item.caTurn,
                faTurn = item.faTurn,
                totalFaTrun = item.totalFaTrun,
                assetsTurn = item.assetsTurn,
                turnDays = item.turnDays,
                opIncome = item.opIncome,
                valuechangeIncome = item.valuechangeIncome,
                interstIncome = item.interstIncome,
                daa = item.daa,
                ebit = item.ebit,
                ebitda = item.ebitda,
                fcff = item.fcff,
                fcfe = item.fcfe,
                fixedAssets = item.fixedAssets,
                rdExp = item.rdExp,
                netprofitMargin = item.netprofitMargin,
                grossprofitMargin = item.grossprofitMargin,
                cogsOfSales = item.cogsOfSales,
                expenseOfSales = item.expenseOfSales,
                profitToGr = item.profitToGr,
                saleexpToGr = item.saleexpToGr,
                adminexpOfGr = item.adminexpOfGr,
                finaexpOfGr = item.finaexpOfGr,
                impaiTtm = item.impaiTtm,
                gcOfGr = item.gcOfGr,
                opOfGr = item.opOfGr,
                ebitOfGr = item.ebitOfGr,
                profitToOp = item.profitToOp,
                profitPrefinExp = item.profitPrefinExp,
                nonOpProfit = item.nonOpProfit,
                opToEbt = item.opToEbt,
                nopToEbt = item.nopToEbt,
                ocfToProfit = item.ocfToProfit,
                opincomeOfEbt = item.opincomeOfEbt,
                investincomeOfEbt = item.investincomeOfEbt,
                nOpProfitOfEbt = item.nOpProfitOfEbt,
                taxToEbt = item.taxToEbt,
                dtprofitToProfit = item.dtprofitToProfit,
                salescashToOr = item.salescashToOr,
                ocfToOr = item.ocfToOr,
                ocfToOpincome = item.ocfToOpincome,
                capitalizedToDa = item.capitalizedToDa,
                roe = item.roe,
                roeWaa = item.roeWaa,
                roeDt = item.roeDt,
                roa = item.roa,
                npta = item.npta,
                roic = item.roic,
                roeYearly = item.roeYearly,
                roa2Yearly = item.roa2Yearly,
                roaYearly = item.roaYearly,
                roaDp = item.roaDp,
                roicYearly = item.roicYearly,
                roeAvg = item.roeAvg,
                caToAssets = item.caToAssets,
                ncaToAssets = item.ncaToAssets,
                qOpincome = item.qOpincome,
                qInvestincome = item.qInvestincome,
                qDtprofit = item.qDtprofit,
                qEps = item.qEps,
                qNetprofitMargin = item.qNetprofitMargin,
                qGsprofitMargin = item.qGsprofitMargin,
                qExpToSales = item.qExpToSales,
                qProfitToGr = item.qProfitToGr,
                qSaleexpToGr = item.qSaleexpToGr,
                qAdminexpToGr = item.qAdminexpToGr,
                qFinaexpToGr = item.qFinaexpToGr,
                qImpairToGrTtm = item.qImpairToGrTtm,
                qGcToGr = item.qGcToGr,
                qOpToGr = item.qOpToGr,
                qRoe = item.qRoe,
                qDtRoe = item.qDtRoe,
                qNpta = item.qNpta,
                qOpincomeToEbt = item.qOpincomeToEbt,
                qInvestincomeToEbt = item.qInvestincomeToEbt,
                qDtprofitToProfit = item.qDtprofitToProfit,
                qSalescashToOr = item.qSalescashToOr,
                qOcfToSales = item.qOcfToSales,
                qOcfToOr = item.qOcfToOr,
                basicEpsYoy = item.basicEpsYoy,
                dtEpsYoy = item.dtEpsYoy,
                cfpsYoy = item.cfpsYoy,
                opYoy = item.opYoy,
                ebtYoy = item.ebtYoy,
                netprofitYoy = item.netprofitYoy,
                dtNetprofitYoy = item.dtNetprofitYoy,
                ocfYoy = item.ocfYoy,
                roeYoy = item.roeYoy,
                bpsYoy = item.bpsYoy,
                assetsYoy = item.assetsYoy,
                eqtYoy = item.eqtYoy,
                trYoy = item.trYoy,
                orYoy = item.orYoy,
                equityYoy = item.equityYoy,
                qGrYoy = item.qGrYoy,
                qGrQoq = item.qGrQoq,
                qSalesYoy = item.qSalesYoy,
                qSalesQoq = item.qSalesQoq,
                qOpYoy = item.qOpYoy,
                qOpQoq = item.qOpQoq,
                qProfitYoy = item.qProfitYoy,
                qProfitQoq = item.qProfitQoq,
                qNetprofitYoy = item.qNetprofitYoy,
                qNetprofitQoq = item.qNetprofitQoq,
                updateFlag = item.updateFlag,
            )
        }.groupBy { it.tsCode to it.endDate }
            .map { (_, samePeriod) -> samePeriod.firstOrNull { it.updateFlag == "1" } ?: samePeriod.first() }

        val stockCount = rows.mapTo(HashSet()) { it.tsCode }.size
        log.info(
            "关键指标(v2)整形完成 scope={} raw={} 可入库={} 跳过={} 股票数={}",
            scope,
            raw.size, rows.size, raw.size - rows.size, stockCount
        )

        // 3) 空数据保护：上游抽风返回空时直接返回，绝不往下走
        if (rows.isEmpty()) {
            log.warn("上游返回空关键指标(v2)，跳过落库 scope={} raw={}", scope, raw.size)
            return SyncResult(
                total = raw.size,
                saved = 0,
                skipped = raw.size,
                batches = 0,
                costMs = System.currentTimeMillis() - start
            )
        }

        // 4) 分批落库：500 期一批。单期 167 列，500 条约 200KB，远低于 max_allowed_packet；
        //    全市场一期约 7000 行，约 14 批写完。
        val batches = rows.chunked(UPSERT_BATCH_SIZE)
        var affected = 0
        batches.forEachIndexed { idx, batch ->
            affected += mapper.upsertBatch(batch)
            log.info("关键指标(v2)落库批次 {}/{} size={}", idx + 1, batches.size, batch.size)
        }

        val cost = System.currentTimeMillis() - start
        // affected 只适合放日志：MySQL 对 ON DUPLICATE KEY UPDATE 的计数是
        // 新增 1 / 更新 2 / 值未变 0，不能当「写入条数」用。
        log.info(
            "关键指标(v2)落库完成 scope={} total={} saved={} skipped={} 股票数={} batches={} affected={} table_rows={} cost={}ms",
            scope, raw.size, rows.size, raw.size - rows.size,
            stockCount, batches.size, affected, mapper.countAll(), cost
        )
        return SyncResult(
            total = raw.size,
            saved = rows.size,
            skipped = raw.size - rows.size,
            batches = batches.size,
            costMs = cost
        )
    }

    /**
     * 可选日期参数校验：空串视为不传；非 8 位纯数字直接 400。
     *
     * 上游要求 YYYYMMDD，这里先挡一次，省掉一次必然失败的上游调用
     * （一次上游调用等于一次真实爬虫请求，成本不低）。
     */
    private fun requireCompactDate(value: String?, label: String): String? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (text.length != 8 || !text.all { it.isDigit() }) {
            throw BizException.badRequest("$label 格式不正确，请传 YYYYMMDD，例如 20250930")
        }
        return text
    }

    /**
     * tushare 的 "YYYYMMDD" → LocalDate，解析不了返回 null。
     *
     * 不用 v1 的 toLocalDateOrNull：那个只认 ISO 格式（2025-09-30），
     * 遇到 20250930 会直接返回 null，等于把 v2 的每一行都跳过。
     */
    private fun String?.toCompactDateOrNull(): LocalDate? {
        val text = this?.trim().orEmpty()
        if (text.length != 8 || !text.all { it.isDigit() }) return null
        return try {
            LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    private companion object {
        /** 单批写入条数，配合 JDBC 的 rewriteBatchedStatements=true 生效 */
        const val UPSERT_BATCH_SIZE = 500
    }
}
