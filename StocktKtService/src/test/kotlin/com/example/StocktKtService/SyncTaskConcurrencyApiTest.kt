package com.example.StocktKtService

import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskSnapshot
import com.example.StocktKtService.model.reptilecallv2.task.SyncTaskStatus
import com.example.StocktKtService.service.reptilecallv2.StockPriceSyncService
import com.example.StocktKtService.service.reptilecallv2.task.SyncTaskService
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 任务内明细并发的验证：`stock.sync.task.concurrency=3` 时，多个 worker 会同时跑明细。
 *
 * 与 [SyncTaskApiTest]（固定 concurrency=1，验证串行语义）分开：这里的上下文并发配置不同，
 * 断言集中在「真的并发了」和「并发下不重不漏、计数与终态正确」。
 */
@SpringBootTest(
    properties = [
        "stock.sync.task.interval-seconds=0",
        "stock.sync.task.concurrency=3"
    ]
)
@AutoConfigureMockMvc
class SyncTaskConcurrencyApiTest {

    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @Autowired
    lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    lateinit var syncTaskService: SyncTaskService

    @MockBean
    lateinit var stockPriceSyncService: StockPriceSyncService

    @AfterEach
    fun cleanup() {
        jdbcTemplate.update(
            "DELETE d FROM sync_task_detail_v2 d JOIN sync_task_v2 t ON d.task_id = t.id WHERE t.task_name LIKE 'IT-%'"
        )
        jdbcTemplate.update("DELETE FROM sync_task_v2 WHERE task_name LIKE 'IT-%'")
    }

    @Test
    fun `并发三worker跑完所有明细且每条只执行一次`() {
        val running = AtomicInteger(0)
        val maxRunning = AtomicInteger(0)
        val executed = ConcurrentHashMap<String, AtomicInteger>()
        // 等三个 worker 同时进入上游调用才放行，用来证明真的并行；串行时这里会等满 2 秒超时
        val allThreeIn = CountDownLatch(3)

        Mockito.doAnswer { invocation ->
            val tradeDate = invocation.arguments[1] as? String
            val cur = running.incrementAndGet()
            maxRunning.accumulateAndGet(cur) { a, b -> maxOf(a, b) }
            if (tradeDate != null) {
                executed.computeIfAbsent(tradeDate) { AtomicInteger(0) }.incrementAndGet()
            }
            allThreeIn.countDown()
            allThreeIn.await(2, TimeUnit.SECONDS)
            // 稍微拉长一点耗时，让并发窗口明显
            Thread.sleep(30)
            running.decrementAndGet()
            SyncResult(total = 10, saved = 10, skipped = 0, batches = 1, costMs = 30)
        }.`when`(stockPriceSyncService)
            .syncStockPrice(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any())

        // 20261201(周二) ~ 20261211(周五) 共 9 个工作日
        val created = create("IT-并发-每日指标", "PRICE_DAILY", "20261201", "20261211")["data"]
        val taskNo = created["taskNo"].asText()
        assertEquals(9, created["detailCount"].asInt())

        val startBody = performJson(post("/api/v2/reptile/sync-task/start").param("taskNo", taskNo))
        assertEquals(200, startBody["code"].asInt())

        val done = awaitStatus(taskNo, SyncTaskStatus.SUCCESS)
        assertEquals(9, done.detailCount)
        assertEquals(9, done.successCount)
        assertEquals(0, done.failedCount)
        assertEquals(0, done.pendingCount)
        assertEquals(90L, done.savedRows)

        // 每条明细恰好执行一次：不重不漏
        assertEquals(9, executed.size)
        assertTrue(executed.values.all { it.get() == 1 }, "存在重复执行：$executed")
        // 并发确实生效：串行时 maxRunning 恒为 1
        assertTrue(maxRunning.get() >= 2, "未观察到并发执行，maxRunning=${maxRunning.get()}")

        // 库内明细全部 SUCCESS，没有卡在 PENDING/RUNNING
        val statusCounts = jdbcTemplate.queryForList(
            "SELECT d.status AS st, COUNT(*) AS c FROM sync_task_detail_v2 d " +
                "JOIN sync_task_v2 t ON d.task_id = t.id WHERE t.task_no = ? GROUP BY d.status",
            taskNo
        ).associate { (it["st"] as String) to (it["c"] as Number).toInt() }
        assertEquals(mapOf("SUCCESS" to 9), statusCounts)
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

    private fun awaitStatus(taskNo: String, vararg expected: SyncTaskStatus, timeoutMs: Long = 15000): SyncTaskSnapshot {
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
