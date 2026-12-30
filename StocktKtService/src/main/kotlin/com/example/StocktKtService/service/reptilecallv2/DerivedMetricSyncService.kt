package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockFinancialIndicatorMapper
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * 衍生指标同步（DERIVED_METRIC 任务）：**只读本地库、不调任何上游**，按报告期重算并写回
 * stock_financial_indicator_v2 的两个衍生列：
 *
 *  - fenhongtotal 现金分红总额（元，税前）= 税前每股派现(cash_div_tax) × 股权登记日前最近交易日总股本(万股) × 10000；
 *  - fenhonglv 分红率（%）= fenhongtotal / 同期利润表（report_type=1）归母净利润 × 100。
 *
 * 口径细节全部收在 [StockFinancialIndicatorMapper.recalculateDividendByEndDate] 的 SQL 里：
 * 只取 div_proc='实施'；无实施分红、纯送转、缺股本、归母净利润 ≤ 0 的对应列置 NULL；
 * UPDATE 覆盖整期所有行（含显式置回 NULL），所以同一期可反复重跑，口径变更后整期刷新即可。
 *
 * 任务体系里一期 = 一条明细（PERIOD:yyyyMMdd），失败只影响该期，重跑粒度就是一期；
 * 纯本地计算，不推进 sync_checkpoint_v2 水位（派生结果永远以最新源表重算为准）。
 */
@Service
class DerivedMetricSyncService(
    private val indicatorMapper: StockFinancialIndicatorMapper,
    transactionManager: PlatformTransactionManager
) {

    private val log = logger()

    /** 本地事务模板：只包「整期重算」这一条 UPDATE，保证同一条明细内原子生效 */
    private val tx = TransactionTemplate(transactionManager)

    /**
     * 重算某一报告期的分红衍生指标。
     *
     * @param period 季度末报告期 YYYYMMDD（03-31 / 06-30 / 09-30 / 12-31），如 20251231
     * @return total = 该期关键指标行数（0 表示无指标行，任务明细记 EMPTY）；
     *         saved = 该期写入分红总额的行数；skipped = 未匹配到分红/缺数据而置 NULL 的行数
     */
    fun syncDividendMetrics(period: String?): SyncResult {
        val startMs = System.currentTimeMillis()
        val endDate = parseQuarterEnd(period)
        val total = indicatorMapper.countByEndDate(endDate)
        if (total == 0L) {
            log.info("衍生指标重算：报告期 {} 无关键指标行，跳过（EMPTY）", endDate)
            return SyncResult(
                total = 0, saved = 0, skipped = 0, batches = 0,
                costMs = System.currentTimeMillis() - startMs
            )
        }
        tx.executeWithoutResult { indicatorMapper.recalculateDividendByEndDate(endDate) }
        val saved = indicatorMapper.countDividendByEndDate(endDate)
        val skipped = (total - saved).coerceAtLeast(0)
        val cost = System.currentTimeMillis() - startMs
        log.info(
            "衍生指标重算完成 end_date={} 指标行数={} 写入分红总额={} 置空={} cost={}ms",
            endDate, total, saved, skipped, cost
        )
        return SyncResult(
            total = total.toInt(),
            saved = saved.toInt(),
            skipped = skipped.toInt(),
            batches = 1,
            costMs = cost
        )
    }

    /** 只接受季度末报告期 YYYYMMDD；非季度末直接 400，避免白算一整期 */
    private fun parseQuarterEnd(raw: String?): LocalDate {
        val text = raw?.trim().orEmpty()
        if (text.length != 8 || !text.all { it.isDigit() }) {
            throw BizException.badRequest("period 格式不正确，请传季度末 YYYYMMDD，例如 20251231")
        }
        val date = try {
            LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE)
        } catch (_: DateTimeParseException) {
            throw BizException.badRequest("period 不是合法日期：$raw（应为 YYYYMMDD，例如 20251231）")
        }
        if (date.monthValue % 3 != 0 || date.dayOfMonth != date.lengthOfMonth()) {
            throw BizException.badRequest("period 必须是季度末报告期（03-31 / 06-30 / 09-30 / 12-31）：$raw")
        }
        return date
    }
}
