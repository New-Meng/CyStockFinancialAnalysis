package com.example.StocktKtService

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.model.reptilecallv2.SyncTaskDetailStatus
import com.example.StocktKtService.model.reptilecallv2.SyncTaskSnapshot
import com.example.StocktKtService.model.reptilecallv2.SyncTaskStatus
import com.example.StocktKtService.service.reptilecallv2.ShareOutBonusSyncService
import com.example.StocktKtService.service.reptilecallv2.ShareholderTotalSyncService
import com.example.StocktKtService.service.reptilecallv2.StockCodeNameSyncService
import com.example.StocktKtService.service.reptilecallv2.StockIndicatorSyncService
import com.example.StocktKtService.service.reptilecallv2.StockPriceSyncService
import com.example.StocktKtService.service.reptilecallv2.SyncTaskService
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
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
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 全量同步任务 v2 的接口级验证（真实 MySQL + Mock 掉 5 个上游同步 service，不真打 tushare）。
 *
 * 覆盖：
 *  - 创建校验与明细展开（工作日 / 季度末 / 按股票）
 *  - 成功执行：状态流转 + 计数 + 水位推进
 *  - 失败执行：失败明细记录 → retry 新建重跑任务（只拷失败明细）→ 重跑成功推进水位
 *  - 暂停 / 续跑：当前明细跑完即停，未执行明细保留，再次 start 继续
 *  - 空结果 EMPTY 不算失败
 *
 * 测试隔离：任务名统一 IT- 前缀，@AfterEach 删除对应任务/明细并恢复 checkpoint 表原状。
 */
@SpringBootTest(properties = ["stock.sync.task.interval-seconds=0"])
@AutoConfigureMockMvc
class SyncTaskApiTest {

    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    lateinit var syncTaskService: SyncTaskService

    @MockBean
    lateinit var stockCodeNameSyncService: StockCodeNameSyncService

    @MockBean
    lateinit var stockIndicatorSyncService: StockIndicatorSyncService

    @MockBean
    lateinit var stockPriceSyncService: StockPriceSyncService

    @MockBean
    lateinit var shareholderTotalSyncService: ShareholderTotalSyncService

    @MockBean
    lateinit var shareOutBonusSyncService: ShareOutBonusSyncService

    private var savedCheckpoints: List<Map<String, Any?>> = emptyList()

    @BeforeEach
    fun captureCheckpoints() {
        savedCheckpoints = jdbcTemplate.queryForList(
            "SELECT data_type, scope_key, cursor_name, cursor_date, last_success_at, last_task_id FROM sync_checkpoint_v2"
        )
    }

    @AfterEach
    fun cleanup() {
        jdbcTemplate.update(
            "DELETE d FROM sync_task_detail_v2 d JOIN sync_task_v2 t ON d.task_id = t.id WHERE t.task_name LIKE 'IT-%'"
        )
        jdbcTemplate.update("DELETE FROM sync_task_v2 WHERE task_name LIKE 'IT-%'")
        jdbcTemplate.update("DELETE FROM stock_code_name_v2 WHERE ts_code = 'IT000001.SH'")
        // 恢复检查点快照：避免测试推进的水位污染开发库里的基线
        jdbcTemplate.update("DELETE FROM sync_checkpoint_v2")
        savedCheckpoints.forEach { row ->
            jdbcTemplate.update(
                "INSERT INTO sync_checkpoint_v2 (data_type, scope_key, cursor_name, cursor_date, last_success_at, last_task_id) " +
                    "VALUES (?, ?, ?, ?, ?, ?)",
                row["data_type"], row["scope_key"], row["cursor_name"],
                row["cursor_date"], row["last_success_at"], row["last_task_id"]
            )
        }
    }

    // -------------------------------------------------------------------------
    // 创建与校验 / 明细展开
    // -------------------------------------------------------------------------

