package com.example.StocktKtService

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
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
 * 股票查询 v2 接口（GET /api/v2/reptile/stock/list）的接口级验证（真实 MySQL）。
 *
 * 测试隔离：插入 ts_code 以 IT9 开头的 3 条测试股票，@BeforeEach / @AfterEach 清掉，
 * 其余断言都带 name=测试股份 之类的测试专属过滤条件，不受开发库已有数据干扰。
 */
@SpringBootTest
@AutoConfigureMockMvc
class StockQueryApiTest {

    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @BeforeEach
    fun insertTestStocks() {
        deleteTestStocks()
        jdbcTemplate.update(
            "INSERT INTO stock_code_name_v2 (ts_code, symbol, name, area, industry, fullname, enname, cnspell, " +
                "market, exchange, curr_type, list_status, list_date, is_hs, act_ent_type, created_at, updated_at) " +
                "VALUES " +
                "('IT900001.SH', 'IT900001', '测试股份甲', '测试省A', '测试行业甲', '测试股份有限公司甲', 'TEST-A', 'csgf', " +
                "'主板', 'SSE', 'CNY', 'L', '20200101', 'N', '测试性质甲', '2026-12-01 10:00:00', '2026-12-01 10:00:00'), " +
                "('IT900002.SZ', 'IT900002', '测试股份乙', '测试省B', '测试行业乙', '测试股份有限公司乙', 'TEST-B', 'csgy', " +
                "'创业板', 'SZSE', 'CNY', 'L', '20210101', 'S', '测试性质乙', '2026-12-02 10:00:00', '2026-12-02 10:00:00'), " +
                "('IT900003.SH', 'IT900003', '测试股份丙', '测试省A', '测试行业乙', '测试股份有限公司丙', 'TEST-C', 'csgb', " +
                "'主板', 'SSE', 'CNY', 'L', '20220101', 'H', '测试性质甲', '2026-12-03 10:00:00', '2026-12-03 10:00:00')"
        )
    }

    @AfterEach
    fun deleteTestStocks() {
        jdbcTemplate.update("DELETE FROM stock_code_name_v2 WHERE ts_code LIKE 'IT9%'")
    }

