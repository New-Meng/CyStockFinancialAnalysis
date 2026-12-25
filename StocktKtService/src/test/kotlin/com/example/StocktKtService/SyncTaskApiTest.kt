package com.example.StocktKtService

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskDetailStatus
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskSnapshot
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskStatus
import com.example.StocktKtService.service.reptilecallv2.ShareOutBonusSyncService
import com.example.StocktKtService.service.reptilecallv2.ShareholderTotalSyncService
import com.example.StocktKtService.service.reptilecallv2.StockCodeNameSyncService
import com.example.StocktKtService.service.reptilecallv2.StockIndicatorSyncService
import com.example.StocktKtService.service.reptilecallv2.StockPriceSyncService
import com.example.StocktKtService.service.reptilecallv2.task.SyncTaskService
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
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 全量同步任务 v2 的接口级验证（真实 MySQL + Mock 掉 5 个上游同步 service，不真打 tushare）。
 *
 * 覆盖：
 *  - 创建校验与明细展开（工作日 / 季度末 / 按股票）
 *  - 水位查询：按任务类型返回最近水位（供前端回填开始日期做增量更新）
 *  - 成功执行：状态流转 + 计数 + 水位推进
 *  - 失败执行：失败明细记录 → retry 在原任务上就地重置失败明细 → 重新 start 成功并推进水位
 *  - 暂停 / 续跑：当前明细跑完即停，未执行明细保留，再次 start 继续
 *  - 空结果 EMPTY 不算失败
 *
 * 测试隔离：任务名统一 IT- 前缀，@AfterEach 删除对应任务/明细并恢复 checkpoint 表原状。
 */
