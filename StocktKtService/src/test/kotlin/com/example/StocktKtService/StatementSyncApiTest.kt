package com.example.StocktKtService

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.service.reptilecallv2.BalanceSheetSyncService
import com.example.StocktKtService.service.reptilecallv2.CashflowStatementSyncService
import com.example.StocktKtService.service.reptilecallv2.IncomeStatementSyncService
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.nio.charset.StandardCharsets

/**
 * 三大报表 v2 单次同步接口（POST /api/v2/reptile/sync-*-statement）的接口级验证。
 *
 * Mock 掉三个 SyncService（不联网、不落库），只钉 controller 层的契约：
 *  - 路由与 operationId 分组正确，返回统一 SyncResult（total/saved/skipped/batches/costMs）；
 *  - 入参原样透传给对应 service（tsCode 必填；period/endDate/reportType 不传为 null；
 *    startDate 不传或空白时默认补 20150101）；
 *  - 三个接口各自分派到自己的 service（不会串到别的报表）；
 *  - 异常翻译与其它接口一致：service 抛 BizException → HTTP 200 + body.code 400/502。
 */
@SpringBootTest
@AutoConfigureMockMvc
class StatementSyncApiTest {

    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @MockBean
    lateinit var incomeStatementSyncService: IncomeStatementSyncService

    @MockBean
    lateinit var balanceSheetSyncService: BalanceSheetSyncService

    @MockBean
    lateinit var cashflowStatementSyncService: CashflowStatementSyncService

    @Test
    fun `利润表同步接口透传全部入参并返回SyncResult`() {
        Mockito.`when`(
            incomeStatementSyncService.syncIncomeStatement("600519.SH", "20260930", "20260101", "20261231", "1")
        ).thenReturn(SyncResult(total = 86, saved = 84, skipped = 2, batches = 1, costMs = 350))

        val body = performJson(
            post("/api/v2/reptile/sync-income-statement")
                .param("tsCode", "600519.SH")
                .param("period", "20260930")
                .param("startDate", "20260101")
                .param("endDate", "20261231")
                .param("reportType", "1")
        )

        assertEquals(200, body["code"].asInt())
        val data = body["data"]
        assertEquals(86, data["total"].asInt())
        assertEquals(84, data["saved"].asInt())
        assertEquals(2, data["skipped"].asInt())
        assertEquals(1, data["batches"].asInt())
        assertEquals(350, data["costMs"].asInt())
        Mockito.verify(incomeStatementSyncService)
            .syncIncomeStatement("600519.SH", "20260930", "20260101", "20261231", "1")
    }

    @Test
    fun `startDate不传或空白时三个报表都默认20150101`() {
        Mockito.`when`(incomeStatementSyncService.syncIncomeStatement("600519.SH", null, "20150101", null, null))
            .thenReturn(SyncResult(total = 100, saved = 100, skipped = 0, batches = 1, costMs = 120))
        Mockito.`when`(balanceSheetSyncService.syncBalanceSheet("000001.SZ", null, "20150101", null, null))
            .thenReturn(SyncResult(total = 80, saved = 80, skipped = 0, batches = 1, costMs = 110))
        Mockito.`when`(cashflowStatementSyncService.syncCashflowStatement("600519.SH", null, "20150101", null, null))
            .thenReturn(SyncResult(total = 90, saved = 90, skipped = 0, batches = 1, costMs = 130))

        // 只传 tsCode：period / endDate / reportType 为 null，startDate 补默认 20150101
        val income = performJson(post("/api/v2/reptile/sync-income-statement").param("tsCode", "600519.SH"))
        assertEquals(200, income["code"].asInt())
        assertEquals(100, income["data"]["saved"].asInt())

        // startDate 传空白同样走默认值，不能把 "" 透传给 service
        val blankStart = performJson(
            post("/api/v2/reptile/sync-income-statement").param("tsCode", "600519.SH").param("startDate", "  ")
        )
        assertEquals(200, blankStart["code"].asInt())
        Mockito.verify(incomeStatementSyncService, Mockito.times(2))
            .syncIncomeStatement("600519.SH", null, "20150101", null, null)

        val balance = performJson(post("/api/v2/reptile/sync-balance-sheet").param("tsCode", "000001.SZ"))
        assertEquals(200, balance["code"].asInt())
        assertEquals(80, balance["data"]["saved"].asInt())
        Mockito.verify(balanceSheetSyncService).syncBalanceSheet("000001.SZ", null, "20150101", null, null)

        val cashflow = performJson(post("/api/v2/reptile/sync-cashflow-statement").param("tsCode", "600519.SH"))
        assertEquals(200, cashflow["code"].asInt())
        assertEquals(90, cashflow["data"]["saved"].asInt())
        Mockito.verify(cashflowStatementSyncService)
            .syncCashflowStatement("600519.SH", null, "20150101", null, null)
    }