    @Test
    fun `创建任务入参校验与不同任务类型的明细展开`() {
        // 缺任务名 / 缺类型 / 未知类型
        assertEquals(400, create(null, "STOCK_BASIC")["code"].asInt())
        assertEquals(400, create("IT-缺类型", null)["code"].asInt())
        val unknown = create("IT-乱类型", "FOO")
        assertEquals(400, unknown["code"].asInt())
        assertTrue(unknown["message"].asText().contains("SHAREHOLDER_TOTAL"))

        // 股东户数不接受时间参数
        val shareholderWithDate = create("IT-股东带日期", "SHAREHOLDER_TOTAL", "20250101", "20251231")
        assertEquals(400, shareholderWithDate["code"].asInt())
        assertTrue(shareholderWithDate["message"].asText().contains("不接受 startDate/endDate"))

        // 开始晚于结束
        val reversed = create("IT-倒挂", "PRICE_DAILY", "20250201", "20250101")
        assertEquals(400, reversed["code"].asInt())
        assertTrue(reversed["message"].asText().contains("不能晚于"))

        // 非法日期格式
        val badDate = create("IT-坏日期", "PRICE_DAILY", "2025-01-01", "20250102")
        assertEquals(400, badDate["code"].asInt())
        assertTrue(badDate["message"].asText().contains("YYYYMMDD"))

        // 每日指标：按工作日展开（2026-01-05 周一 ~ 01-09 周五 = 5 个工作日）
        val price = create("IT-每日指标-窗口", "PRICE_DAILY", "20260105", "20260109")
        assertEquals(200, price["code"].asInt())
        val priceData = price["data"]
        assertEquals("PENDING", priceData["status"].asText())
        assertEquals("PRICE_DAILY", priceData["taskType"].asText())
        assertEquals("每日指标", priceData["taskTypeLabel"].asText())
        assertEquals(5, priceData["detailCount"].asInt())
        assertEquals(5, priceData["pendingCount"].asInt())
        assertTrue(priceData["taskNo"].asText().startsWith("PRC"))
        assertNull(priceData["startedAt"].textValue())
        assertNotNull(priceData["createdAt"].textValue())

        val priceKeys = jdbcTemplate.queryForList(
            "SELECT d.biz_key FROM sync_task_detail_v2 d JOIN sync_task_v2 t ON d.task_id = t.id " +
                "WHERE t.task_name = 'IT-每日指标-窗口' ORDER BY d.biz_key",
            String::class.java
        )
        assertEquals(
            listOf("DATE:20260105", "DATE:20260106", "DATE:20260107", "DATE:20260108", "DATE:20260109"),
            priceKeys
        )

        // 关键指标：按季度末展开（2025 全年 = 4 期），data_end_date 是最后报告期末而不是今天
        val indicator = create("IT-关键指标-窗口", "FINANCIAL_INDICATOR", "20250101", "20251231")
        assertEquals(200, indicator["code"].asInt())
        val indicatorData = indicator["data"]
        assertEquals(4, indicatorData["detailCount"].asInt())
        assertEquals("2025-03-31", indicatorData["dataStartDate"].asText())
        assertEquals("2025-12-31", indicatorData["dataEndDate"].asText())
        val indicatorKeys = jdbcTemplate.queryForList(
            "SELECT d.biz_key FROM sync_task_detail_v2 d JOIN sync_task_v2 t ON d.task_id = t.id " +
                "WHERE t.task_name = 'IT-关键指标-窗口' ORDER BY d.biz_key",
            String::class.java
        )
        assertEquals(
            listOf("PERIOD:20250331", "PERIOD:20250630", "PERIOD:20250930", "PERIOD:20251231"),
            indicatorKeys
        )

        // 关键指标不传日期：默认从 20150101 到至今（首期必为 2015-03-31，第一期是季度末）
        val indicatorDefault = create("IT-关键指标-默认窗口", "FINANCIAL_INDICATOR")
        assertEquals(200, indicatorDefault["code"].asInt())
        assertEquals("2015-03-31", indicatorDefault["data"]["dataStartDate"].asText())
        assertTrue(indicatorDefault["data"]["detailCount"].asInt() >= 40)
        val defaultParams = objectMapper.readTree(
            jdbcTemplate.queryForObject(
                "SELECT params_json FROM sync_task_v2 WHERE task_name = 'IT-关键指标-默认窗口'", String::class.java
            )
        )
        assertEquals("20150101", defaultParams["startDate"].asText())
        assertEquals(LocalDate.now().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE), defaultParams["endDate"].asText())

