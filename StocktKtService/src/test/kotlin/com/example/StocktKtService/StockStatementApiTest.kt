package com.example.StocktKtService

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.nio.charset.StandardCharsets
import java.time.LocalDate

/**
 * 财务三大报表历史查询接口（GET /api/v2/reptile/stock/statements）的接口级验证（真实 MySQL）。
 *
 * 测试隔离：所有测试数据挂在 ts_code = IT900S.SH 下，@BeforeEach / @AfterEach 四张表都清掉。
 *
 * 固定数据集：
 *  - 利润表：2014-12-31（默认区间外）、2015-03-31（默认区间内）、2024-03-31、2025-09-30（report_type 1 与 2 各一条）、
 *           2099-12-31（晚于今天，默认 endDate 应排除）
 *  - 资产负债表：2015-06-30、2024-12-31
 *  - 现金流量表：2025-06-30
 */
@SpringBootTest
@AutoConfigureMockMvc
class StockStatementApiTest {

    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @BeforeEach
    fun insertTestData() {
        deleteTestData()

        jdbcTemplate.update(
            "INSERT INTO stock_code_name_v2 (ts_code, symbol, name, area, industry, fullname, enname, cnspell, " +
                "market, exchange, curr_type, list_status, list_date, is_hs, act_ent_type, created_at, updated_at) " +
                "VALUES ('IT900S.SH', 'IT900S', '测试报表股份', '测试省', '测试行业', '测试报表股份有限公司', 'TEST-STMT', 'cs bb', " +
                "'主板', 'SSE', 'CNY', 'L', '20200101', 'N', '测试性质', '2026-12-01 10:00:00', '2026-12-01 10:00:00')"
        )

        jdbcTemplate.update(
            "INSERT INTO stock_income_statement_v2 (ts_code, ann_date, f_ann_date, end_date, report_type, basic_eps, total_revenue) VALUES " +
                "('IT900S.SH', '2014-04-20', '2014-04-20', '2014-12-31', '1', 9.000000, 999.000000), " +
                "('IT900S.SH', '2015-04-20', '2015-04-20', '2015-03-31', '1', 0.500000, 100.000000), " +
                "('IT900S.SH', '2024-04-20', '2024-04-20', '2024-03-31', '1', 1.500000, 1200.000000), " +
                "('IT900S.SH', '2025-10-25', '2025-10-25', '2025-09-30', '1', 2.500000, 2000.000000), " +
                "('IT900S.SH', '2025-10-25', '2025-10-25', '2025-09-30', '2', 1.250000, 1100.000000), " +
                "('IT900S.SH', NULL, NULL, '2099-12-31', '1', 7.000000, 777.000000)"
        )

        jdbcTemplate.update(
            "INSERT INTO stock_balance_sheet_v2 (ts_code, ann_date, end_date, report_type, total_assets) VALUES " +
                "('IT900S.SH', '2015-08-20', '2015-06-30', '1', 300.000000), " +
                "('IT900S.SH', '2025-03-28', '2024-12-31', '1', 5000.000000)"
        )

        jdbcTemplate.update(
            "INSERT INTO stock_cashflow_statement_v2 (ts_code, ann_date, end_date, report_type, n_cashflow_act) VALUES " +
                "('IT900S.SH', '2025-08-20', '2025-06-30', '1', 800.000000)"
        )
    }

    @AfterEach
    fun deleteTestData() {
        jdbcTemplate.update("DELETE FROM stock_income_statement_v2 WHERE ts_code = 'IT900S.SH'")
        jdbcTemplate.update("DELETE FROM stock_balance_sheet_v2 WHERE ts_code = 'IT900S.SH'")
        jdbcTemplate.update("DELETE FROM stock_cashflow_statement_v2 WHERE ts_code = 'IT900S.SH'")
        jdbcTemplate.update("DELETE FROM stock_code_name_v2 WHERE ts_code = 'IT900S.SH'")
    }

