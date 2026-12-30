package com.example.StocktKtService

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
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

/**
 * 股票图表聚合接口（GET /api/v2/reptile/stock/chart）的接口级验证（真实 MySQL）。
 *
 * 测试隔离：所有测试数据挂在 ts_code = IT900C.SH 下，@BeforeEach / @AfterEach 四张表都清掉，
 * 不受开发库已有数据干扰。
 *
 * 固定数据集（区间 2024-12-01 ~ 2025-01-31）：
 *  - 交易日：2024-12-30、2024-12-31、2025-01-02、2025-01-03、2025-01-06（中间的 01-04/01-05 是周末）
 *  - 分红：实施(除权日 2025-01-05 周日 → 向下取整 01-03)、实施(无除权日回退登记日 2025-01-02)、
 *          实施(除权日 2025-02-10 区间外)、预案(应被排除)
 *  - 股东户数：end 2025-01-03 ann 2025-01-04(周六)；end 2025-01-05 ann 为空
 *  - 关键指标：end 2024-12-31 ann 2025-01-05(周日)；end 2025-01-05 ann 为空
 */
@SpringBootTest
@AutoConfigureMockMvc
class StockChartApiTest {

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
                "VALUES ('IT900C.SH', 'IT900C', '测试图表股份', '测试省', '测试行业', '测试图表股份有限公司', 'TEST-CHART', 'cs tb', " +
                "'主板', 'SSE', 'CNY', 'L', '20200101', 'N', '测试性质', '2026-12-01 10:00:00', '2026-12-01 10:00:00')"
        )

        // 每日指标（基准序列）：第二日带 pe_ttm / 其它指标，并留一条区间外数据验证过滤
        jdbcTemplate.update(
            "INSERT INTO stock_price_daily_v2 (ts_code, trade_date, `close`, turnover_rate, turnover_rate_f, volume_ratio, " +
                "pe, pe_ttm, pb, ps, ps_ttm, dv_ratio, dv_ttm, total_share, float_share, free_share, total_mv, circ_mv) VALUES " +
                "('IT900C.SH', '2024-12-30', 100.1000, 0.5000, 0.7000, 1.0000, 9.0000, 10.0000, 1.0000, 4.0000, 3.9000, 2.0000, 2.1000, 1000.0000, 900.0000, 600.0000, 100000.0000, 90000.0000), " +
                "('IT900C.SH', '2024-12-31', 101.2000, 0.6000, 0.8000, 1.1000, 11.0000, 12.3400, 1.2000, 5.2000, 5.0000, 2.2000, 2.3000, 1100.0000, 950.0000, 650.0000, 101000.0000, 91000.0000), " +
                "('IT900C.SH', '2025-01-02', 102.3000, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL), " +
                "('IT900C.SH', '2025-01-03', 103.4000, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL), " +
                "('IT900C.SH', '2025-01-06', 104.5000, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL), " +
                "('IT900C.SH', '2025-02-10', 999.0000, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL)"
        )

        // 分红送股：两条区间内「实施」+ 一条区间外实施 + 一条预案
        jdbcTemplate.update(
            "INSERT INTO stock_share_out_bonus_v2 (ts_code, end_date, div_proc, ex_date, record_date, cash_div, cash_div_tax, stk_div, stk_bo_rate, stk_co_rate) VALUES " +
                "('IT900C.SH', '2024-12-31', '实施', '2025-01-05', '2025-01-02', 20.500000, 22.000000, 0.000000, 0.000000, 0.000000), " +
                "('IT900C.SH', '2024-06-30', '实施', NULL, '2025-01-02', 1.000000, 1.100000, 0.000000, 0.000000, 0.000000), " +
                "('IT900C.SH', '2024-03-31', '实施', '2025-02-10', '2025-02-09', 3.000000, 3.300000, 0.000000, 0.000000, 0.000000), " +
                "('IT900C.SH', '2024-12-31', '预案', NULL, NULL, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000)"
        )

        // 股东户数
        jdbcTemplate.update(
            "INSERT INTO stock_shareholder_total_v2 (ts_code, end_date, ann_date, holder_num) VALUES " +
                "('IT900C.SH', '2025-01-03', '2025-01-04', 1000), " +
                "('IT900C.SH', '2025-01-05', NULL, 2000)"
        )

        // 关键指标：只写部分列（验证只返回请求的列）；第二期 netprofit_yoy 为空；
        // 2024-12-31 期带上衍生列分红总额 / 分红率（验证分红事件按报告期末关联）
        jdbcTemplate.update(
            "INSERT INTO stock_financial_indicator_v2 (ts_code, ann_date, end_date, eps, roe, netprofit_yoy, debt_to_assets, gross_margin, fenhongtotal, fenhonglv) VALUES " +
                "('IT900C.SH', '2025-01-05', '2024-12-31', 10.500000, 30.200000, 15.300000, 20.100000, 91.000000, 123456789.1234, 82.920000), " +
                "('IT900C.SH', NULL, '2025-01-05', 1.100000, 2.200000, NULL, 3.300000, 4.400000, NULL, NULL)"
        )

        // 利润表 / 现金流量表：图表接口按 report_type='1' 关联；report_type='2' 的行用于验证不会被混入
        jdbcTemplate.update(
            "INSERT INTO stock_income_statement_v2 (ts_code, ann_date, end_date, report_type, total_revenue, n_income, n_income_attr_p) VALUES " +
                "('IT900C.SH', '2025-01-05', '2024-12-31', '1', 1000.000000, 100.000000, 90.000000), " +
                "('IT900C.SH', '2025-01-05', '2024-12-31', '2', 999.000000, 999.000000, 999.000000), " +
                "('IT900C.SH', NULL, '2025-01-05', '1', 500.000000, 50.000000, 45.000000)"
        )
        jdbcTemplate.update(
            "INSERT INTO stock_cashflow_statement_v2 (ts_code, ann_date, end_date, report_type, n_cashflow_act) VALUES " +
                "('IT900C.SH', '2025-01-05', '2024-12-31', '1', 120.000000), " +
                "('IT900C.SH', '2025-01-05', '2024-12-31', '2', 999.000000), " +
                "('IT900C.SH', NULL, '2025-01-05', '1', 60.000000)"
        )
    }

    @AfterEach
    fun deleteTestData() {
        jdbcTemplate.update("DELETE FROM stock_price_daily_v2 WHERE ts_code = 'IT900C.SH'")
        jdbcTemplate.update("DELETE FROM stock_share_out_bonus_v2 WHERE ts_code = 'IT900C.SH'")
        jdbcTemplate.update("DELETE FROM stock_shareholder_total_v2 WHERE ts_code = 'IT900C.SH'")
        jdbcTemplate.update("DELETE FROM stock_financial_indicator_v2 WHERE ts_code = 'IT900C.SH'")
        jdbcTemplate.update("DELETE FROM stock_income_statement_v2 WHERE ts_code = 'IT900C.SH'")
        jdbcTemplate.update("DELETE FROM stock_cashflow_statement_v2 WHERE ts_code = 'IT900C.SH'")
        jdbcTemplate.update("DELETE FROM stock_code_name_v2 WHERE ts_code = 'IT900C.SH'")
    }

    @Test
    fun `按股票代码返回基准价格与分红股东指标并完成交易日对齐`() {
        val res = chart(
            tsCode = "IT900C.SH",
            startDate = "20241201", // 兼容 yyyyMMdd
            endDate = "2025-01-31",
            metrics = "eps,roe,netprofit_yoy,debt_to_assets"
        )
        assertEquals(200, res["code"].asInt())
        val data = res["data"]

        // 股票基础信息与生效参数回显
        assertEquals("IT900C.SH", data["basic"]["tsCode"].asText())
        assertEquals("IT900C", data["basic"]["symbol"].asText())
        assertEquals("测试图表股份", data["basic"]["name"].asText())
        assertEquals("2024-12-01", data["startDate"].asText())
        assertEquals("2025-01-31", data["endDate"].asText())
        assertEquals("END", data["indicatorDateType"].asText())
        assertEquals(
            listOf("eps", "roe", "netprofit_yoy", "debt_to_assets"),
            data["metrics"].map { it.asText() }
        )

        // 基准序列：5 个交易日，升序，区间外 2025-02-10 不返回；close 显式映射到 closePrice
        val prices = data["priceSeries"]
        assertEquals(5, prices.size())
        assertEquals(
            listOf("2024-12-30", "2024-12-31", "2025-01-02", "2025-01-03", "2025-01-06"),
            prices.map { it["tradeDate"].asText() }
        )
        assertEquals(100.1, prices[0]["close"].asDouble(), 0.0001)
        assertEquals(12.34, prices[1]["peTtm"].asDouble(), 0.0001)
        assertEquals(1.2, prices[1]["pb"].asDouble(), 0.0001)
        assertEquals(2.3, prices[1]["dvTtm"].asDouble(), 0.0001)
        assertEquals(0.6, prices[1]["turnoverRate"].asDouble(), 0.0001)
        assertEquals(0.8, prices[1]["turnoverRateF"].asDouble(), 0.0001)
        assertEquals(1.1, prices[1]["volumeRatio"].asDouble(), 0.0001)
        assertEquals(11.0, prices[1]["pe"].asDouble(), 0.0001)
        assertEquals(5.2, prices[1]["ps"].asDouble(), 0.0001)
        assertEquals(5.0, prices[1]["psTtm"].asDouble(), 0.0001)
        assertEquals(1100.0, prices[1]["totalShare"].asDouble(), 0.0001)
        assertEquals(950.0, prices[1]["floatShare"].asDouble(), 0.0001)
        assertEquals(650.0, prices[1]["freeShare"].asDouble(), 0.0001)
        assertEquals(101000.0, prices[1]["totalMv"].asDouble(), 0.0001)
        assertEquals(91000.0, prices[1]["circMv"].asDouble(), 0.0001)

        // 分红：只返回 2 条「实施」；预案与区间外的不返回；
        // 第一条按事件日升序（无除权日回退登记日 2025-01-02），第二条除权日 2025-01-05（周日）向下取整到 2025-01-03
        val dividends = data["dividends"]
        assertEquals(2, dividends.size())
        assertEquals("实施", dividends[0]["divProc"].asText())
        assertEquals("2025-01-02", dividends[0]["rawDate"].asText())
        assertEquals("2025-01-02", dividends[0]["alignDate"].asText())
        assertEquals(1.1, dividends[0]["cashDivTax"].asDouble(), 0.0001)
        assertEquals("2025-01-02", dividends[0]["recordDate"].asText())
        assertTrue(dividends[0]["exDate"].isNull)
        // 分红年度 2024-06-30 指标表无行 → 分红总额 / 分红率原样返回 null
        assertTrue(dividends[0]["fenhongtotal"].isNull)
        assertTrue(dividends[0]["fenhonglv"].isNull)

        assertEquals("2024-12-31", dividends[1]["endDate"].asText())
        assertEquals("2025-01-05", dividends[1]["exDate"].asText())
        assertEquals("2025-01-05", dividends[1]["rawDate"].asText())
        assertEquals("2025-01-03", dividends[1]["alignDate"].asText())
        assertEquals(20.5, dividends[1]["cashDiv"].asDouble(), 0.0001)
        assertEquals(22.0, dividends[1]["cashDivTax"].asDouble(), 0.0001)
        assertEquals(0.0, dividends[1]["stkDiv"].asDouble(), 0.0001)
        // 分红年度 2024-12-31 从指标表按报告期末带出衍生列（元 / %）
        assertEquals(123456789.1234, dividends[1]["fenhongtotal"].asDouble(), 0.0001)
        assertEquals(82.92, dividends[1]["fenhonglv"].asDouble(), 0.0001)

        // 股东户数：END 口径按报告期末向下取整，两条都落在 2025-01-03；annDate 为空原样返回
        val shareholders = data["shareholders"]
        assertEquals(2, shareholders.size())
        assertEquals("2025-01-03", shareholders[0]["endDate"].asText())
        assertEquals("2025-01-04", shareholders[0]["annDate"].asText())
        assertEquals("2025-01-03", shareholders[0]["alignDate"].asText())
        assertEquals(1000, shareholders[0]["holderNum"].asInt())

        assertEquals("2025-01-05", shareholders[1]["endDate"].asText())
        assertTrue(shareholders[1]["annDate"].isNull)
        assertEquals("2025-01-03", shareholders[1]["alignDate"].asText())
        assertEquals(2000, shareholders[1]["holderNum"].asInt())

        // 关键指标：END 口径向下取整；values 只包含请求的 4 个 key（不含未请求的 gross_margin）
        val indicators = data["indicators"]
        assertEquals(2, indicators.size())
        assertEquals("2024-12-31", indicators[0]["endDate"].asText())
        assertEquals("2025-01-05", indicators[0]["annDate"].asText())
        assertEquals("2024-12-31", indicators[0]["alignDate"].asText())
        val firstValues = indicators[0]["values"]
        assertEquals(
            setOf("eps", "roe", "netprofit_yoy", "debt_to_assets"),
            firstValues.fieldNames().asSequence().toSet()
        )
        assertEquals(10.5, firstValues["eps"].asDouble(), 0.0001)
        assertEquals(30.2, firstValues["roe"].asDouble(), 0.0001)
        assertEquals(15.3, firstValues["netprofit_yoy"].asDouble(), 0.0001)
        assertEquals(20.1, firstValues["debt_to_assets"].asDouble(), 0.0001)
        assertFalse(firstValues.has("gross_margin"))

        assertEquals("2025-01-05", indicators[1]["endDate"].asText())
        assertTrue(indicators[1]["annDate"].isNull)
        assertEquals("2025-01-03", indicators[1]["alignDate"].asText())
        // 指标空值原样返回 null（key 仍在）
        assertTrue(indicators[1]["values"].has("netprofit_yoy"))
        assertTrue(indicators[1]["values"]["netprofit_yoy"].isNull)
        assertEquals(1.1, indicators[1]["values"]["eps"].asDouble(), 0.0001)
    }

    @Test
    fun `报表关联字段按报告期合并并计算净现比`() {
        val res = chart(
            tsCode = "IT900C.SH",
            startDate = "2024-12-01",
            endDate = "2025-01-31",
            metrics = "eps,n_income_attr_p,total_revenue,n_income,n_cashflow_act,ocf_to_n_income"
        )
        assertEquals(200, res["code"].asInt())
        val indicators = res["data"]["indicators"]
        // 指标表与利润表/现金流量表按 end_date 合并成同一批点
        assertEquals(2, indicators.size())

        // 第一期：只取 report_type='1'（合并报表），忽略 report_type='2' 的 999
        val first = indicators[0]["values"]
        assertEquals(10.5, first["eps"].asDouble(), 0.0001)
        assertEquals(90.0, first["n_income_attr_p"].asDouble(), 0.0001)
        assertEquals(1000.0, first["total_revenue"].asDouble(), 0.0001)
        assertEquals(100.0, first["n_income"].asDouble(), 0.0001)
        assertEquals(120.0, first["n_cashflow_act"].asDouble(), 0.0001)
        // 净现比 = 120 / 100 = 1.2
        assertEquals(1.2, first["ocf_to_n_income"].asDouble(), 0.0001)

        // 第二期：指标表无 ann_date，利润表/现金流量表也无 ann_date，仍可正常返回报表字段
        assertEquals("2025-01-05", indicators[1]["endDate"].asText())
        assertTrue(indicators[1]["annDate"].isNull)
        val second = indicators[1]["values"]
        assertEquals(1.1, second["eps"].asDouble(), 0.0001)
        assertEquals(45.0, second["n_income_attr_p"].asDouble(), 0.0001)
        assertEquals(500.0, second["total_revenue"].asDouble(), 0.0001)
        assertEquals(60.0, second["n_cashflow_act"].asDouble(), 0.0001)
        // 净现比 = 60 / 50 = 1.2
        assertEquals(1.2, second["ocf_to_n_income"].asDouble(), 0.0001)
    }

    @Test
    fun `股东人数从股东人数表按报告期合并`() {
        val res = chart(
            tsCode = "IT900C.SH",
            startDate = "2024-12-01",
            endDate = "2025-01-31",
            metrics = "eps,holder_num"
        )
        assertEquals(200, res["code"].asInt())
        val indicators = res["data"]["indicators"]
        // 报告期取指标表与股东人数表的并集：2024-12-31（仅指标）、2025-01-03（仅股东人数）、2025-01-05（两者都有）
        assertEquals(3, indicators.size())
        assertEquals(
            listOf("2024-12-31", "2025-01-03", "2025-01-05"),
            indicators.map { it["endDate"].asText() }
        )

        // 指标表独有报告期：股东人数为 null
        assertEquals(10.5, indicators[0]["values"]["eps"].asDouble(), 0.0001)
        assertTrue(indicators[0]["values"]["holder_num"].isNull)

        // 股东人数表独有报告期：eps 为 null，公告日回退到股东人数表 ann_date
        assertTrue(indicators[1]["values"]["eps"].isNull)
        assertEquals(1000, indicators[1]["values"]["holder_num"].asInt())
        assertEquals("2025-01-04", indicators[1]["annDate"].asText())

        // 两表同报告期：各自取值
        assertEquals(1.1, indicators[2]["values"]["eps"].asDouble(), 0.0001)
        assertEquals(2000, indicators[2]["values"]["holder_num"].asInt())
    }

    @Test
    fun `ANN 口径按公告日向上取整且分红口径不受影响`() {
        val res = chart(
            tsCode = "IT900C.SH",
            startDate = "2024-12-01",
            endDate = "2025-01-31",
            metrics = "eps,roe",
            indicatorDateType = "ann"
        )
        assertEquals(200, res["code"].asInt())
        val data = res["data"]
        assertEquals("ANN", data["indicatorDateType"].asText())

        // 股东户数：公告日 2025-01-04（周六）→ 下一个交易日 2025-01-06；
        // 公告日为空的那条回退报告期末 2025-01-05（周日）→ 2025-01-06
        val shareholders = data["shareholders"]
        assertEquals(2, shareholders.size())
        assertEquals("2025-01-06", shareholders[0]["alignDate"].asText())
        assertEquals("2025-01-06", shareholders[1]["alignDate"].asText())

        // 关键指标：公告日 2025-01-05（周日）→ 2025-01-06；公告日为空回退报告期末 2025-01-05 → 2025-01-06
        val indicators = data["indicators"]
        assertEquals(2, indicators.size())
        assertEquals("2025-01-06", indicators[0]["alignDate"].asText())
        assertEquals("2025-01-06", indicators[1]["alignDate"].asText())
        // metrics 只传了 2 个：values 只有这 2 个 key
        assertEquals(setOf("eps", "roe"), indicators[0]["values"].fieldNames().asSequence().toSet())

        // 分红固定按除权日向下取整，不受 indicatorDateType 影响
        assertEquals("2025-01-02", data["dividends"][0]["alignDate"].asText())
        assertEquals("2025-01-03", data["dividends"][1]["alignDate"].asText())
    }

    @Test
    fun `代码不带后缀与大小写不敏感及默认参数`() {
        // 不带后缀、小写：命中 symbol（Service 统一转大写后匹配）
        val res = chart(tsCode = "it900c")
        assertEquals(200, res["code"].asInt())
        val data = res["data"]
        assertEquals("IT900C.SH", data["basic"]["tsCode"].asText())
        // metrics 不传 → 默认 4 个指标
        assertEquals(
            listOf("eps", "roe", "netprofit_yoy", "debt_to_assets"),
            data["metrics"].map { it.asText() }
        )
        // endDate 不传 → 今天，startDate 不传 → 今天往前 3 年（按运行当天动态断言，不写死日期）
        val today = java.time.LocalDate.now()
        assertEquals(today.toString(), data["endDate"].asText())
        assertEquals(today.minusYears(3).toString(), data["startDate"].asText())
        // 2025 年的测试数据仍在默认 3 年区间内，基准序列能查出来
        assertTrue(data["priceSeries"].size() >= 5)
    }

    @Test
    fun `参数校验返回 400`() {
        // 缺少 tsCode
        val missingCode = performJson(get("/api/v2/reptile/stock/chart"))
        assertEquals(400, missingCode["code"].asInt())

        // 不存在的股票代码
        assertEquals(400, chart(tsCode = "IT000000")["code"].asInt())

        // metrics 含白名单外的字段
        val badMetric = chart(tsCode = "IT900C.SH", metrics = "eps,not_a_field")
        assertEquals(400, badMetric["code"].asInt())
        assertTrue(badMetric["message"].asText().contains("not_a_field"))

        // metrics 超过 20 个（21 个不同的白名单字段）
        val manyDistinct = listOf(
            "eps", "dt_eps", "total_revenue_ps", "revenue_ps", "capital_rese_ps", "surplus_rese_ps",
            "undist_profit_ps", "bps", "ocfps", "retainedps", "cfps", "ebit_ps", "fcff_ps", "fcfe_ps",
            "diluted2_eps", "extra_item", "profit_dedt", "gross_margin", "current_ratio", "quick_ratio",
            "cash_ratio"
        ).joinToString(",")
        assertEquals(400, chart(tsCode = "IT900C.SH", metrics = manyDistinct)["code"].asInt())

        // indicatorDateType 非法
        assertEquals(400, chart(tsCode = "IT900C.SH", indicatorDateType = "quarter")["code"].asInt())

        // 日期格式非法
        assertEquals(400, chart(tsCode = "IT900C.SH", startDate = "2024/12/01")["code"].asInt())
        assertEquals(400, chart(tsCode = "IT900C.SH", endDate = "abc")["code"].asInt())

        // startDate 晚于 endDate
        assertEquals(400, chart(tsCode = "IT900C.SH", startDate = "2025-02-01", endDate = "2025-01-01")["code"].asInt())
    }

    @Test
    fun `Swagger 将图表接口归入股票查询分组`() {
        val doc = performJson(get("/v3/api-docs"))
        val op = doc["paths"]["/api/v2/reptile/stock/chart"]["get"]
        assertEquals("股票查询-v2", op["tags"][0].asText())
        assertEquals("getStockChartV2", op["operationId"].asText())
    }

    // -------------------------------------------------------------------------
    // helpers
    // -------------------------------------------------------------------------

    private fun chart(
        tsCode: String? = null,
        startDate: String? = null,
        endDate: String? = null,
        metrics: String? = null,
        indicatorDateType: String? = null
    ): JsonNode {
        val req = get("/api/v2/reptile/stock/chart")
        tsCode?.let { req.param("tsCode", it) }
        startDate?.let { req.param("startDate", it) }
        endDate?.let { req.param("endDate", it) }
        metrics?.let { req.param("metrics", it) }
        indicatorDateType?.let { req.param("indicatorDateType", it) }
        return performJson(req)
    }

    private fun performJson(request: MockHttpServletRequestBuilder): JsonNode {
        val result = mockMvc.perform(request).andExpect(status().isOk).andReturn()
        return objectMapper.readTree(result.response.getContentAsString(StandardCharsets.UTF_8))
    }
}
