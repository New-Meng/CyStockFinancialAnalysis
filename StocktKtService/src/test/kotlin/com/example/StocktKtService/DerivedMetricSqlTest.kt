package com.example.StocktKtService

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.service.reptilecallv2.DerivedMetricSyncService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal

/**
 * 衍生指标（DERIVED_METRIC）真实 SQL 验证：不 mock Mapper，直接对 MySQL 跑
 * [DerivedMetricSyncService.syncDividendMetrics]，核对口径与边界。
 *
 * 测试数据全部挂在 2099 年报告期、IT0000xx.SH 股票上（库里 2099 年无任何数据），
 * 测试类加 @Transactional，用例结束自动回滚，不污染开发库。
 *
 * 口径：
 *  - fenhongtotal = cash_div_tax × 股权登记日前最近交易日 total_share(万股) × 10000（元）；
 *  - fenhonglv = fenhongtotal / 同期利润表(report_type=1) 归母净利润 × 100（%）。
 */
@SpringBootTest(
    properties = [
        "stock.sync.task.interval-seconds=0",
        "stock.sync.task.concurrency=1"
    ]
)
@Transactional
class DerivedMetricSqlTest {

    @Autowired
    lateinit var derivedMetricSyncService: DerivedMetricSyncService

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    private val period = "20991231"
    private val endDate = "2099-12-31"