    @Test
    fun `资产负债表与现金流量表分别分派到各自service`() {
        Mockito.`when`(balanceSheetSyncService.syncBalanceSheet("000001.SZ", null, "20260101", "20260630", "2"))
            .thenReturn(SyncResult(total = 40, saved = 40, skipped = 0, batches = 1, costMs = 200))
        Mockito.`when`(cashflowStatementSyncService.syncCashflowStatement("600519.SH", "20251231", "20150101", null, null))
            .thenReturn(SyncResult(total = 30, saved = 29, skipped = 1, batches = 1, costMs = 180))

        // 资产负债表：startDate / endDate 是公告日区间，reportType=2（单季合并）
        val balance = performJson(
            post("/api/v2/reptile/sync-balance-sheet")
                .param("tsCode", "000001.SZ")
                .param("startDate", "20260101")
                .param("endDate", "20260630")
                .param("reportType", "2")
        )
        assertEquals(200, balance["code"].asInt())
        assertEquals(40, balance["data"]["total"].asInt())
        Mockito.verify(balanceSheetSyncService)
            .syncBalanceSheet("000001.SZ", null, "20260101", "20260630", "2")
        // 没串到别的报表 service
        Mockito.verifyNoInteractions(cashflowStatementSyncService)
        Mockito.verifyNoInteractions(incomeStatementSyncService)

        // 现金流量表：只传 period（startDate 未传 → 默认 20150101）
        val cashflow = performJson(
            post("/api/v2/reptile/sync-cashflow-statement")
                .param("tsCode", "600519.SH")
                .param("period", "20251231")
        )
        assertEquals(200, cashflow["code"].asInt())
        assertEquals(30, cashflow["data"]["total"].asInt())
        assertEquals(29, cashflow["data"]["saved"].asInt())
        Mockito.verify(cashflowStatementSyncService)
            .syncCashflowStatement("600519.SH", "20251231", "20150101", null, null)
        // 现金流量表调用不应再触发资产负债表（仍只有上面那一次）
        Mockito.verify(balanceSheetSyncService, Mockito.times(1))
            .syncBalanceSheet("000001.SZ", null, "20260101", "20260630", "2")
    }

    @Test
    fun `缺少tsCode返回400且不调用service`() {
        for (path in listOf(
            "/api/v2/reptile/sync-income-statement",
            "/api/v2/reptile/sync-balance-sheet",
            "/api/v2/reptile/sync-cashflow-statement"
        )) {
            val body = performJson(post(path).param("period", "20260930"))
            assertEquals(400, body["code"].asInt(), "缺少 tsCode 应 400：$path")
            // 与其它必填 @RequestParam 接口一致：全局异常处理返回统一文案「请求参数错误」
            assertEquals("请求参数错误", body["message"].asText())
        }
        Mockito.verifyNoInteractions(incomeStatementSyncService)
        Mockito.verifyNoInteractions(balanceSheetSyncService)
        Mockito.verifyNoInteractions(cashflowStatementSyncService)
    }

    @Test
    fun `service抛BizException时按统一错误码返回`() {
        Mockito.`when`(incomeStatementSyncService.syncIncomeStatement("600519", null, "20150101", null, null))
            .thenThrow(BizException.badRequest("tsCode 格式不正确"))
        val badCode = performJson(
            post("/api/v2/reptile/sync-income-statement").param("tsCode", "600519")
        )
        assertEquals(400, badCode["code"].asInt())
        assertTrue(badCode["message"].asText().contains("tsCode 格式不正确"))

        Mockito.`when`(balanceSheetSyncService.syncBalanceSheet("600519.SH", null, "20150101", null, "3"))
            .thenThrow(BizException.badRequest("reportType 只支持 1（合并报表）或 2（单季合并）"))
        val badReportType = performJson(
            post("/api/v2/reptile/sync-balance-sheet").param("tsCode", "600519.SH").param("reportType", "3")
        )
        assertEquals(400, badReportType["code"].asInt())
        assertTrue(badReportType["message"].asText().contains("reportType"))

        Mockito.`when`(
            cashflowStatementSyncService.syncCashflowStatement("600519.SH", null, "20150101", null, null)
        ).thenThrow(BizException.upstreamError("模拟上游超时"))
        val upstream = performJson(
            post("/api/v2/reptile/sync-cashflow-statement").param("tsCode", "600519.SH")
        )
        assertEquals(502, upstream["code"].asInt())
        assertTrue(upstream["message"].asText().contains("模拟上游超时"))
    }

    private fun performJson(request: MockHttpServletRequestBuilder): JsonNode {
        val result = mockMvc.perform(request).andExpect(status().isOk).andReturn()
        return objectMapper.readTree(result.response.getContentAsString(StandardCharsets.UTF_8))
    }
}
