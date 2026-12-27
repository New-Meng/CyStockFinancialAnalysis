package com.example.StocktKtService

import com.example.StocktKtService.client.reptilecallv2.AkshareClient
import com.example.StocktKtService.model.reptilecallv2.AkshareIndustryClassifyData
import com.example.StocktKtService.model.reptilecallv2.AkshareIndustryClassifyItem
import com.example.StocktKtService.model.reptilecallv2.AkshareIndustryMemberData
import com.example.StocktKtService.model.reptilecallv2.AkshareIndustryMemberItem
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskStatus
import com.example.StocktKtService.service.reptilecallv2.task.SyncTaskService
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.nio.charset.StandardCharsets

/**
 * 申万行业 v2（同步 + 查询 + 任务）的接口级验证（真实 MySQL + Mock 掉 v2 AkshareClient，不真打 tushare）。
 *
 * 覆盖：
 *  - 行业分类同步：过滤/去重、整表替换、truncated 截断保护、空列表保护
 *  - 成分股同步：固定 is_new=Y、过滤/去重、整表替换（旧归属被清掉）
 *  - 查询接口：分页默认 50、一级/二级/三级层级过滤、名称模糊、参数校验
 *  - 同步任务：INDUSTRY 单个任务创建（1 条明细 ALL、不接受日期）、执行（分类 + 成分股一起落表）、不推进水位、两段空快照均记失败
 *
 * 测试隔离：两张行业表会在测试里被整表替换，@BeforeEach 备份全量数据并清表，
 * @AfterEach 恢复原数据（开发库里如果已同步真实行业数据不会被测没）；任务名统一 IT- 前缀，@AfterEach 清理。
 */
@SpringBootTest(
    properties = [
        "stock.sync.task.interval-seconds=0"
    ]
)
@AutoConfigureMockMvc
class IndustryApiTest {

    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    lateinit var syncTaskService: SyncTaskService

    /** 字段名必须是 akshareClientV2：按名字匹配上下文里的 v2 客户端 bean，避免与 v1 的 AkshareClient 歧义 */
    @MockBean
    lateinit var akshareClientV2: AkshareClient

    private var savedClassify: List<Map<String, Any?>> = emptyList()
    private var savedMember: List<Map<String, Any?>> = emptyList()

    @BeforeEach
    fun backupAndClear() {
        savedClassify = jdbcTemplate.queryForList(
            "SELECT index_code, industry_code, industry_name, level, parent_code, is_pub FROM stock_industry_classify_v2"
        )
        savedMember = jdbcTemplate.queryForList(
            "SELECT ts_code, name, l1_code, l1_name, l2_code, l2_name, l3_code, l3_name, in_date, out_date, is_new " +
                "FROM stock_industry_member_v2"
        )
        jdbcTemplate.update("DELETE FROM stock_industry_classify_v2")
        jdbcTemplate.update("DELETE FROM stock_industry_member_v2")
    }