    @Test
    fun `按报告期重算分红总额与分红率并覆盖各种边界`() {
        // ---- 指标表：本报告期 7 只 + 其它报告期 1 只（不应被本次重算影响） ----
        fun indicator(code: String, periodEnd: String = endDate, fenhongtotal: String? = null, fenhonglv: String? = null) {
            jdbcTemplate.update(
                "INSERT INTO stock_financial_indicator_v2 (ts_code, ann_date, end_date, fenhongtotal, fenhonglv) " +
                    "VALUES (?, ?, ?, ?, ?) " +
                    "ON DUPLICATE KEY UPDATE fenhongtotal = VALUES(fenhongtotal), fenhonglv = VALUES(fenhonglv)",
                code, "2099-10-20", periodEnd, fenhongtotal?.let(::BigDecimal), fenhonglv?.let(::BigDecimal)
            )
        }

        fun bonus(code: String, divProc: String, cashDivTax: String?, recordDate: String?, exDate: String?, periodEnd: String = endDate) {
            jdbcTemplate.update(
                "INSERT INTO stock_share_out_bonus_v2 (ts_code, end_date, ann_date, div_proc, cash_div_tax, record_date, ex_date) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?)",
                code, periodEnd, "2099-04-01", divProc, cashDivTax?.let(::BigDecimal), recordDate, exDate
            )
        }

        fun price(code: String, tradeDate: String, totalShare: String) {
            jdbcTemplate.update(
                "INSERT INTO stock_price_daily_v2 (ts_code, trade_date, close, total_share) VALUES (?, ?, 10, ?)",
                code, tradeDate, BigDecimal(totalShare)
            )
        }

        fun income(code: String, reportType: String, netProfit: String?, periodEnd: String = endDate) {
            jdbcTemplate.update(
                "INSERT INTO stock_income_statement_v2 (ts_code, end_date, report_type, n_income_attr_p) VALUES (?, ?, ?, ?)",
                code, periodEnd, reportType, netProfit?.let(::BigDecimal)
            )
        }

        // A：正常分红。登记日 2099-06-15；行情有 06-14(1000 万股)、06-15(2000 万股)、06-16(3000 万股)
        //    → 取 06-15 的 2000 万股：0.5 × 2000 × 10000 = 10,000,000 元
        //    利润表合并口径归母净利润 40,000,000 → 分红率 25%（单季口径 report_type=2 的 1 亿不应被用到）
        indicator("IT000001.SH")
        bonus("IT000001.SH", "实施", "0.5", "2099-06-15", "2099-06-16")
        price("IT000001.SH", "2099-06-14", "1000")
        price("IT000001.SH", "2099-06-15", "2000")
        price("IT000001.SH", "2099-06-16", "3000")
        income("IT000001.SH", "1", "40000000")
        income("IT000001.SH", "2", "100000000")

        // B：无分红记录，且原来残留了旧衍生值 → 重算后应被显式置回 NULL
        indicator("IT000002.SH", fenhongtotal = "123", fenhonglv = "1")

        // C：纯送转（cash_div_tax 为 NULL）→ 两列 NULL
        indicator("IT000003.SH")
        bonus("IT000003.SH", "实施", null, "2099-06-15", "2099-06-16")
        price("IT000003.SH", "2099-06-15", "2000")
        income("IT000003.SH", "1", "4000")

        // D：实施分红但归母净利润为负 → 分红总额保留，分红率 NULL
        //    1.0 × 500 × 10000 = 5,000,000
        indicator("IT000004.SH")
        bonus("IT000004.SH", "实施", "1.0", "2099-06-15", "2099-06-16")
        price("IT000004.SH", "2099-06-15", "500")
        income("IT000004.SH", "1", "-2000")

        // E：只有分红预案（div_proc≠实施）→ 两列 NULL
        indicator("IT000005.SH")
        bonus("IT000005.SH", "预案", "2.0", "2099-06-15", "2099-06-16")
        price("IT000005.SH", "2099-06-15", "800")

        // F：record_date 为空 → 回退到 ex_date 前一日（2099-06-30）的最近交易日
        //    1.0 × 500 × 10000 = 5,000,000；归母净利润 20,000,000 → 分红率 25%
        indicator("IT000006.SH")
        bonus("IT000006.SH", "实施", "1.0", null, "2099-07-01")
        price("IT000006.SH", "2099-06-29", "400")
        price("IT000006.SH", "2099-06-30", "500")
        income("IT000006.SH", "1", "20000000")

        // G：有实施分红但行情里没有任何股本 → 两列 NULL
        indicator("IT000007.SH")
        bonus("IT000007.SH", "实施", "0.3", "2099-06-15", "2099-06-16")

        // H：其它报告期（2099-09-30）已有衍生值，本次重算 20991231 不应改动它
        indicator("IT000008.SH", periodEnd = "2099-09-30", fenhongtotal = "999", fenhonglv = "9")

        // ---- 执行重算 ----
        val result = derivedMetricSyncService.syncDividendMetrics(period)
        assertEquals(7, result.total)
        assertEquals(3, result.saved) // A / D / F 有分红总额
        assertEquals(4, result.skipped) // B / C / E / G 等置空
        assertEquals(1, result.batches)

        fun fenhong(code: String, periodEnd: String = endDate): Pair<BigDecimal?, BigDecimal?> {
            val row = jdbcTemplate.queryForMap(
                "SELECT fenhongtotal, fenhonglv FROM stock_financial_indicator_v2 WHERE ts_code = ? AND end_date = ?",
                code, periodEnd
            )
            return (row["fenhongtotal"] as BigDecimal?) to (row["fenhonglv"] as BigDecimal?)
        }

        // A：金额与分红率
        val (totalA, ratioA) = fenhong("IT000001.SH")
        assertEquals(0, BigDecimal("10000000").compareTo(totalA))
        assertEquals(0, BigDecimal("25").compareTo(ratioA))

        // B：无分红 → 旧值被清空
        val (totalB, ratioB) = fenhong("IT000002.SH")
        assertNull(totalB)
        assertNull(ratioB)

        // C：纯送转 → 两列 NULL
        val (totalC, ratioC) = fenhong("IT000003.SH")
        assertNull(totalC)
        assertNull(ratioC)

        // D：净利润为负 → 总额保留、分红率 NULL
        val (totalD, ratioD) = fenhong("IT000004.SH")
        assertEquals(0, BigDecimal("5000000").compareTo(totalD))
        assertNull(ratioD)

        // E：预案不算实施 → 两列 NULL
        val (totalE, ratioE) = fenhong("IT000005.SH")
        assertNull(totalE)
        assertNull(ratioE)

        // F：record_date 为空回退 ex_date-1 → 金额与分红率
        val (totalF, ratioF) = fenhong("IT000006.SH")
        assertEquals(0, BigDecimal("5000000").compareTo(totalF))
        assertEquals(0, BigDecimal("25").compareTo(ratioF))

        // G：缺股本 → 两列 NULL
        val (totalG, ratioG) = fenhong("IT000007.SH")
        assertNull(totalG)
        assertNull(ratioG)

        // H：其它报告期不受影响
        val (totalH, ratioH) = fenhong("IT000008.SH", "2099-09-30")
        assertEquals(0, BigDecimal("999").compareTo(totalH))
        assertEquals(0, BigDecimal("9").compareTo(ratioH))
    }

    @Test
    fun `空报告期返回EMPTY且非法报告期直接400`() {
        // 2099-03-31 没有任何指标行 → 全是 0、batches=0（任务侧据此记 EMPTY）
        val empty = derivedMetricSyncService.syncDividendMetrics("20990331")
        assertEquals(0, empty.total)
        assertEquals(0, empty.saved)
        assertEquals(0, empty.skipped)
        assertEquals(0, empty.batches)

        // 非季度末 / 格式非法 / 缺失 → BizException(400)
        listOf("20251230", "20251231X", "abc", "20250230", null).forEach { bad ->
            val ex = assertThrows(BizException::class.java) {
                derivedMetricSyncService.syncDividendMetrics(bad)
            }
            assertTrue(ex.message.orEmpty().isNotEmpty())
        }
    }
}
