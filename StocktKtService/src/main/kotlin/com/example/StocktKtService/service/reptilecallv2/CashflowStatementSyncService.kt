package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.client.reptilecallv2.AkshareClient
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockCashflowStatementEntity
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockCashflowStatementMapper
import org.springframework.stereotype.Service

/**
 * 现金流量表 v2 的同步：拉 tushare cashflow_vip → 原样写入 stock_cashflow_statement_v2。
 *
 * 上游接口只支持按单只股票查询（ts_code 必填），一行 = 一只股票一个报告期的一种报表类型；
 * 报告期/日期区间与 reportType 都是可选过滤条件，不传时 tushare 默认只回 report_type=1（合并报表）。
 *
 * 幂等键 (ts_code, end_date, report_type)，落库是整行 upsert；同一只股票可反复同步。
 *
 * 四个刻意的设计（与其它 v2 同步 service 保持一致）：
 * 1. **ts_code 必填**：上游只开放单股口径，本地先挡 400 省掉一次必然失败的上游调用；
 * 2. **不加 @Transactional**：方法体里有读超时的 HTTP 调用，包事务等于占住连接；
 *    每批 upsert 本身原子且幂等；
 * 3. **不加互斥锁**：不同股票 / 不同参数是不同的查询，并发有意义；重复请求最多多打一次上游；
 * 4. **同一键的重复行去重后计数**：上游对同一 (股票, 报告期, 报表类型) 可能给 update_flag=1 的更新版
 *    与 =0 的原始版两条，这里优先保留 update_flag=1，丢弃条数计入 skipped，不静默吞掉。
 */
