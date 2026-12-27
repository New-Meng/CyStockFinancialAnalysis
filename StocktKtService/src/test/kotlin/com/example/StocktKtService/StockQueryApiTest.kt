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
        jdbcTemplate.update("DELETE FROM stock_industry_member_v2 WHERE ts_code LIKE 'IT9%'")
        jdbcTemplate.update("DELETE FROM stock_industry_classify_v2 WHERE index_code LIKE 'IT8%'")
        jdbcTemplate.update("DELETE FROM stock_code_name_v2 WHERE ts_code LIKE 'IT9%'")
    }

    @Test
    fun `按编制行业类型等级代码筛选股票`() {
        // 测试用申万分类（index_code 用 IT8 前缀隔离；industry_code 反查用）
        jdbcTemplate.update(
            "INSERT INTO stock_industry_classify_v2 (index_code, industry_code, industry_name, level, parent_code, is_pub) VALUES " +
                "('IT810001.SI', 'IT810001', '测试一级', 'L1', '0', 'Y'), " +
                "('IT820001.SI', 'IT820001', '测试二级', 'L2', 'IT810001', 'Y'), " +
                "('IT830001.SI', 'IT830001', '测试三级甲', 'L3', 'IT820001', 'Y'), " +
                "('IT830002.SI', 'IT830002', '测试三级乙', 'L3', 'IT820001', 'Y')"
        )
        // 成分股：甲、乙在某三级行业；丁只有一级行业（二级/三级为空）；丙没有申万归属
        jdbcTemplate.update(
            "INSERT INTO stock_code_name_v2 (ts_code, symbol, name, area, industry, fullname, enname, cnspell, " +
                "market, exchange, curr_type, list_status, list_date, is_hs, act_ent_type, created_at, updated_at) " +
                "VALUES ('IT900004.SZ', 'IT900004', '测试股份丁', '测试省A', '测试行业乙', '测试股份有限公司丁', 'TEST-D', 'csgd', " +
                "'创业板', 'SZSE', 'CNY', 'L', '20230101', 'N', '测试性质乙', '2026-12-04 10:00:00', '2026-12-04 10:00:00')"
        )
        jdbcTemplate.update(
            "INSERT INTO stock_industry_member_v2 (ts_code, name, l1_code, l1_name, l2_code, l2_name, l3_code, l3_name, in_date, is_new) VALUES " +
                "('IT900001.SH', '测试股份甲', 'IT810001.SI', '测试一级', 'IT820001.SI', '测试二级', 'IT830001.SI', '测试三级甲', '20200101', 'Y'), " +
                "('IT900002.SZ', '测试股份乙', 'IT810001.SI', '测试一级', 'IT820001.SI', '测试二级', 'IT830002.SI', '测试三级乙', '20200101', 'Y'), " +
                "('IT900004.SZ', '测试股份丁', 'IT810001.SI', '测试一级', NULL, NULL, NULL, NULL, '20200101', 'Y')"
        )

        // 只传编制行业类型 SW：筛出在申万体系下有归属的股票（丙无归属被排除）
        val byType = query(name = "测试股份", industryType = "SW")["data"]
        assertEquals(3, byType["total"].asInt())
        assertEquals(
            listOf("IT900001.SH", "IT900002.SZ", "IT900004.SZ"),
            byType["items"].map { it["tsCode"].asText() }
        )

        // 列表每条带出申万当前一/二/三级行业（代码 + 名称）
        val jia = byType["items"][0]
        assertEquals("IT810001.SI", jia["swL1Code"].asText())
        assertEquals("测试一级", jia["swL1Name"].asText())
        assertEquals("IT820001.SI", jia["swL2Code"].asText())
        assertEquals("测试二级", jia["swL2Name"].asText())
        assertEquals("IT830001.SI", jia["swL3Code"].asText())
        assertEquals("测试三级甲", jia["swL3Name"].asText())
        // 只有一级归值的丁：二级 / 三级为 null 时不输出字段（JsonInclude.NON_NULL）
        val ding = byType["items"][2]
        assertEquals("IT810001.SI", ding["swL1Code"].asText())
        assertEquals("测试一级", ding["swL1Name"].asText())
        assertTrue(ding.get("swL2Code") == null)
        assertTrue(ding.get("swL3Code") == null)
        // 无申万归属的丙：6 个申万字段都不输出
        val bing = query(name = "测试股份丙")["data"]["items"][0]
        assertEquals("IT900003.SH", bing["tsCode"].asText())
        assertTrue(bing.get("swL1Code") == null)

        // 类型 + 等级 + 指数代码（申万 indexCode）：精确命中三级行业甲
        val byL3 = query(industryType = "sw", industryLevel = "l3", industryCode = "it830001.si")["data"]
        assertEquals(1, byL3["total"].asInt())
        assertEquals("IT900001.SH", byL3["items"][0]["tsCode"].asText())

        // 类型 + 等级 + 行业代码（industry_code，无 '.'）：服务端先反查成 index_code 再过滤
        val byIndustryCode = query(industryType = "SW", industryLevel = "L3", industryCode = "IT830001")["data"]
        assertEquals(1, byIndustryCode["total"].asInt())
        assertEquals("IT900001.SH", byIndustryCode["items"][0]["tsCode"].asText())

        // 只传类型 + 代码不传等级：三个级别任一命中即可
        val noLevel = query(industryType = "SW", industryCode = "IT830002.SI")["data"]
        assertEquals(1, noLevel["total"].asInt())
        assertEquals("IT900002.SZ", noLevel["items"][0]["tsCode"].asText())

        // 类型 + 等级（不传代码）：该等级有归属的股票（丁只有一级，查二级/三级时被排除）
        val onlyL2 = query(name = "测试股份", industryType = "SW", industryLevel = "L2")["data"]
        assertEquals(2, onlyL2["total"].asInt())
        assertEquals(listOf("IT900001.SH", "IT900002.SZ"), onlyL2["items"].map { it["tsCode"].asText() })
        val onlyL3 = query(name = "测试股份", industryType = "SW", industryLevel = "L3")["data"]
        assertEquals(2, onlyL3["total"].asInt())
        val onlyL1 = query(name = "测试股份", industryType = "SW", industryLevel = "L1")["data"]
        assertEquals(3, onlyL1["total"].asInt())

        // 类型 + 等级 + 代码与其他条件组合（名称 + 代码交集）
        val combined = query(name = "乙", industryType = "SW", industryLevel = "L3", industryCode = "IT830002.SI")["data"]
        assertEquals(1, combined["total"].asInt())
        assertEquals("IT900002.SZ", combined["items"][0]["tsCode"].asText())

        // 没传编制行业类型时，等级 / 代码一律忽略（即使传了非法等级也不校验、不过滤）
        val ignored = query(name = "测试股份", industryLevel = "BAD", industryCode = "IT830001.SI")["data"]
        assertEquals(4, ignored["total"].asInt())

        // 传了类型但校验失败 → 400
        assertEquals(400, query(industryType = "CSI")["code"].asInt())
        assertEquals(400, query(industryType = "XX")["code"].asInt())
        assertEquals(400, query(industryType = "SW", industryLevel = "L9")["code"].asInt())

        // 查不到该行业代码下的股票 → 空分页
        val none = query(industryType = "SW", industryLevel = "L3", industryCode = "IT899999.SI")["data"]
        assertEquals(0, none["total"].asInt())
        assertTrue(none["items"].isEmpty)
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
        // 该股没有申万成分记录：申万字段不输出（LEFT JOIN 无命中为 NULL）
        assertTrue(first.get("swL1Code") == null)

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
        industryType: String? = null,
        industryLevel: String? = null,
        industryCode: String? = null,
        page: Int? = null,
        size: Int? = null
    ): JsonNode {
        val req = get("/api/v2/reptile/stock/list")
        symbol?.let { req.param("symbol", it) }
        name?.let { req.param("name", it) }
        area?.let { req.param("area", it) }
        industry?.let { req.param("industry", it) }
        actEntType?.let { req.param("actEntType", it) }
        industryType?.let { req.param("industryType", it) }
        industryLevel?.let { req.param("industryLevel", it) }
        industryCode?.let { req.param("industryCode", it) }
        page?.let { req.param("page", it.toString()) }
        size?.let { req.param("size", it.toString()) }
        return performJson(req)
    }

    private fun performJson(request: MockHttpServletRequestBuilder): JsonNode {
        val result = mockMvc.perform(request).andExpect(status().isOk).andReturn()
        return objectMapper.readTree(result.response.getContentAsString(StandardCharsets.UTF_8))
    }
}