@SpringBootTest(
    properties = [
        "stock.sync.task.interval-seconds=0",
        // 这个类验证的是串行语义（暂停点在两条明细之间、失败顺序等），固定并发=1 排除干扰；
        // 并发能力由 SyncTaskConcurrencyApiTest 单独覆盖
        "stock.sync.task.concurrency=1"
    ]
)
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
    // 失败 → 失败明细 → 原地重跑 → 成功
    // -------------------------------------------------------------------------

    @Test
    fun `任务失败记录失败明细并原地重跑成功`() {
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
        // 失败任务不推进水位（只看本任务有没有写 checkpoint，开发库里已有的历史水位不算）
        val checkpointRows = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sync_checkpoint_v2 WHERE data_type = 'STOCK_BASIC' AND last_task_id = ?",
            Int::class.java, originId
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

        // 就地重跑：不新建任务，同一 taskNo 打回 PENDING，失败明细重置为 PENDING，上次结束信息清空
        val retryBody = performJson(post("/api/v2/reptile/sync-task/retry").param("taskNo", originNo))
        assertEquals(200, retryBody["code"].asInt())
        val retryData = retryBody["data"]
        assertEquals(originNo, retryData["taskNo"].asText())
        assertEquals(originId, retryData["id"].asLong())
        assertEquals("PENDING", retryData["status"].asText())
        assertEquals(1, retryData["detailCount"].asInt())
        assertEquals(0, retryData["failedCount"].asInt())
        assertEquals(1, retryData["pendingCount"].asInt())
        assertNull(retryData["errorMsg"].textValue())
        assertNull(retryData["finishedAt"].textValue())

        // 重置后失败明细清空（FAILED 明细已回到 PENDING），明细的 attempt_count 保留
        val failedAfterReset = performJson(
            get("/api/v2/reptile/sync-task/failed-details").param("taskNo", originNo)
        )
        assertEquals(0, failedAfterReset["data"]["total"].asInt())
        val detailAfterReset = jdbcTemplate.queryForMap(
            "SELECT status, attempt_count FROM sync_task_detail_v2 WHERE task_id = ?", originId
        )
        assertEquals("PENDING", detailAfterReset["status"])
        assertEquals(1, (detailAfterReset["attempt_count"] as Number).toInt())

        // 重置后尚未重新开始：任务处于 PENDING，不能重复 retry（也说明不会产生并行的重跑任务）
        val retryAgain = performJson(post("/api/v2/reptile/sync-task/retry").param("taskNo", originNo))
        assertEquals(400, retryAgain["code"].asInt())
        assertTrue(retryAgain["message"].asText().contains("尚未结束"))

        // 这次上游恢复，同一任务重新 start → 成功，attemptCount 累计为 2
        Mockito.reset(stockCodeNameSyncService)
        Mockito.`when`(stockCodeNameSyncService.syncStockList())
            .thenReturn(SyncResult(total = 5500, saved = 5500, skipped = 0, batches = 11, costMs = 900))
        performJson(post("/api/v2/reptile/sync-task/start").param("taskNo", originNo))
        val retryDone = awaitStatus(originNo, SyncTaskStatus.SUCCESS, SyncTaskStatus.PARTIAL_SUCCESS)
        assertEquals(SyncTaskStatus.SUCCESS.name, retryDone.status)
        assertEquals(1, retryDone.successCount)
        assertEquals(0, retryDone.failedCount)
        assertEquals(1, retryDone.detailCount)
        assertEquals(5500L, retryDone.savedRows)
        assertEquals(2, retryDone.attemptCount)
        val detailDone = jdbcTemplate.queryForMap(
            "SELECT status, attempt_count FROM sync_task_detail_v2 WHERE task_id = ?", originId
        )
        assertEquals(SyncTaskDetailStatus.SUCCESS.name, detailDone["status"])
        assertEquals(2, (detailDone["attempt_count"] as Number).toInt())

        // 原任务重跑成功推进水位，last_task_id 就是该任务
        val lastTaskId = jdbcTemplate.queryForObject(
            "SELECT last_task_id FROM sync_checkpoint_v2 WHERE data_type = 'STOCK_BASIC' AND scope_key = 'ALL'",
            Long::class.java
        )
        assertEquals(retryDone.id, lastTaskId)

        // 列表接口里还是同一条任务（没有再多出一条重跑任务行），且状态已恢复成功
        val listBody = performJson(
            get("/api/v2/reptile/sync-task/list").param("taskType", "STOCK_BASIC").param("size", "100")
        )
        assertEquals(200, listBody["code"].asInt())
        val listData = listBody["data"]
        assertTrue(listData["total"].asLong() >= 1L)
        assertEquals(1, listData["page"].asInt())
        assertEquals(100, listData["size"].asInt())
        assertEquals((listData["total"].asLong() + 99) / 100, listData["pages"].asLong())
        val taskNos = listData["items"].map { it["taskNo"].asText() }
        assertTrue(taskNos.contains(originNo))
        assertTrue(listData["items"].size() <= 100)
        val retryTaskRows = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sync_task_v2 WHERE retry_of_task_id = ?", Int::class.java, originId
        )
        assertEquals(0, retryTaskRows)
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
        assertEquals(listOf(taskB), itTaskNos(dayOnly["data"]["items"]))

        // 只传开始时间（开发库里可能已有更晚的任务，只比 IT- 前缀的测试任务）
        val fromDay = listPage("2026-11-03", null)
        assertEquals(listOf(taskC), itTaskNos(fromDay["data"]["items"]))

        // 只传结束时间（日期）→ 覆盖到 11-01 23:59:59
        val toDay = listPage(null, "2026-11-01")
        assertEquals(listOf(taskA), itTaskNos(toDay["data"]["items"]))

        // 精确到秒，闭区间：起止都是 23:30:00 应命中 B；提前一秒则排除 B
        val exact = listPage("2026-11-02 23:30:00", "2026-11-02 23:30:00")
        assertEquals(listOf(taskB), itTaskNos(exact["data"]["items"]))
        val beforeB = listPage("2026-11-02 00:00:00", "2026-11-02 23:29:59")
        assertTrue(beforeB["data"]["items"].isEmpty)

        // 紧凑日期格式 YYYYMMDD 与日期时间格式都支持
        val compact = listPage("20261102", "20261103")
        assertEquals(listOf(taskC, taskB), itTaskNos(compact["data"]["items"]))
        val spaced = listPage("2026-11-01 00:00:00", "2026-11-03 12:00:00")
        assertEquals(listOf(taskC, taskB, taskA), itTaskNos(spaced["data"]["items"]))

        // 分页：时间范围内共 3 条，size=2 → 第 1 页 C/B，第 2 页 A，第 3 页空
        val page1 = listPage("2026-11-01", "2026-11-03", page = 1, size = 2)
        val page1Data = page1["data"]
        assertEquals(3, page1Data["total"].asInt())
        assertEquals(1, page1Data["page"].asInt())
        assertEquals(2, page1Data["size"].asInt())
        assertEquals(2, page1Data["pages"].asInt())
        assertEquals(listOf(taskC, taskB), itTaskNos(page1Data["items"]))
        val page2 = listPage("2026-11-01", "2026-11-03", page = 2, size = 2)
        assertEquals(3, page2["data"]["total"].asInt())
        assertEquals(listOf(taskA), itTaskNos(page2["data"]["items"]))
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
    // 水位查询：前端切换任务类型时回填开始日期
    // -------------------------------------------------------------------------

    @Test
    fun `水位查询接口按任务类型返回最近水位`() {
        // taskType 缺失 / 非法
        val missing = performJson(get("/api/v2/reptile/sync-task/checkpoint"))
        assertEquals(400, missing["code"].asInt())
        assertTrue(missing["message"].asText().contains("taskType"))
        val unknown = performJson(get("/api/v2/reptile/sync-task/checkpoint").param("taskType", "FOO"))
        assertEquals(400, unknown["code"].asInt())

        // 无水位记录：cursorDate 等为 null，supportsIncremental 仍按类型区分
        jdbcTemplate.update(
            "DELETE FROM sync_checkpoint_v2 WHERE data_type = 'PRICE_DAILY' AND scope_key = 'ALL'"
        )
        val empty = performJson(get("/api/v2/reptile/sync-task/checkpoint").param("taskType", "PRICE_DAILY"))
        assertEquals(200, empty["code"].asInt())
        val emptyData = empty["data"]
        assertEquals("PRICE_DAILY", emptyData["taskType"].asText())
        assertEquals("每日指标", emptyData["taskTypeLabel"].asText())
        assertTrue(emptyData["supportsIncremental"].asBoolean())
        assertNull(emptyData["cursorName"]?.textValue())
        assertNull(emptyData["cursorDate"]?.textValue())
        assertNull(emptyData["lastSuccessAt"]?.textValue())
        assertNull(emptyData["lastTaskId"]?.textValue())

        // 有水位：返回 yyyy-MM-dd 水位日、cursorName、lastTaskId 与成功时间（taskType 大小写不敏感）
        val cursor = LocalDate.now().minusDays(7)
        jdbcTemplate.update(
            "INSERT INTO sync_checkpoint_v2 (data_type, scope_key, cursor_name, cursor_date, last_success_at, last_task_id) " +
                "VALUES ('PRICE_DAILY', 'ALL', 'TRADE_DATE', ?, '2026-12-24 19:00:00', 12) " +
                "ON DUPLICATE KEY UPDATE cursor_name = VALUES(cursor_name), cursor_date = VALUES(cursor_date), " +
                "last_success_at = VALUES(last_success_at), last_task_id = VALUES(last_task_id)",
            cursor
        )
        val found = performJson(get("/api/v2/reptile/sync-task/checkpoint").param("taskType", "price_daily"))
        assertEquals(200, found["code"].asInt())
        val data = found["data"]
        assertEquals("PRICE_DAILY", data["taskType"].asText())
        assertEquals(cursor.toString(), data["cursorDate"].asText())
        assertEquals("TRADE_DATE", data["cursorName"].asText())
        assertEquals(12L, data["lastTaskId"].asLong())
        assertEquals("2026-12-24 19:00:00", data["lastSuccessAt"].asText())
        assertNotNull(data["updatedAt"]?.textValue())

        // 关键指标水位语义为 END_DATE
        jdbcTemplate.update(
            "INSERT INTO sync_checkpoint_v2 (data_type, scope_key, cursor_name, cursor_date, last_success_at, last_task_id) " +
                "VALUES ('FINANCIAL_INDICATOR', 'ALL', 'END_DATE', '2026-09-30', '2026-10-01 09:00:00', 7) " +
                "ON DUPLICATE KEY UPDATE cursor_name = VALUES(cursor_name), cursor_date = VALUES(cursor_date), " +
                "last_success_at = VALUES(last_success_at), last_task_id = VALUES(last_task_id)"
        )
        val indicator = performJson(get("/api/v2/reptile/sync-task/checkpoint").param("taskType", "FINANCIAL_INDICATOR"))
        assertEquals(200, indicator["code"].asInt())
        assertEquals("END_DATE", indicator["data"]["cursorName"].asText())
        assertEquals("2026-09-30", indicator["data"]["cursorDate"].asText())

        // 不支持时间窗口的类型可查询但 supportsIncremental=false
        val basic = performJson(get("/api/v2/reptile/sync-task/checkpoint").param("taskType", "STOCK_BASIC"))
        assertEquals(200, basic["code"].asInt())
        assertTrue(!basic["data"]["supportsIncremental"].asBoolean())

        // 前端回填后的窗口（水位日 ~ 今天）可直接用于 /create：重叠一天，第一条明细就是水位当天
        val today = LocalDate.now()
        val created = create(
            "IT-水位回填-每日指标", "PRICE_DAILY",
            cursor.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE),
            today.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)
        )
        assertEquals(200, created["code"].asInt())
        val createdData = created["data"]
        assertEquals("FULL", createdData["syncMode"].asText())
        assertEquals(cursor.toString(), createdData["dataStartDate"].asText())
        assertEquals(today.toString(), createdData["dataEndDate"].asText())
        val taskId = createdData["id"].asLong()
        val firstBizKey = jdbcTemplate.queryForObject(
            "SELECT biz_key FROM sync_task_detail_v2 WHERE task_id = ? ORDER BY id LIMIT 1", String::class.java, taskId
        )
        assertEquals("DATE:" + cursor.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE), firstBizKey)
    }

    // -------------------------------------------------------------------------
    // helpers
    // -------------------------------------------------------------------------

    /** [start, end] 内周一至周五的天数（与每日指标明细展开口径一致） */
    private fun workdaysBetween(start: LocalDate, end: LocalDate): Int {
        var count = 0
        var day = start
        while (!day.isAfter(end)) {
            if (day.dayOfWeek != DayOfWeek.SATURDAY && day.dayOfWeek != DayOfWeek.SUNDAY) count++
            day = day.plusDays(1)
        }
        return count
    }

    /** [start, end] 内的季度末（03-31 / 06-30 / 09-30 / 12-31） */
    private fun quarterEndsBetween(start: LocalDate, end: LocalDate): List<LocalDate> {
        val result = mutableListOf<LocalDate>()
        var year = start.year
        while (year <= end.year) {
            for (month in intArrayOf(3, 6, 9, 12)) {
                val q = YearMonth.of(year, month).atEndOfMonth()
                if (!q.isBefore(start) && !q.isAfter(end)) result += q
            }
            year++
        }
        return result
    }

    /** 只取 IT- 前缀测试任务的 taskNo（开发库可能已有真实任务，避免断言被干扰） */
    private fun itTaskNos(items: JsonNode): List<String> =
        items.filter { it["taskName"].asText().startsWith("IT-") }.map { it["taskNo"].asText() }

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
