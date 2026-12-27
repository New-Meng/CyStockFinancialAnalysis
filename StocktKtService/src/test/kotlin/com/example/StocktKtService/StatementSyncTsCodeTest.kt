package com.example.StocktKtService

import com.example.StocktKtService.client.reptilecallv2.AkshareClient
import com.example.StocktKtService.model.reptilecallv2.AkshareBalanceSheetData
import com.example.StocktKtService.model.reptilecallv2.AkshareBalanceSheetItem
import com.example.StocktKtService.model.reptilecallv2.AkshareCashflowStatementData
import com.example.StocktKtService.model.reptilecallv2.AkshareCashflowStatementItem
import com.example.StocktKtService.model.reptilecallv2.AkshareIncomeStatementData
import com.example.StocktKtService.model.reptilecallv2.AkshareIncomeStatementItem
import com.example.StocktKtService.service.reptilecallv2.BalanceSheetSyncService
import com.example.StocktKtService.service.reptilecallv2.CashflowStatementSyncService
import com.example.StocktKtService.service.reptilecallv2.IncomeStatementSyncService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.jdbc.core.JdbcTemplate
import java.math.BigDecimal

/**
 * 三大报表同步服务落库 ts_code 的回归测试。
 *
 * 曾经的缺陷：三个 SyncService 构造 Entity 时漏写 tsCode = tsCodeValue，Entity 默认值为 ""，
 * 导致所有行按 (ts_code='', end_date, report_type) 写入，不同股票互相覆盖。
 *
 * 这里用 @MockBean 替换 v2 AkshareClient（不打真实上游），Mapper / MySQL 用真实的，
 * 验证三张表实际写入的 ts_code 都等于入参股票代码。
 */
@SpringBootTest
class StatementSyncTsCodeTest {

    @Autowired
    lateinit var incomeStatementSyncService: IncomeStatementSyncService

    @Autowired
    lateinit var balanceSheetSyncService: BalanceSheetSyncService

    @Autowired
    lateinit var cashflowStatementSyncService: CashflowStatementSyncService

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @MockBean
    lateinit var akshareClientV2: AkshareClient

    @BeforeEach
    @AfterEach
    fun cleanup() {
        jdbcTemplate.update("DELETE FROM stock_income_statement_v2 WHERE ts_code = '609999.SH'")
        jdbcTemplate.update("DELETE FROM stock_balance_sheet_v2 WHERE ts_code = '609999.SH'")
        jdbcTemplate.update("DELETE FROM stock_cashflow_statement_v2 WHERE ts_code = '609999.SH'")
    }

    @Test
    fun `三张报表同步入库时保留ts_code`() {
        val code = "609999.SH"

        Mockito.`when`(akshareClientV2.getIncomeStatement(code, null, null, null, null)).thenReturn(
            AkshareIncomeStatementData(
                items = listOf(
                    AkshareIncomeStatementItem(
                        tsCode = code,
                        annDate = "20250425",
                        endDate = "20241231",
                        reportType = "1",
                        basicEps = BigDecimal("2.500000")
                    )
                ),
                total = 1,
                truncated = false
            )
        )
        Mockito.`when`(akshareClientV2.getBalanceSheet(code, null, null, null, null)).thenReturn(
            AkshareBalanceSheetData(
                items = listOf(
                    AkshareBalanceSheetItem(
                        tsCode = code,
                        annDate = "20250425",
                        endDate = "20241231",
                        reportType = "1",
                        totalAssets = BigDecimal("5000.000000")
                    )
                ),
                total = 1,
                truncated = false
            )
        )
        Mockito.`when`(akshareClientV2.getCashflowStatement(code, null, null, null, null)).thenReturn(
            AkshareCashflowStatementData(
                items = listOf(
                    AkshareCashflowStatementItem(
                        tsCode = code,
                        annDate = "20250425",
                        endDate = "20241231",
                        reportType = "1",
                        nCashflowAct = BigDecimal("800.000000")
                    )
                ),
                total = 1,
                truncated = false
            )
        )

        val income = incomeStatementSyncService.syncIncomeStatement(code)
        val balance = balanceSheetSyncService.syncBalanceSheet(code)
        val cashflow = cashflowStatementSyncService.syncCashflowStatement(code)
        assertEquals(1, income.saved)
        assertEquals(1, balance.saved)
        assertEquals(1, cashflow.saved)

        // 落库行必须带请求的 ts_code，并且能用该代码查出来（空串则这里直接抛 EmptyResultDataAccessException）
        assertEquals(
            "609999.SH",
            jdbcTemplate.queryForObject(
                "SELECT ts_code FROM stock_income_statement_v2 WHERE ts_code = ? AND end_date = '2024-12-31' AND report_type = '1'",
                String::class.java, code
            )
        )
        assertEquals(
            "609999.SH",
            jdbcTemplate.queryForObject(
                "SELECT ts_code FROM stock_balance_sheet_v2 WHERE ts_code = ? AND end_date = '2024-12-31' AND report_type = '1'",
                String::class.java, code
            )
        )
        assertEquals(
            "609999.SH",
            jdbcTemplate.queryForObject(
                "SELECT ts_code FROM stock_cashflow_statement_v2 WHERE ts_code = ? AND end_date = '2024-12-31' AND report_type = '1'",
                String::class.java, code
            )
        )
        // 不能落到空串键上
        assertEquals(
            0,
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM stock_income_statement_v2 WHERE ts_code = '' AND end_date = '2024-12-31'",
                Int::class.java
            )
        )
    }
}