        // 历史股东户数：按股票逐只展开，明细数 = stock_code_name_v2 行数，biz_key 形如 TS:xxxxxx.XX
        // 库可能被清空，先塞一只测试股票保证展开可验证（@AfterEach 清理）
        jdbcTemplate.update(
            "INSERT INTO stock_code_name_v2 (ts_code, symbol, name) VALUES ('IT000001.SH', 'IT000001', 'IT测试股') " +
                "ON DUPLICATE KEY UPDATE ts_code = ts_code"
        )
        val stockCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM stock_code_name_v2", Long::class.java)!!
        val shareholder = create("IT-股东户数-展开", "SHAREHOLDER_TOTAL")
        assertEquals(200, shareholder["code"].asInt())
        assertEquals(stockCount.toInt(), shareholder["data"]["detailCount"].asInt())
        val firstKey = jdbcTemplate.queryForObject(
            "SELECT d.biz_key FROM sync_task_detail_v2 d JOIN sync_task_v2 t ON d.task_id = t.id " +
                "WHERE t.task_name = 'IT-股东户数-展开' ORDER BY d.id LIMIT 1", String::class.java
        )
        assertTrue(firstKey!!.startsWith("TS:"))
    }

    // -------------------------------------------------------------------------
    // 成功：状态流转 + 计数 + 水位推进
    // -------------------------------------------------------------------------

    @Test
    fun `基础信息任务成功执行并推进checkpoint`() {
        Mockito.`when`(stockCodeNameSyncService.syncStockList())
            .thenReturn(SyncResult(total = 5500, saved = 5490, skipped = 10, batches = 11, costMs = 1200))

        val created = create("IT-基础信息成功", "STOCK_BASIC")["data"]
        val taskNo = created["taskNo"].asText()
        assertEquals(1, created["detailCount"].asInt())

        val startBody = performJson(post("/api/v2/reptile/sync-task/start").param("taskNo", taskNo))
        assertEquals(200, startBody["code"].asInt())
        assertTrue(startBody["data"]["status"].asText() in setOf("RUNNING", "SUCCESS"))

        val done = awaitStatus(taskNo, SyncTaskStatus.SUCCESS)
        assertEquals(1, done.detailCount)
        assertEquals(1, done.successCount)
        assertEquals(0, done.emptyCount)
        assertEquals(0, done.failedCount)
        assertEquals(0, done.pendingCount)
        assertEquals(5500L, done.totalRows)
        assertEquals(5490L, done.savedRows)
        assertEquals(10L, done.skippedRows)
        assertEquals(1, done.attemptCount)
        assertNotNull(done.finishedAt)
        assertNull(done.errorMsg)

        // status 接口返回同样快照
        val statusBody = performJson(get("/api/v2/reptile/sync-task/status").param("taskNo", taskNo))
        assertEquals(200, statusBody["code"].asInt())
        assertEquals("SUCCESS", statusBody["data"]["status"].asText())
        assertEquals(5490, statusBody["data"]["savedRows"].asInt())
        assertEquals("股票基础信息", statusBody["data"]["taskTypeLabel"].asText())

        // failed-details 对成功任务为空页
        val failedBody = performJson(get("/api/v2/reptile/sync-task/failed-details").param("taskNo", taskNo))
        assertEquals(200, failedBody["code"].asInt())
        assertEquals(0, failedBody["data"]["total"].asInt())
        assertEquals(0, failedBody["data"]["items"].size())

        // 成功任务的明细状态与检查点
        val detailStatus = jdbcTemplate.queryForObject(
            "SELECT d.status FROM sync_task_detail_v2 d JOIN sync_task_v2 t ON d.task_id = t.id " +
                "WHERE t.task_no = ?", String::class.java, taskNo
        )
        assertEquals(SyncTaskDetailStatus.SUCCESS.name, detailStatus)
        val cursorDate = jdbcTemplate.queryForObject(
            "SELECT DATE_FORMAT(cursor_date, '%Y-%m-%d') FROM sync_checkpoint_v2 " +
                "WHERE data_type = 'STOCK_BASIC' AND scope_key = 'ALL'", String::class.java
        )
        assertEquals(LocalDate.now().toString(), cursorDate)
        val cursorName = jdbcTemplate.queryForObject(
            "SELECT cursor_name FROM sync_checkpoint_v2 WHERE data_type = 'STOCK_BASIC' AND scope_key = 'ALL'",
            String::class.java
        )
        assertEquals("SNAPSHOT", cursorName)

        // 已成功任务不能再次 start，也没有失败明细可重跑
        val startAgain = performJson(post("/api/v2/reptile/sync-task/start").param("taskNo", taskNo))
        assertEquals(400, startAgain["code"].asInt())
        val retrySuccess = performJson(post("/api/v2/reptile/sync-task/retry").param("taskNo", taskNo))
        assertEquals(400, retrySuccess["code"].asInt())
        assertTrue(retrySuccess["message"].asText().contains("没有失败明细"))
    }

    // -------------------------------------------------------------------------
    // 失败 → 失败明细 → 重跑任务 → 成功
    // -------------------------------------------------------------------------

    @Test
    fun `任务失败记录失败明细并按任务号重跑`() {
        Mockito.`when`(stockCodeNameSyncService.syncStockList())
            .thenThrow(BizException.upstreamError("模拟上游超时"))

        val created = create("IT-基础信息失败", "STOCK_BASIC")["data"]
        val originNo = created["taskNo"].asText()
        val originId = created["id"].asLong()

        performJson(post("/api/v2/reptile/sync-task/start").param("taskNo", originNo))
        val failed = awaitStatus(originNo, SyncTaskStatus.FAILED)
        assertEquals(1, failed.detailCount)
        assertEquals(0, failed.successCount)
        assertEquals(1, failed.failedCount)
        assertEquals(0, failed.pendingCount)
        assertNotNull(failed.finishedAt)
        assertTrue(failed.errorMsg.orEmpty().contains("1 条明细失败"))
        // 失败任务不推进水位
        val checkpointRows = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sync_checkpoint_v2 WHERE data_type = 'STOCK_BASIC'", Int::class.java
        )
        assertEquals(0, checkpointRows)

        // 失败明细接口：能定位到是哪条、什么错误
        val failedPage = performJson(get("/api/v2/reptile/sync-task/failed-details").param("taskNo", originNo))
        assertEquals(200, failedPage["code"].asInt())
        val failedData = failedPage["data"]
        assertEquals(1, failedData["total"].asInt())
        assertEquals(1, failedData["page"].asInt())
        assertEquals(20, failedData["size"].asInt())
        assertEquals(1, failedData["pages"].asInt())
        val item = failedData["items"][0]
        assertEquals("ALL", item["bizKey"].asText())
        assertEquals("模拟上游超时", item["errorMsg"].asText())
        assertEquals(1, item["attemptCount"].asInt())
        assertNull(item["tsCode"].textValue())

        // 失败明细分页：超出页数返回空 items，total 不变；非法页码/条数 400
        val failedPage2 = performJson(
            get("/api/v2/reptile/sync-task/failed-details").param("taskNo", originNo)
                .param("page", "2").param("size", "1")
        )
        assertEquals(1, failedPage2["data"]["total"].asInt())
        assertEquals(2, failedPage2["data"]["page"].asInt())
        assertEquals(1, failedPage2["data"]["size"].asInt())
        assertTrue(failedPage2["data"]["items"].isEmpty)
        val badFailedPage = performJson(
            get("/api/v2/reptile/sync-task/failed-details").param("taskNo", originNo).param("page", "0")
        )
        assertEquals(400, badFailedPage["code"].asInt())

        // 重跑：新任务号、retryOfTaskId 指向原任务、只拷失败明细
        val retryBody = performJson(post("/api/v2/reptile/sync-task/retry").param("taskNo", originNo))
        assertEquals(200, retryBody["code"].asInt())
        val retryData = retryBody["data"]
        val retryNo = retryData["taskNo"].asText()
        assertEquals("PENDING", retryData["status"].asText())
        assertEquals(originId, retryData["retryOfTaskId"].asLong())
        assertEquals(1, retryData["detailCount"].asInt())
        assertTrue(retryNo != originNo)
        assertTrue(retryData["taskName"].asText().endsWith("（重跑）"))
        assertTrue(retryNo.startsWith("STK"))

        // 重跑任务还没开始，原任务保持不变（审计记录不被改写）
        val originStillFailed = jdbcTemplate.queryForObject(
            "SELECT status FROM sync_task_v2 WHERE task_no = ?", String::class.java, originNo
        )
        assertEquals("FAILED", originStillFailed)

        // 这次上游恢复，重跑成功
        Mockito.reset(stockCodeNameSyncService)
        Mockito.`when`(stockCodeNameSyncService.syncStockList())
            .thenReturn(SyncResult(total = 5500, saved = 5500, skipped = 0, batches = 11, costMs = 900))
        performJson(post("/api/v2/reptile/sync-task/start").param("taskNo", retryNo))
        val retryDone = awaitStatus(retryNo, SyncTaskStatus.SUCCESS, SyncTaskStatus.PARTIAL_SUCCESS)
        assertEquals(SyncTaskStatus.SUCCESS.name, retryDone.status)
        assertEquals(1, retryDone.successCount)
        assertEquals(5500L, retryDone.savedRows)

        // 重跑任务继承原任务窗口推进水位，且 last_task_id 是重跑任务
        val lastTaskId = jdbcTemplate.queryForObject(
            "SELECT last_task_id FROM sync_checkpoint_v2 WHERE data_type = 'STOCK_BASIC' AND scope_key = 'ALL'",
            Long::class.java
        )
        assertEquals(retryDone.id, lastTaskId)

        // 列表接口可按类型/状态查到任务（分页出参）
        val listBody = performJson(
            get("/api/v2/reptile/sync-task/list").param("taskType", "STOCK_BASIC").param("size", "100")
        )
        assertEquals(200, listBody["code"].asInt())
        val listData = listBody["data"]
        assertTrue(listData["total"].asLong() >= 2L)
        assertEquals(1, listData["page"].asInt())
        assertEquals(100, listData["size"].asInt())
        assertEquals((listData["total"].asLong() + 99) / 100, listData["pages"].asLong())
        val taskNos = listData["items"].map { it["taskNo"].asText() }
        assertTrue(taskNos.contains(originNo))
        assertTrue(taskNos.contains(retryNo))
        assertTrue(listData["items"].size() <= 100)
    }

    // -------------------------------------------------------------------------
    // 暂停 / 续跑
    // -------------------------------------------------------------------------

    @Test
    fun `任务暂停后保留未执行明细并可续跑`() {
        val firstStarted = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        Mockito.doAnswer { invocation ->
            val tradeDate = invocation.arguments[1] as? String
            if (tradeDate == "20261221") {
                firstStarted.countDown()
                // 模拟一条明细正在调用上游；等测试点完暂停再放行
                releaseFirst.await(5, TimeUnit.SECONDS)
            }
            SyncResult(total = 10, saved = 10, skipped = 0, batches = 1, costMs = 5)
        }.`when`(stockPriceSyncService)
            .syncStockPrice(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any())

        try {
            val created = create("IT-每日指标-暂停", "PRICE_DAILY", "20261221", "20261222")["data"]
            val taskNo = created["taskNo"].asText()
            assertEquals(2, created["detailCount"].asInt())

            performJson(post("/api/v2/reptile/sync-task/start").param("taskNo", taskNo))
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS), "第一条明细应已开始执行")

            // 执行中暂停：立即返回 pausePending=true，状态仍 RUNNING（当前明细还没跑完）
            val pauseBody = performJson(post("/api/v2/reptile/sync-task/pause").param("taskNo", taskNo))
            assertEquals(200, pauseBody["code"].asInt())
            assertEquals("RUNNING", pauseBody["data"]["status"].asText())
            assertEquals(true, pauseBody["data"]["pausePending"].asBoolean())

            // 放行当前明细，任务应停在 PAUSED
            releaseFirst.countDown()
            val paused = awaitStatus(taskNo, SyncTaskStatus.PAUSED)
            assertEquals(1, paused.successCount)
            assertEquals(0, paused.failedCount)
            assertEquals(1, paused.pendingCount)
            assertEquals(1, paused.attemptCount)
            assertNull(paused.finishedAt)

            val detailStatuses = jdbcTemplate.queryForList(
                "SELECT d.status FROM sync_task_detail_v2 d JOIN sync_task_v2 t ON d.task_id = t.id " +
                    "WHERE t.task_no = ? ORDER BY d.id", String::class.java, taskNo
            )
            assertEquals(
                listOf(SyncTaskDetailStatus.SUCCESS.name, SyncTaskDetailStatus.PENDING.name),
                detailStatuses
            )

            // 再次 start 原任务续跑：只跑剩下的那条，任务号不变
            val startAgain = performJson(post("/api/v2/reptile/sync-task/start").param("taskNo", taskNo))
            assertEquals(200, startAgain["code"].asInt())
            val done = awaitStatus(taskNo, SyncTaskStatus.SUCCESS)
            assertEquals(2, done.successCount)
            assertEquals(0, done.pendingCount)
            assertEquals(2, done.attemptCount)
            assertEquals(20L, done.savedRows)
            assertEquals(taskNo, done.taskNo)

            // 相同的两条明细确实各只执行一次（续跑没有重跑第一条）
            assertEquals(2, done.successCount)
        } finally {
            releaseFirst.countDown()
        }
    }

    // -------------------------------------------------------------------------
    // 空结果：EMPTY 不算失败
    // -------------------------------------------------------------------------

    @Test
    fun `上游正常返回0行记EMPTY并视为成功`() {
        Mockito.`when`(stockPriceSyncService.syncStockPrice(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any()))
            .thenReturn(SyncResult(total = 0, saved = 0, skipped = 0, batches = 0, costMs = 3))

        val created = create("IT-每日指标-空结果", "PRICE_DAILY", "20260105", "20260105")["data"]
        val taskNo = created["taskNo"].asText()
        assertEquals(1, created["detailCount"].asInt())

        performJson(post("/api/v2/reptile/sync-task/start").param("taskNo", taskNo))
        val done = awaitStatus(taskNo, SyncTaskStatus.SUCCESS)
        assertEquals(0, done.successCount)
        assertEquals(1, done.emptyCount)
        assertEquals(0, done.failedCount)
        assertEquals(0, done.pendingCount)
        assertEquals(0L, done.savedRows)

        val detailStatus = jdbcTemplate.queryForObject(
            "SELECT d.status FROM sync_task_detail_v2 d JOIN sync_task_v2 t ON d.task_id = t.id WHERE t.task_no = ?",
            String::class.java, taskNo
        )
        assertEquals(SyncTaskDetailStatus.EMPTY.name, detailStatus)
    }

    // -------------------------------------------------------------------------
    // 列表按创建时间段过滤
    // -------------------------------------------------------------------------

    @Test
    fun `列表接口支持按创建时间段过滤`() {
        val taskA = create("IT-列表时间-A", "STOCK_BASIC")["data"]["taskNo"].asText()
        val taskB = create("IT-列表时间-B", "STOCK_BASIC")["data"]["taskNo"].asText()
        val taskC = create("IT-列表时间-C", "STOCK_BASIC")["data"]["taskNo"].asText()
        // 默认创建时间都在同一秒，手动改成 3 个不同时间来验证区间与边界
        jdbcTemplate.update("UPDATE sync_task_v2 SET created_at = ? WHERE task_no = ?", "2026-11-01 10:00:00", taskA)
        jdbcTemplate.update("UPDATE sync_task_v2 SET created_at = ? WHERE task_no = ?", "2026-11-02 23:30:00", taskB)
        jdbcTemplate.update("UPDATE sync_task_v2 SET created_at = ? WHERE task_no = ?", "2026-11-03 00:00:00", taskC)

        // 只传日期：endTime 覆盖当天全天（B 在 23:30 仍应命中）
        val dayOnly = listPage("2026-11-02", "2026-11-02")
        assertEquals(200, dayOnly["code"].asInt())
        assertEquals(listOf(taskB), dayOnly["data"]["items"].map { it["taskNo"].asText() })

        // 只传开始时间
        val fromDay = listPage("2026-11-03", null)
        assertEquals(listOf(taskC), fromDay["data"]["items"].map { it["taskNo"].asText() })

        // 只传结束时间（日期）→ 覆盖到 11-01 23:59:59
        val toDay = listPage(null, "2026-11-01")
        assertEquals(listOf(taskA), toDay["data"]["items"].map { it["taskNo"].asText() })

        // 精确到秒，闭区间：起止都是 23:30:00 应命中 B；提前一秒则排除 B
        val exact = listPage("2026-11-02 23:30:00", "2026-11-02 23:30:00")
        assertEquals(listOf(taskB), exact["data"]["items"].map { it["taskNo"].asText() })
        val beforeB = listPage("2026-11-02 00:00:00", "2026-11-02 23:29:59")
        assertTrue(beforeB["data"]["items"].isEmpty)

        // 紧凑日期格式 YYYYMMDD 与日期时间格式都支持
        val compact = listPage("20261102", "20261103")
        assertEquals(listOf(taskC, taskB), compact["data"]["items"].map { it["taskNo"].asText() })
        val spaced = listPage("2026-11-01 00:00:00", "2026-11-03 12:00:00")
        assertEquals(listOf(taskC, taskB, taskA), spaced["data"]["items"].map { it["taskNo"].asText() })

        // 分页：时间范围内共 3 条，size=2 → 第 1 页 C/B，第 2 页 A，第 3 页空
        val page1 = listPage("2026-11-01", "2026-11-03", page = 1, size = 2)
        val page1Data = page1["data"]
        assertEquals(3, page1Data["total"].asInt())
        assertEquals(1, page1Data["page"].asInt())
        assertEquals(2, page1Data["size"].asInt())
        assertEquals(2, page1Data["pages"].asInt())
        assertEquals(listOf(taskC, taskB), page1Data["items"].map { it["taskNo"].asText() })
        val page2 = listPage("2026-11-01", "2026-11-03", page = 2, size = 2)
        assertEquals(3, page2["data"]["total"].asInt())
        assertEquals(listOf(taskA), page2["data"]["items"].map { it["taskNo"].asText() })
        val page3 = listPage("2026-11-01", "2026-11-03", page = 3, size = 2)
        assertTrue(page3["data"]["items"].isEmpty)
        val defaultPage = listPage(null, null, page = null, size = null)
        assertEquals(1, defaultPage["data"]["page"].asInt())
        assertEquals(20, defaultPage["data"]["size"].asInt())

        // 非法分页参数 → 400
        val badPage = listPage(null, null, page = 0, size = 10)
        assertEquals(400, badPage["code"].asInt())
        assertTrue(badPage["message"].asText().contains("page"))
        val badSize = listPage(null, null, page = 1, size = 101)
        assertEquals(400, badSize["code"].asInt())
        assertTrue(badSize["message"].asText().contains("size"))

        // 非法格式 / 开始晚于结束 → 400
        val badFormat = listPage("2026/11/01", null)
        assertEquals(400, badFormat["code"].asInt())
        assertTrue(badFormat["message"].asText().contains("startTime"))
        val reversed = listPage("2026-11-03", "2026-11-01")
        assertEquals(400, reversed["code"].asInt())
        assertTrue(reversed["message"].asText().contains("不能晚于"))
    }

    // -------------------------------------------------------------------------
    // helpers
    // -------------------------------------------------------------------------

    private fun listPage(
        start: String?,
        end: String?,
        page: Int? = null,
        size: Int? = 100,
        type: String = "STOCK_BASIC"
    ): JsonNode {
        val req = get("/api/v2/reptile/sync-task/list").param("taskType", type)
        start?.let { req.param("startTime", it) }
        end?.let { req.param("endTime", it) }
        page?.let { req.param("page", it.toString()) }
        size?.let { req.param("size", it.toString()) }
        return performJson(req)
    }

    private fun create(name: String?, type: String?, start: String? = null, end: String? = null): JsonNode {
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

    private fun awaitStatus(taskNo: String, vararg expected: SyncTaskStatus, timeoutMs: Long = 8000): SyncTaskSnapshot {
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