    @Test
    fun `默认区间为20150101至今并按报告期升序返回三张报表`() {
        // 不带后缀、小写：命中 symbol（Service 统一转大写后匹配）
        val res = statements(tsCode = "it900s")
        assertEquals(200, res["code"].asInt())
        val data = res["data"]

        // 基础信息与生效参数回显
        assertEquals("IT900S.SH", data["basic"]["tsCode"].asText())
        assertEquals("测试报表股份", data["basic"]["name"].asText())
        assertEquals("2015-01-01", data["startDate"].asText())
        assertEquals(LocalDate.now().toString(), data["endDate"].asText())

        // 利润表：默认区间排除 2014-12-31 与 2099-12-31；同一报告期 report_type 1/2 都返回，按 end_date、report_type 升序
        val incomes = data["incomeStatements"]
        assertEquals(4, incomes.size())
        assertEquals(
            listOf("2015-03-31", "2024-03-31", "2025-09-30", "2025-09-30"),
            incomes.map { it["end_date"].asText() }
        )
        assertEquals(listOf("1", "1", "1", "2"), incomes.map { it["report_type"].asText() })

        val first = incomes[0]
        assertEquals("IT900S.SH", first["ts_code"].asText())
        assertEquals("2015-04-20", first["ann_date"].asText())
        assertEquals("2015-04-20", first["f_ann_date"].asText())
        assertEquals(0.5, first["basic_eps"].asDouble(), 0.0001)
        assertEquals(100.0, first["total_revenue"].asDouble(), 0.0001)
        // 内部审计列不返回
        assertFalse(first.has("id"))
        assertFalse(first.has("created_at"))
        assertFalse(first.has("updated_at"))

        assertEquals(1.25, incomes[3]["basic_eps"].asDouble(), 0.0001)
        assertEquals(1100.0, incomes[3]["total_revenue"].asDouble(), 0.0001)

        // 资产负债表：按报告期升序
        val balances = data["balanceSheets"]
        assertEquals(2, balances.size())
        assertEquals(listOf("2015-06-30", "2024-12-31"), balances.map { it["end_date"].asText() })
        assertEquals(300.0, balances[0]["total_assets"].asDouble(), 0.0001)
        assertEquals(5000.0, balances[1]["total_assets"].asDouble(), 0.0001)
        assertEquals("2025-03-28", balances[1]["ann_date"].asText())

        // 现金流量表
        val cashflows = data["cashflowStatements"]
        assertEquals(1, cashflows.size())
        assertEquals("2025-06-30", cashflows[0]["end_date"].asText())
        assertEquals(800.0, cashflows[0]["n_cashflow_act"].asDouble(), 0.0001)
        assertFalse(cashflows[0].has("id"))
    }

    @Test
    fun `指定日期区间同时兼容yyyyMMdd与yyyy-MM-dd`() {
        val compact = statements(tsCode = "IT900S.SH", startDate = "20250101", endDate = "20251231")
        assertEquals(200, compact["code"].asInt())
        assertEquals("2025-01-01", compact["data"]["startDate"].asText())
        assertEquals("2025-12-31", compact["data"]["endDate"].asText())
        val incomes = compact["data"]["incomeStatements"]
        assertEquals(2, incomes.size())
        assertEquals(listOf("1", "2"), incomes.map { it["report_type"].asText() })
        assertEquals(0, compact["data"]["balanceSheets"].size())
        assertEquals(1, compact["data"]["cashflowStatements"].size())

        val dashed = statements(tsCode = "IT900S.SH", startDate = "2025-01-01", endDate = "2025-12-31")
        assertEquals(200, dashed["code"].asInt())
        assertEquals(
            compact["data"]["incomeStatements"].toString(),
            dashed["data"]["incomeStatements"].toString()
        )
    }

    @Test
    fun `参数校验返回 400`() {
        // 缺少 tsCode
        assertEquals(400, statements()["code"].asInt())

        // 不存在的股票代码
        assertEquals(400, statements(tsCode = "IT000000")["code"].asInt())

        // 日期格式非法
        assertEquals(400, statements(tsCode = "IT900S.SH", startDate = "2025/01/01")["code"].asInt())
        assertEquals(400, statements(tsCode = "IT900S.SH", endDate = "abc")["code"].asInt())

        // startDate 晚于 endDate
        assertEquals(400, statements(tsCode = "IT900S.SH", startDate = "2025-02-01", endDate = "2025-01-01")["code"].asInt())
    }

    @Test
    fun `Swagger 将报表查询接口归入股票查询分组`() {
        val doc = performJson(get("/v3/api-docs"))
        val op = doc["paths"]["/api/v2/reptile/stock/statements"]["get"]
        assertEquals("股票查询-v2", op["tags"][0].asText())
        assertEquals("getStockStatementsV2", op["operationId"].asText())
    }

    // -------------------------------------------------------------------------
    // helpers
    // -------------------------------------------------------------------------

    private fun statements(tsCode: String? = null, startDate: String? = null, endDate: String? = null): JsonNode {
        val req = get("/api/v2/reptile/stock/statements")
        tsCode?.let { req.param("tsCode", it) }
        startDate?.let { req.param("startDate", it) }
        endDate?.let { req.param("endDate", it) }
        return performJson(req)
    }

    private fun performJson(request: MockHttpServletRequestBuilder): JsonNode {
        val result = mockMvc.perform(request).andExpect(status().isOk).andReturn()
        return objectMapper.readTree(result.response.getContentAsString(StandardCharsets.UTF_8))
    }
}