@Service("cashflowStatementSyncServiceV2")
class CashflowStatementSyncService(
    private val akshareClient: AkshareClient,
    private val mapper: StockCashflowStatementMapper
) {

    private val log = logger()

    /**
     * 同步现金流量表（v2）。
     *
     * 参数与 Python 侧一致（日期都是 YYYYMMDD，入参 start_date / end_date 是**公告日**区间）：
     * - [tsCode]     ：单只股票（必填，如 600519.SH）
     * - [period]     ：指定单个报告期（如 20260930）
     * - [startDate] / [endDate]：区间过滤
     * - [reportType] ：报表类型 1 合并报表 / 2 单季合并；不传按上游默认（1）
     *
     * @throws BizException 入参不合法（400）、上游不可用（502）
     */
    fun syncCashflowStatement(
        tsCode: String?,
        period: String? = null,
        startDate: String? = null,
        endDate: String? = null,
        reportType: String? = null
    ): SyncResult {
        val code = TsCode.require(tsCode)
            ?: throw BizException.badRequest("tsCode 不能为空：现金流量表接口只支持按单只股票查询，如 600519.SH")
        val reqPeriod = CompactDate.require(period, "period")
        val reqStartDate = CompactDate.require(startDate, "startDate")
        val reqEndDate = CompactDate.require(endDate, "endDate")
        CompactDate.requireAscending(reqStartDate, reqEndDate, "startDate", "endDate")
        val reqReportType = reportType?.trim()?.takeIf { it.isNotEmpty() }
        if (reqReportType != null && reqReportType !in ALLOWED_REPORT_TYPES) {
            throw BizException.badRequest("reportType 只支持 1（合并报表）或 2（单季合并）")
        }

        return fetchAndSave(code, reqPeriod, reqStartDate, reqEndDate, reqReportType)
    }

    /** 实际拉取与落库；入参已由 [syncCashflowStatement] 校验 */
    private fun fetchAndSave(
        code: String,
        reqPeriod: String?,
        reqStartDate: String?,
        reqEndDate: String?,
        reqReportType: String?
    ): SyncResult {
        val started = System.currentTimeMillis()
        val scope = code + " period=" + (reqPeriod ?: "-") + " range=" + (reqStartDate ?: "-") + "~" + (reqEndDate ?: "-") +
            " reportType=" + (reqReportType ?: "-")

        // 1) 拉取：日期与字段原样接收，不做整形
        val data = akshareClient.getCashflowStatement(code, reqPeriod, reqStartDate, reqEndDate, reqReportType)

        // 上游单次上限 10000 行：单股全历史实测一百多行，触顶说明参数异常或数据异常，先留痕
        if (data.truncated == true) {
            log.warn("现金流量表(v2) 上游返回触及单次上限 10000 行，数据可能不完整 scope={}", scope)
        }

        val raw = data.items ?: emptyList()

        // 2) 过滤 + 去重：
        //    · ts_code / end_date 是唯一键组成部分，缺失无法入库（end_date 列 NOT NULL）；
        //    · report_type 缺失落空串（唯一键里的 NULL 不参与去重，会导致重复同步不断插新行）；
        //    · 同一 (股票, 报告期, 报表类型) 有多条时优先保留 update_flag=1，否则退回第一条。
        val rows = raw.mapNotNull { item ->
            val tsCodeValue = item.tsCode?.trim().orEmpty()
            val endDateValue = CompactDate.toLocalDate(item.endDate)
            if (tsCodeValue.isEmpty() || endDateValue == null) return@mapNotNull null
            StockCashflowStatementEntity(
                tsCode = tsCodeValue,
                annDate = CompactDate.toLocalDate(item.annDate),
                fAnnDate = CompactDate.toLocalDate(item.fAnnDate),
                endDate = endDateValue,
                compType = item.compType,
                reportType = item.reportType?.trim().orEmpty(),
                endType = item.endType,
                netProfit = item.netProfit,
                finanExp = item.finanExp,
                cFrSaleSg = item.cFrSaleSg,
                recpTaxRends = item.recpTaxRends,
                nDeposIncrFi = item.nDeposIncrFi,
                nIncrLoansCb = item.nIncrLoansCb,
                nIncBorrOthFi = item.nIncBorrOthFi,
                premFrOrigContr = item.premFrOrigContr,
                nIncrInsuredDep = item.nIncrInsuredDep,
                nReinsurPrem = item.nReinsurPrem,
                nIncrDispTfa = item.nIncrDispTfa,
                ifcCashIncr = item.ifcCashIncr,
                nIncrDispFaas = item.nIncrDispFaas,
                nIncrLoansOthBank = item.nIncrLoansOthBank,
                nCapIncrRepur = item.nCapIncrRepur,
                cFrOthOperateA = item.cFrOthOperateA,
                cInfFrOperateA = item.cInfFrOperateA,
                cPaidGoodsS = item.cPaidGoodsS,
                cPaidToForEmpl = item.cPaidToForEmpl,
                cPaidForTaxes = item.cPaidForTaxes,
                nIncrCltLoanAdv = item.nIncrCltLoanAdv,
                nIncrDepCbob = item.nIncrDepCbob,
                cPayClaimsOrigInco = item.cPayClaimsOrigInco,
                payHandlingChrg = item.payHandlingChrg,
                payCommInsurPlcy = item.payCommInsurPlcy,
                othCashPayOperAct = item.othCashPayOperAct,
                stCashOutAct = item.stCashOutAct,
                nCashflowAct = item.nCashflowAct,
                othRecpRalInvAct = item.othRecpRalInvAct,
                cDispWithdrwlInvest = item.cDispWithdrwlInvest,
                cRecpReturnInvest = item.cRecpReturnInvest,
                nRecpDispFiolta = item.nRecpDispFiolta,
                nRecpDispSobu = item.nRecpDispSobu,
                stotInflowsInvAct = item.stotInflowsInvAct,
                cPayAcqConstFiolta = item.cPayAcqConstFiolta,
                cPaidInvest = item.cPaidInvest,
                nDispSubsOthBiz = item.nDispSubsOthBiz,
                othPayRalInvAct = item.othPayRalInvAct,
                nIncrPledgeLoan = item.nIncrPledgeLoan,
                stotOutInvAct = item.stotOutInvAct,
                nCashflowInvAct = item.nCashflowInvAct,
                cRecpBorrow = item.cRecpBorrow,
                procIssueBonds = item.procIssueBonds,
                othCashRecpRalFncAct = item.othCashRecpRalFncAct,
                stotCashInFncAct = item.stotCashInFncAct,
                freeCashflow = item.freeCashflow,
                cPrepayAmtBorr = item.cPrepayAmtBorr,
                cPayDistDpcpIntExp = item.cPayDistDpcpIntExp,
                inclDvdProfitPaidScMs = item.inclDvdProfitPaidScMs,
                othCashpayRalFncAct = item.othCashpayRalFncAct,
                stotCashoutFncAct = item.stotCashoutFncAct,
                nCashFlowsFncAct = item.nCashFlowsFncAct,
                effFxFluCash = item.effFxFluCash,
                nIncrCashCashEqu = item.nIncrCashCashEqu,
                cCashEquBegPeriod = item.cCashEquBegPeriod,
                cCashEquEndPeriod = item.cCashEquEndPeriod,
                cRecpCapContrib = item.cRecpCapContrib,
                inclCashRecSaims = item.inclCashRecSaims,
                unconInvestLoss = item.unconInvestLoss,
                provDeprAssets = item.provDeprAssets,
                deprFaCogaDpba = item.deprFaCogaDpba,
                amortIntangAssets = item.amortIntangAssets,
                ltAmortDeferredExp = item.ltAmortDeferredExp,
                decrDeferredExp = item.decrDeferredExp,
                incrAccExp = item.incrAccExp,
                lossDispFiolta = item.lossDispFiolta,
                lossScrFa = item.lossScrFa,
                lossFvChg = item.lossFvChg,
                investLoss = item.investLoss,
                decrDefIncTaxAssets = item.decrDefIncTaxAssets,
                incrDefIncTaxLiab = item.incrDefIncTaxLiab,
                decrInventories = item.decrInventories,
                decrOperPayable = item.decrOperPayable,
                incrOperPayable = item.incrOperPayable,
                others = item.others,
                imNetCashflowOperAct = item.imNetCashflowOperAct,
                convDebtIntoCap = item.convDebtIntoCap,
                convCopbondsDueWithin1y = item.convCopbondsDueWithin1y,
                faFncLeases = item.faFncLeases,
                imNIncrCashEqu = item.imNIncrCashEqu,
                netDismCapitalAdd = item.netDismCapitalAdd,
                netCashReceSec = item.netCashReceSec,
                creditImpaLoss = item.creditImpaLoss,
                useRightAssetDep = item.useRightAssetDep,
                othLossAsset = item.othLossAsset,
                endBalCash = item.endBalCash,
                begBalCash = item.begBalCash,
                endBalCashEqu = item.endBalCashEqu,
                begBalCashEqu = item.begBalCashEqu,
                updateFlag = item.updateFlag,
            )
        }.groupBy { Triple(it.tsCode, it.endDate, it.reportType) }
            .map { (_, sameKey) -> sameKey.firstOrNull { it.updateFlag == "1" } ?: sameKey.first() }

        log.info(
            "现金流量表(v2)整形完成 scope={} raw={} 可入库={} 跳过={}",
            scope, raw.size, rows.size, raw.size - rows.size
        )

        // 3) 空数据保护：上游抽风返回空时直接返回，绝不往下走
        if (rows.isEmpty()) {
            val cost = System.currentTimeMillis() - started
            log.warn("现金流量表(v2) 无可落库数据 scope={} raw={} cost={}ms", scope, raw.size, cost)
            return SyncResult(total = raw.size, saved = 0, skipped = raw.size, batches = 0, costMs = cost)
        }

        // 4) 分批落库：500 条一批（宽表列多，单批约 200KB，远低于 max_allowed_packet）
        val batches = rows.chunked(UPSERT_BATCH_SIZE)
        var affected = 0
        batches.forEachIndexed { idx, batch ->
            affected += mapper.upsertBatch(batch)
            log.info("现金流量表(v2)落库批次 {}/{} size={}", idx + 1, batches.size, batch.size)
        }

        val cost = System.currentTimeMillis() - started
        log.info(
            "现金流量表(v2)落库完成 scope={} total={} saved={} skipped={} batches={} affected={} table_rows={} cost={}ms",
            scope, raw.size, rows.size, raw.size - rows.size, batches.size, affected, mapper.countAll(), cost
        )
        return SyncResult(
            total = raw.size,
            saved = rows.size,
            skipped = raw.size - rows.size,
            batches = batches.size,
            costMs = cost
        )
    }

    private companion object {
        /** 单批写入条数，配合 JDBC 的 rewriteBatchedStatements=true 生效 */
        const val UPSERT_BATCH_SIZE = 500

        /** 上游只接受这两种报表类型 */
        val ALLOWED_REPORT_TYPES = setOf("1", "2")
    }
}