    @AfterEach
    fun restoreAndCleanup() {
        jdbcTemplate.update(
            "DELETE d FROM sync_task_detail_v2 d JOIN sync_task_v2 t ON d.task_id = t.id WHERE t.task_name LIKE 'IT-%'"
        )
        jdbcTemplate.update("DELETE FROM sync_task_v2 WHERE task_name LIKE 'IT-%'")

        // 恢复行业分类表
        jdbcTemplate.update("DELETE FROM stock_industry_classify_v2")
        if (savedClassify.isNotEmpty()) {
            jdbcTemplate.batchUpdate(
                "INSERT INTO stock_industry_classify_v2 (index_code, industry_code, industry_name, level, parent_code, is_pub) " +
                    "VALUES (?, ?, ?, ?, ?, ?)",
                savedClassify.map { row ->
                    arrayOf<Any?>(
                        row["index_code"], row["industry_code"], row["industry_name"],
                        row["level"], row["parent_code"], row["is_pub"]
                    )
                }
            )
        }

        // 恢复行业成分股表
        jdbcTemplate.update("DELETE FROM stock_industry_member_v2")
        if (savedMember.isNotEmpty()) {
            jdbcTemplate.batchUpdate(
                "INSERT INTO stock_industry_member_v2 (ts_code, name, l1_code, l1_name, l2_code, l2_name, " +
                    "l3_code, l3_name, in_date, out_date, is_new) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                savedMember.map { row ->
                    arrayOf<Any?>(
                        row["ts_code"], row["name"], row["l1_code"], row["l1_name"],
                        row["l2_code"], row["l2_name"], row["l3_code"], row["l3_name"],
                        row["in_date"], row["out_date"], row["is_new"]
                    )
                }
            )
        }
    }

    // -------------------------------------------------------------------------
    // 行业分类：同步 + 查询
    // -------------------------------------------------------------------------

    @Test
    fun `同步申万行业分类并支持分级父子层级与分页查询`() {
        mockClassify(defaultClassifyItems(), total = 8)

        // 单次同步接口：8 条原始（5 有效 + 3 脏：缺代码 / 缺名称 / 重复代码）
        val sync = performJson(post("/api/v2/reptile/sync-industry-classify"))
        assertEquals(200, sync["code"].asInt())
        assertEquals(8, sync["data"]["total"].asInt())
        assertEquals(5, sync["data"]["saved"].asInt())
        assertEquals(3, sync["data"]["skipped"].asInt())
        assertEquals(1, sync["data"]["batches"].asInt())
        assertEquals(5, countClassify())

        // 默认查询：一页 50 个，按 level、indexCode 升序（L1 → L2 → L3）
        val all = queryClassify()
        assertEquals(200, all["code"].asInt())
        val allData = all["data"]
        assertEquals(5, allData["total"].asInt())
        assertEquals(50, allData["size"].asInt())
        assertEquals(1, allData["pages"].asInt())
        assertEquals(
            listOf("801010.SI", "801020.SI", "801011.SI", "801012.SI", "801013.SI"),
            allData["items"].map { it["indexCode"].asText() }
        )
        // 字段映射（resultMap 显式映射，确认不是自动驼峰转换）
        val first = allData["items"][0]
        assertEquals("农林牧渔", first["industryName"].asText())
        assertEquals("L1", first["level"].asText())
        assertEquals("110000", first["industryCode"].asText())
        assertEquals("0", first["parentCode"].asText())
        assertEquals("Y", first["isPub"].asText())

        // 一级分类
        val l1 = queryClassify(level = "L1")["data"]
        assertEquals(2, l1["total"].asInt())
        assertEquals(listOf("801010.SI", "801020.SI"), l1["items"].map { it["indexCode"].asText() })

        // 一级 → 对应二级分类（level + parentCode 传上级 indexCode；上游 parent_code 实为上级 industryCode 110000）
        val l2UnderL1 = queryClassify(level = "L2", parentCode = "801010.SI")["data"]
        assertEquals(2, l2UnderL1["total"].asInt())
        assertEquals(listOf("801011.SI", "801012.SI"), l2UnderL1["items"].map { it["indexCode"].asText() })
        assertEquals("110000", l2UnderL1["items"][0]["parentCode"].asText())
        // 直接传上级 industryCode 也兼容
        val l2ByIndustryCode = queryClassify(level = "L2", parentCode = "110000")["data"]
        assertEquals(2, l2ByIndustryCode["total"].asInt())
        assertEquals(listOf("801011.SI", "801012.SI"), l2ByIndustryCode["items"].map { it["indexCode"].asText() })

        // 二级 → 对应三级分类（只传 parentCode 也可；801012.SI 解析成 industryCode 110200 匹配 L3 的 parent_code）
        val l3UnderL2 = queryClassify(level = "L3", parentCode = "801012.SI")["data"]
        assertEquals(1, l3UnderL2["total"].asInt())
        assertEquals("801013.SI", l3UnderL2["items"][0]["indexCode"].asText())
        assertEquals("110200", l3UnderL2["items"][0]["parentCode"].asText())
        val onlyParent = queryClassify(parentCode = "801012.SI")["data"]
        assertEquals(1, onlyParent["total"].asInt())
        // 不存在的上级代码 → 空分页
        assertEquals(0, queryClassify(parentCode = "899999.SI")["data"]["total"].asInt())

        // 名称包含匹配
        val byName = queryClassify(name = "种植")["data"]
        assertEquals(1, byName["total"].asInt())
        assertEquals("801012.SI", byName["items"][0]["indexCode"].asText())

        // 指数代码精确匹配（股票列表点击某申万行业跳转定位用）：level + indexCode 命中单个节点
        val byIndexCode = queryClassify(level = "L2", indexCode = "801012.SI")["data"]
        assertEquals(1, byIndexCode["total"].asInt())
        assertEquals("种植业", byIndexCode["items"][0]["industryName"].asText())
        // 大小写不敏感；只传 indexCode 也可
        val byLowerIndexCode = queryClassify(indexCode = "801013.si")["data"]
        assertEquals(1, byLowerIndexCode["total"].asInt())
        assertEquals("种子", byLowerIndexCode["items"][0]["industryName"].asText())
        // 级别与指数代码不匹配 / 指数代码不存在 → 空分页
        assertEquals(0, queryClassify(level = "L1", indexCode = "801012.SI")["data"]["total"].asInt())
        assertEquals(0, queryClassify(indexCode = "899999.SI")["data"]["total"].asInt())

        // 分页：size=2 第 2 页 => 第 3、4 条（L2 的两个）
        val page2 = queryClassify(page = 2, size = 2)["data"]
        assertEquals(5, page2["total"].asInt())
        assertEquals(3, page2["pages"].asInt())
        assertEquals(listOf("801011.SI", "801012.SI"), page2["items"].map { it["indexCode"].asText() })

        // 分类路径：从目标节点沿 parent_code（上级 industry_code）回溯到根，含自身，顺序为 一级 → 二级 → 三级
        val l3Path = queryClassifyPath("801013.SI")["data"]
        assertEquals(
            listOf("801010.SI", "801012.SI", "801013.SI"),
            l3Path.map { it["indexCode"].asText() }
        )
        assertEquals(
            listOf("L1", "L2", "L3"),
            l3Path.map { it["level"].asText() }
        )
        assertEquals("农林牧渔", l3Path[0]["industryName"].asText())
        assertEquals("种植业", l3Path[1]["industryName"].asText())
        // 大小写不敏感；L2 节点只回溯到二级；L1 节点只有自身
        assertEquals(
            listOf("801010.SI", "801011.SI"),
            queryClassifyPath("801011.si")["data"].map { it["indexCode"].asText() }
        )
        assertEquals(
            listOf("801010.SI"),
            queryClassifyPath("801010.SI")["data"].map { it["indexCode"].asText() }
        )
        // 不存在返回空数组；缺参返回 400
        assertEquals(0, queryClassifyPath("899999.SI")["data"].size())
        assertEquals(400, queryClassifyPath(null)["code"].asInt())
        assertEquals(400, queryClassifyPath(" ")["code"].asInt())

        // 非法参数
        assertEquals(400, queryClassify(level = "LX")["code"].asInt())
        assertEquals(400, queryClassify(size = 0)["code"].asInt())
        assertEquals(400, queryClassify(size = 101)["code"].asInt())

        // 整表替换：第二次上游只回 2 个节点，旧节点必须被清掉（不是追加 / 残留）
        mockClassify(
            listOf(
                classifyItem("801010.SI", "农林牧渔", "L1", "110000"),
                classifyItem("801030.SI", "电力设备", "L1", "210000")
            ),
            total = 2
        )
        val sync2 = performJson(post("/api/v2/reptile/sync-industry-classify"))
        assertEquals(200, sync2["code"].asInt())
        assertEquals(2, sync2["data"]["saved"].asInt())
        assertEquals(2, countClassify())
        val afterReplace = queryClassify(level = "L1")["data"]
        assertEquals(listOf("801010.SI", "801030.SI"), afterReplace["items"].map { it["indexCode"].asText() })
    }

    // -------------------------------------------------------------------------
    // 成分股：同步 + 按行业查个股
    // -------------------------------------------------------------------------

    @Test
    fun `同步申万行业成分股并按一二三级行业代码查询个股`() {
        // 同步固定以 is_new=Y 调用上游
        Mockito.`when`(akshareClientV2.getIndustryMember(null, null, null, null, "Y"))
            .thenReturn(
                AkshareIndustryMemberData(
                    items = listOf(
                        memberItem("600519.SH", "贵州茅台", "801120.SI", "食品饮料", "801124.SI", "白酒Ⅱ", "801125.SI", "白酒Ⅲ"),
                        memberItem("000858.SZ", "五粮液", "801120.SI", "食品饮料", "801124.SI", "白酒Ⅱ", "801125.SI", "白酒Ⅲ"),
                        memberItem("601398.SH", "工商银行", "801780.SI", "银行", "801782.SI", "国有大型银行Ⅱ", "801783.SI", "国有大型银行Ⅲ"),
                        memberItem("300750.SZ", "宁德时代", "801730.SI", "电力设备", "801735.SI", "电池", "801737.SI", "锂电池"),
                        // 缺 ts_code 的脏数据 → 跳过
                        AkshareIndustryMemberItem(tsCode = "  ", name = "脏数据", l1Code = "801120.SI"),
                        // 同 (ts_code, l3_code, in_date) 重复 → 去重
                        memberItem("600519.SH", "贵州茅台", "801120.SI", "食品饮料", "801124.SI", "白酒Ⅱ", "801125.SI", "白酒Ⅲ")
                    ),
                    total = 6,
                    truncated = false
                )
            )

        val sync = performJson(post("/api/v2/reptile/sync-industry-member"))
        assertEquals(200, sync["code"].asInt())
        assertEquals(6, sync["data"]["total"].asInt())
        assertEquals(4, sync["data"]["saved"].asInt())
        assertEquals(2, sync["data"]["skipped"].asInt())
        assertEquals(4, countMember())
        // 上游确实只取了当前最新成分
        Mockito.verify(akshareClientV2).getIndustryMember(null, null, null, null, "Y")

        // 按一级行业查：食品饮料 → 2 只，按 ts_code 升序
        val byL1 = queryStocks(l1Code = "801120.SI")
        assertEquals(200, byL1["code"].asInt())
        assertEquals(2, byL1["data"]["total"].asInt())
        assertEquals(50, byL1["data"]["size"].asInt())
        assertEquals(listOf("000858.SZ", "600519.SH"), byL1["data"]["items"].map { it["tsCode"].asText() })
        val first = byL1["data"]["items"][0]
        assertEquals("五粮液", first["name"].asText())
        assertEquals("801120.SI", first["l1Code"].asText())
        assertEquals("食品饮料", first["l1Name"].asText())
        assertEquals("801124.SI", first["l2Code"].asText())
        assertEquals("白酒Ⅱ", first["l2Name"].asText())
        assertEquals("801125.SI", first["l3Code"].asText())
        assertEquals("白酒Ⅲ", first["l3Name"].asText())
        assertEquals("20211119", first["inDate"].asText())
        assertTrue(first["outDate"].isNull)
        assertEquals("Y", first["isNew"].asText())

        // 按二级 / 三级行业查
        assertEquals(2, queryStocks(l2Code = "801124.SI")["data"]["total"].asInt())
        assertEquals(2, queryStocks(l3Code = "801125.SI")["data"]["total"].asInt())
        // 一级 + 三级组合取交集
        assertEquals(2, queryStocks(l1Code = "801120.SI", l3Code = "801125.SI")["data"]["total"].asInt())
        // 单只
        val bank = queryStocks(l1Code = "801780.SI")["data"]
        assertEquals(1, bank["total"].asInt())
        assertEquals("601398.SH", bank["items"][0]["tsCode"].asText())
        assertEquals("国有大型银行Ⅲ", bank["items"][0]["l3Name"].asText())
        // 查不到 → 空分页而不是报错
        val none = queryStocks(l3Code = "899999.SI")["data"]
        assertEquals(0, none["total"].asInt())
        assertEquals(0, none["pages"].asInt())
        assertTrue(none["items"].isEmpty)

        // 分页
        val page2 = queryStocks(l1Code = "801120.SI", page = 2, size = 1)["data"]
        assertEquals(2, page2["total"].asInt())
        assertEquals(2, page2["pages"].asInt())
        assertEquals(listOf("600519.SH"), page2["items"].map { it["tsCode"].asText() })

        // 三个代码全不传 → 400
        assertEquals(400, queryStocks()["code"].asInt())

        // 快照替换：第二次上游数据里 600519.SH 换了三级行业、000858.SZ 不再出现（被调出）
        Mockito.`when`(akshareClientV2.getIndustryMember(null, null, null, null, "Y"))
            .thenReturn(
                AkshareIndustryMemberData(
                    items = listOf(
                        AkshareIndustryMemberItem(
                            tsCode = "600519.SH", name = "贵州茅台",
                            l1Code = "801120.SI", l1Name = "食品饮料",
                            l2Code = "801126.SI", l2Name = "其他酒类",
                            l3Code = "801128.SI", l3Name = "其他酒类Ⅲ",
                            inDate = "20261201", outDate = null, isNew = "Y"
                        )
                    ),
                    total = 1,
                    truncated = false
                )
            )
        val sync2 = performJson(post("/api/v2/reptile/sync-industry-member"))
        assertEquals(200, sync2["code"].asInt())
        assertEquals(1, countMember())
        val afterReplace = queryStocks(l1Code = "801120.SI")["data"]
        assertEquals(1, afterReplace["total"].asInt())
        assertEquals("600519.SH", afterReplace["items"][0]["tsCode"].asText())
        assertEquals("801128.SI", afterReplace["items"][0]["l3Code"].asText())
        // 旧的 000858.SZ 已随快照替换消失
        assertEquals(0, queryStocks(l3Code = "801125.SI")["data"]["total"].asInt())
    }

    // -------------------------------------------------------------------------
    // 任务创建 / 执行 / 空数据与截断保护
    // -------------------------------------------------------------------------

    @Test
    fun `申万行业快照任务创建执行且不推进水位`() {
        mockClassify(
            listOf(
                classifyItem("801010.SI", "农林牧渔", "L1", "110000", "0"),
                classifyItem("801011.SI", "林业", "L2", "110100", "110000")
            ),
            total = 2
        )
        Mockito.`when`(akshareClientV2.getIndustryMember(null, null, null, null, "Y"))
            .thenReturn(
                AkshareIndustryMemberData(
                    items = listOf(
                        memberItem("600519.SH", "贵州茅台", "801120.SI", "食品饮料", "801124.SI", "白酒Ⅱ", "801125.SI", "白酒Ⅲ")
                    ),
                    total = 1,
                    truncated = false
                )
            )

        // 创建单个申万行业任务：1 条明细 ALL，任务号前缀 SWI
        val created = createTask("IT-申万行业", "INDUSTRY")["data"]
        assertEquals(1, created["detailCount"].asInt())
        assertEquals("申万行业", created["taskTypeLabel"].asText())
        assertTrue(created["taskNo"].asText().startsWith("SWI"))
        val taskNo = created["taskNo"].asText()
        val bizKey = jdbcTemplate.queryForObject(
            "SELECT d.biz_key FROM sync_task_detail_v2 d JOIN sync_task_v2 t ON d.task_id = t.id WHERE t.task_no = ?",
            String::class.java, taskNo
        )
        assertEquals("ALL", bizKey)

        // 整表快照类不接受 startDate/endDate
        val withDate = createTask("IT-申万行业带日期", "INDUSTRY", "20250101", "20251231")
        assertEquals(400, withDate["code"].asInt())
        assertTrue(withDate["message"].asText().contains("不接受 startDate/endDate"))

        // 原两个拆分类型已合并移除，再传按未知类型 400
        assertEquals(400, createTask("IT-旧行业分类", "INDUSTRY_CLASSIFY")["code"].asInt())
        assertEquals(400, createTask("IT-旧行业成分", "INDUSTRY_MEMBER")["code"].asInt())

        // 执行任务 → SUCCESS：一条明细内分类树 + 成分股都落表，total 为两段之和，且不推进 checkpoint
        performJson(post("/api/v2/reptile/sync-task/start").param("taskNo", taskNo))
        val done = awaitStatus(taskNo, SyncTaskStatus.SUCCESS)
        assertEquals(1, done.successCount)
        assertEquals(0, done.failedCount)
        assertEquals(2, countClassify())
        assertEquals(1, countMember())
        assertEquals(3L, done.totalRows)
        assertEquals(3L, done.savedRows)
        assertEquals(0, countCheckpoint("INDUSTRY"))

        // 空快照保护：分类上游返回 0 行 → 明细 FAILED、任务 FAILED，原数据不被清空，也不再拉成分股
        mockClassify(emptyList(), total = 0)
        val emptyNo = createTask("IT-申万行业空", "INDUSTRY")["data"]["taskNo"].asText()
        performJson(post("/api/v2/reptile/sync-task/start").param("taskNo", emptyNo))
        val failed = awaitStatus(emptyNo, SyncTaskStatus.FAILED)
        assertEquals(1, failed.failedCount)
        assertEquals(2, countClassify())
        assertEquals(1, countMember())
        val errMsg = jdbcTemplate.queryForObject(
            "SELECT d.error_msg FROM sync_task_detail_v2 d JOIN sync_task_v2 t ON d.task_id = t.id WHERE t.task_no = ?",
            String::class.java, emptyNo
        )
        assertTrue(errMsg.contains("空申万行业分类"))

        // 成分股空快照保护：分类正常、成分空 → 任务 FAILED，成分表保留旧数据不被清空
        mockClassify(listOf(classifyItem("801010.SI", "农林牧渔", "L1", "110000")), total = 1)
        Mockito.`when`(akshareClientV2.getIndustryMember(null, null, null, null, "Y"))
            .thenReturn(AkshareIndustryMemberData(items = emptyList(), total = 0, truncated = false))
        val memberEmptyNo = createTask("IT-申万行业成分空", "INDUSTRY")["data"]["taskNo"].asText()
        performJson(post("/api/v2/reptile/sync-task/start").param("taskNo", memberEmptyNo))
        val memberFailed = awaitStatus(memberEmptyNo, SyncTaskStatus.FAILED)
        assertEquals(1, memberFailed.failedCount)
        assertEquals(1, countClassify())
        assertEquals(1, countMember())
        val memberErr = jdbcTemplate.queryForObject(
            "SELECT d.error_msg FROM sync_task_detail_v2 d JOIN sync_task_v2 t ON d.task_id = t.id WHERE t.task_no = ?",
            String::class.java, memberEmptyNo
        )
        assertTrue(memberErr.contains("空申万行业成分股"))

        // 截断保护：truncated=true → 单次接口返回 502，原数据不动
        Mockito.`when`(akshareClientV2.getIndustryClassify(null, null, null, null))
            .thenReturn(
                AkshareIndustryClassifyData(
                    items = listOf(classifyItem("801010.SI", "农林牧渔", "L1", "110000")),
                    total = 6000,
                    truncated = true
                )
            )
        val truncated = performJson(post("/api/v2/reptile/sync-industry-classify"))
        assertEquals(502, truncated["code"].asInt())
        assertTrue(truncated["message"].asText().contains("触及上游单次上限"))
        assertEquals(1, countClassify())
    }

    // -------------------------------------------------------------------------
    // 辅助
    // -------------------------------------------------------------------------

    private fun classifyItem(
        indexCode: String?,
        industryName: String?,
        level: String?,
        industryCode: String? = null,
        parentCode: String? = null,
        isPub: String? = "Y"
    ) = AkshareIndustryClassifyItem(
        indexCode = indexCode,
        industryName = industryName,
        level = level,
        industryCode = industryCode,
        parentCode = parentCode,
        isPub = isPub
    )

    private fun memberItem(
        tsCode: String,
        name: String,
        l1Code: String,
        l1Name: String,
        l2Code: String,
        l2Name: String,
        l3Code: String,
        l3Name: String,
        inDate: String = "20211119",
        outDate: String? = null,
        isNew: String = "Y"
    ) = AkshareIndustryMemberItem(
        tsCode = tsCode, name = name,
        l1Code = l1Code, l1Name = l1Name,
        l2Code = l2Code, l2Name = l2Name,
        l3Code = l3Code, l3Name = l3Name,
        inDate = inDate, outDate = outDate, isNew = isNew
    )

    private fun defaultClassifyItems() = listOf(
        classifyItem("801010.SI", "农林牧渔", "L1", "110000", "0"),
        // 真实上游 index_classify 的 parent_code 是上级的 industry_code（110000/110200），不是上级 index_code
        classifyItem("801011.SI", "林业", "L2", "110100", "110000"),
        classifyItem("801012.SI", "种植业", "L2", "110200", "110000"),
        classifyItem("801013.SI", "种子", "L3", "110201", "110200"),
        classifyItem("801020.SI", "基础化工", "L1", "210000", "0"),
        // 以下 3 条应被跳过：缺 index_code / 缺 industry_name / 重复 index_code
        classifyItem(null, "无代码行业", "L1"),
        classifyItem("801030.SI", "  ", "L2", parentCode = "110000"),
        classifyItem("801010.SI", "农林牧渔重复", "L1", "110000")
    )

    private fun mockClassify(items: List<AkshareIndustryClassifyItem>, total: Int) {
        Mockito.`when`(akshareClientV2.getIndustryClassify(null, null, null, null))
            .thenReturn(AkshareIndustryClassifyData(items = items, total = total, truncated = false))
    }

    private fun countClassify(): Int =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM stock_industry_classify_v2", Int::class.java) ?: 0

    private fun countMember(): Int =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM stock_industry_member_v2", Int::class.java) ?: 0

    private fun countCheckpoint(dataType: String): Int =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sync_checkpoint_v2 WHERE data_type = ? AND scope_key = 'ALL'",
            Int::class.java, dataType
        ) ?: 0

    private fun queryClassify(
        level: String? = null,
        parentCode: String? = null,
        name: String? = null,
        indexCode: String? = null,
        page: Int? = null,
        size: Int? = null
    ): JsonNode {
        val req = get("/api/v2/reptile/industry/classify")
        level?.let { req.param("level", it) }
        parentCode?.let { req.param("parentCode", it) }
        name?.let { req.param("name", it) }
        indexCode?.let { req.param("indexCode", it) }
        page?.let { req.param("page", it.toString()) }
        size?.let { req.param("size", it.toString()) }
        return performJson(req)
    }

    private fun queryClassifyPath(indexCode: String?): JsonNode {
        val req = get("/api/v2/reptile/industry/classify/path")
        indexCode?.let { req.param("indexCode", it) }
        return performJson(req)
    }

    private fun queryStocks(
        l1Code: String? = null,
        l2Code: String? = null,
        l3Code: String? = null,
        page: Int? = null,
        size: Int? = null
    ): JsonNode {
        val req = get("/api/v2/reptile/industry/stocks")
        l1Code?.let { req.param("l1Code", it) }
        l2Code?.let { req.param("l2Code", it) }
        l3Code?.let { req.param("l3Code", it) }
        page?.let { req.param("page", it.toString()) }
        size?.let { req.param("size", it.toString()) }
        return performJson(req)
    }

    private fun createTask(
        name: String?,
        type: String?,
        start: String? = null,
        end: String? = null
    ): JsonNode {
        val req = post("/api/v2/reptile/sync-task/create")
        name?.let { req.param("taskName", it) }
        type?.let { req.param("taskType", it) }
        start?.let { req.param("startDate", it) }
        end?.let { req.param("endDate", it) }
        return performJson(req)
    }

    private fun performJson(request: MockHttpServletRequestBuilder): JsonNode {
        val result = mockMvc.perform(request).andExpect(status().isOk).andReturn()
        return objectMapper.readTree(result.response.getContentAsString(StandardCharsets.UTF_8))
    }

    private fun awaitStatus(taskNo: String, vararg expected: SyncTaskStatus, timeoutMs: Long = 8000): com.example.StocktKtService.model.reptilecallv2.task.SyncTaskSnapshot {
        val wanted = expected.map { it.name }.toSet()
        val deadline = System.currentTimeMillis() + timeoutMs
        var last = syncTaskService.snapshot(taskNo)
        while (last.status !in wanted && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
            last = syncTaskService.snapshot(taskNo)
        }
        assertTrue(last.status in wanted, "等待任务状态超时: taskNo=$taskNo 期望=$wanted 实际=${last.status}")
        return last
    }
}
