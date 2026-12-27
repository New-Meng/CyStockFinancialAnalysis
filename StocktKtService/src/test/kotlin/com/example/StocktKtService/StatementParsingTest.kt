package com.example.StocktKtService

import com.example.StocktKtService.model.reptilecallv2.AkshareBalanceSheetResponse
import com.example.StocktKtService.model.reptilecallv2.AkshareCashflowStatementResponse
import com.example.StocktKtService.model.reptilecallv2.AkshareIncomeStatementResponse
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * v2 三大报表报文的反序列化测试（不启动 Spring、不联网）。
 *
 * 钉住四件事：
 * 1. snake_case 科目名正确映射到模型字段（利润表 / 资产负债表 / 现金流量表各挑几个代表字段）；
 * 2. 表头字段（ts_code / ann_date / end_date / report_type / comp_type / end_type / update_flag）保持字符串原样；
 * 3. 上游大量科目为 null、字段缺失时解析为 null 而不是整包失败；
 * 4. Python 侧开了 extra="allow"，tushare 新增科目透传过来必须被忽略。
 */
class StatementParsingTest {

    private val mapper = ObjectMapper()

    @Test
    fun `利润表报文能正确反序列化`() {
        val json = """
            {"code":0,"msg":"获取利润表成功","data":{
              "items":[
                {"ts_code":"600519.SH","ann_date":"20260430","f_ann_date":"20260430","end_date":"20260331",
                 "report_type":"1","comp_type":"1","end_type":"1","update_flag":"1",
                 "basic_eps":14.5,"total_revenue":51400000000.00,"n_income_attr_p":24000000000.00,
                 "revenue":null,"unknown_new_field":"ignored"},
                {"ts_code":"600519.SH","end_date":"20251231","report_type":"2","basic_eps":10.1}
              ],
              "total":2,
              "truncated":false
            }}
        """.trimIndent()

        val body = mapper.readValue(json, AkshareIncomeStatementResponse::class.java)

        assertEquals(0, body.code)
        assertEquals(2, body.data?.total)
        assertEquals(false, body.data?.truncated)
        val items = body.data!!.items!!
        val first = items[0]
        assertEquals("600519.SH", first.tsCode)
        assertEquals("20260430", first.annDate)
        assertEquals("20260430", first.fAnnDate)
        assertEquals("20260331", first.endDate)
        assertEquals("1", first.reportType)
        assertEquals("1", first.compType)
        assertEquals("1", first.endType)
        assertEquals("1", first.updateFlag)
        assertEquals(BigDecimal("14.5"), first.basicEps)
        assertEquals(BigDecimal("51400000000.00"), first.totalRevenue)
        assertEquals(BigDecimal("24000000000.00"), first.nIncomeAttrP)
        assertNull(first.revenue)
        // 第二条缺表头与前序科目：解析为 null，不影响整包
        assertEquals("2", items[1].reportType)
        assertEquals("20251231", items[1].endDate)
        assertNull(items[1].annDate)
        assertEquals(BigDecimal("10.1"), items[1].basicEps)
    }

    @Test
    fun `资产负债表报文能正确反序列化`() {
        val json = """
            {"code":0,"data":{
              "items":[
                {"ts_code":"000001.SZ","ann_date":"20260425","end_date":"20260331","report_type":"1",
                 "comp_type":"2","update_flag":"1","total_assets":5500000000000.00,
                 "total_liab":5000000000000.00,"total_hldr_eqy_inc_min_int":500000000000.00,
                 "money_cap":null,"extra_column":123}
              ],
              "total":1,
              "truncated":true
            }}
        """.trimIndent()

        val body = mapper.readValue(json, AkshareBalanceSheetResponse::class.java)

        assertEquals(0, body.code)
        assertEquals(1, body.data?.total)
        assertEquals(true, body.data?.truncated)
        val item = body.data!!.items!!.single()
        assertEquals("000001.SZ", item.tsCode)
        assertEquals("20260425", item.annDate)
        assertEquals("2", item.compType)
        assertEquals(BigDecimal("5500000000000.00"), item.totalAssets)
        assertEquals(BigDecimal("5000000000000.00"), item.totalLiab)
        assertEquals(BigDecimal("500000000000.00"), item.totalHldrEqyIncMinInt)
        assertNull(item.moneyCap)
    }

    @Test
    fun `现金流量表报文能正确反序列化`() {
        val json = """
            {"code":0,"data":{
              "items":[
                {"ts_code":"600519.SH","ann_date":"20260430","f_ann_date":"20260430","end_date":"20260331",
                 "report_type":"1","comp_type":"1","end_type":"1","update_flag":"1",
                 "net_profit":25000000000.00,"n_cashflow_act":18000000000.00,
                 "n_cashflow_inv_act":-2000000000.00,"free_cashflow":null,"some_new_field":1}
              ],
              "total":1,
              "truncated":false
            }}
        """.trimIndent()

        val body = mapper.readValue(json, AkshareCashflowStatementResponse::class.java)

        assertEquals(0, body.code)
        assertEquals(false, body.data?.truncated)
        val item = body.data!!.items!!.single()
        assertEquals("600519.SH", item.tsCode)
        assertEquals("20260331", item.endDate)
        assertEquals("1", item.reportType)
        assertEquals("1", item.updateFlag)
        assertEquals(BigDecimal("25000000000.00"), item.netProfit)
        assertEquals(BigDecimal("18000000000.00"), item.nCashflowAct)
        assertEquals(BigDecimal("-2000000000.00"), item.nCashflowInvAct)
        assertNull(item.freeCashflow)
    }

    @Test
    fun `上游失败报文不带data也能解析`() {
        val body = mapper.readValue(
            """{"code":500,"msg":"上游超时"}""",
            AkshareIncomeStatementResponse::class.java
        )
        assertEquals(500, body.code)
        assertEquals("上游超时", body.msg)
        assertNull(body.data)
    }
}