    @Test
    fun `按代码名称地区行业实控人性质过滤并按分页返回`() {
        // 名称包含匹配 + 分页：3 条测试数据，按 ts_code 升序
        val all = query(name = "测试股份")
        assertEquals(200, all["code"].asInt())
        val allData = all["data"]
        assertEquals(3, allData["total"].asInt())
        assertEquals(1, allData["page"].asInt())
        assertEquals(20, allData["size"].asInt())
        assertEquals(1, allData["pages"].asInt())
        val allCodes = allData["items"].map { it["tsCode"].asText() }
        assertEquals(listOf("IT900001.SH", "IT900002.SZ", "IT900003.SH"), allCodes)

        // 字段映射（resultMap 显式映射，确认不是驼峰自动转换）
        val first = allData["items"][0]
        assertEquals("IT900001", first["symbol"].asText())
        assertEquals("测试股份甲", first["name"].asText())
        assertEquals("测试省A", first["area"].asText())
        assertEquals("测试行业甲", first["industry"].asText())
        assertEquals("测试股份有限公司甲", first["fullname"].asText())
        assertEquals("TEST-A", first["enname"].asText())
        assertEquals("csgf", first["cnspell"].asText())
        assertEquals("主板", first["market"].asText())
        assertEquals("SSE", first["exchange"].asText())
        assertEquals("CNY", first["currType"].asText())
        assertEquals("L", first["listStatus"].asText())
        assertEquals("20200101", first["listDate"].asText())
        assertEquals("N", first["isHs"].asText())
        assertEquals("测试性质甲", first["actEntType"].asText())

        // 分页：size=2 → 第 1 页 2 条，第 2 页 1 条，第 3 页空但 total 不变
        val page1 = query(name = "测试股份", page = 1, size = 2)["data"]
        assertEquals(3, page1["total"].asInt())
        assertEquals(2, page1["pages"].asInt())
        assertEquals(listOf("IT900001.SH", "IT900002.SZ"), page1["items"].map { it["tsCode"].asText() })
        val page2 = query(name = "测试股份", page = 2, size = 2)["data"]
        assertEquals(listOf("IT900003.SH"), page2["items"].map { it["tsCode"].asText() })
        val page3 = query(name = "测试股份", page = 3, size = 2)["data"]
        assertEquals(3, page3["total"].asInt())
        assertTrue(page3["items"].isEmpty)

        // 代码（不带后缀）：精确匹配 symbol
        val bySymbol = query(symbol = "IT900002")["data"]
        assertEquals(1, bySymbol["total"].asInt())
        assertEquals("IT900002.SZ", bySymbol["items"][0]["tsCode"].asText())

        // 代码兼容带后缀的 ts_code（大小写不敏感）
        val byTsCode = query(symbol = "it900003.sh")["data"]
        assertEquals(1, byTsCode["total"].asInt())
        assertEquals("IT900003.SH", byTsCode["items"][0]["tsCode"].asText())

        // 名称包含匹配
        val byName = query(name = "股份乙")["data"]
        assertEquals(1, byName["total"].asInt())
        assertEquals("IT900002.SZ", byName["items"][0]["tsCode"].asText())

        // 地区包含匹配：测试省A → 甲、丙
        val byArea = query(area = "测试省A")["data"]
        assertEquals(listOf("IT900001.SH", "IT900003.SH"), byArea["items"].map { it["tsCode"].asText() })

        // 行业包含匹配：测试行业乙 → 乙、丙
        val byIndustry = query(industry = "测试行业乙")["data"]
        assertEquals(listOf("IT900002.SZ", "IT900003.SH"), byIndustry["items"].map { it["tsCode"].asText() })

        // act_ent_type 包含匹配：测试性质甲 → 甲、丙
        val byActEntType = query(actEntType = "测试性质甲")["data"]
        assertEquals(listOf("IT900001.SH", "IT900003.SH"), byActEntType["items"].map { it["tsCode"].asText() })

        // 组合条件：地区 + 实控人性质 + 名称
        val combined = query(name = "丙", area = "测试省A", actEntType = "测试性质甲")["data"]
        assertEquals(listOf("IT900003.SH"), combined["items"].map { it["tsCode"].asText() })

        // 无匹配：total=0、pages=0、items 为空
        val none = query(symbol = "IT000000")["data"]
        assertEquals(0, none["total"].asInt())
        assertEquals(0, none["pages"].asInt())
        assertTrue(none["items"].isEmpty)

        // 空串参数视为不过滤：仍能按名称查到 3 条测试数据
        val blankIgnored = query(name = "测试股份", symbol = "", area = "", industry = "", actEntType = "")
        assertEquals(3, blankIgnored["data"]["total"].asInt())

        // 分页参数非法 → 400
        assertEquals(400, query(page = 0)["code"].asInt())
        assertEquals(400, query(size = 0)["code"].asInt())
        assertEquals(400, query(size = 101)["code"].asInt())
    }

    @Test
    fun `Swagger 将股票查询与同步任务分组区分`() {
        val doc = performJson(get("/v3/api-docs"))
        val stockOp = doc["paths"]["/api/v2/reptile/stock/list"]["get"]
        assertEquals("股票查询-v2", stockOp["tags"][0].asText())
        assertEquals("listStockBasicV2", stockOp["operationId"].asText())

        val taskOp = doc["paths"]["/api/v2/reptile/sync-task/list"]["get"]
        assertEquals("全量同步任务-v2", taskOp["tags"][0].asText())

        val tagNames = doc["tags"].map { it["name"].asText() }
        assertTrue(tagNames.contains("股票查询-v2"))
        assertTrue(tagNames.contains("全量同步任务-v2"))
        assertTrue(tagNames.contains("爬虫服务调用-v2"))
    }

    // -------------------------------------------------------------------------
    // helpers
    // -------------------------------------------------------------------------

    private fun query(
        symbol: String? = null,
        name: String? = null,
        area: String? = null,
        industry: String? = null,
        actEntType: String? = null,
        page: Int? = null,
        size: Int? = null
    ): JsonNode {
        val req = get("/api/v2/reptile/stock/list")
        symbol?.let { req.param("symbol", it) }
        name?.let { req.param("name", it) }
        area?.let { req.param("area", it) }
        industry?.let { req.param("industry", it) }
        actEntType?.let { req.param("actEntType", it) }
        page?.let { req.param("page", it.toString()) }
        size?.let { req.param("size", it.toString()) }
        return performJson(req)
    }

    private fun performJson(request: MockHttpServletRequestBuilder): JsonNode {
        val result = mockMvc.perform(request).andExpect(status().isOk).andReturn()
        return objectMapper.readTree(result.response.getContentAsString(StandardCharsets.UTF_8))
    }
}
