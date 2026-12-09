package com.example.StocktKtService

import com.example.StocktKtService.model.reptilecallv2.AkshareStockIndicatorResponse
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * v2 全市场关键指标报文的反序列化测试（不启动 Spring、不联网）。
 *
 * 钉住三件事：
 * 1. 顶层不一定有 ts_code：Python 侧保留了可选的单只股票口径，传了才会回显，
 *    同步场景不传则没有；多出这个字段不能让整包解析失败；
 * 2. truncated 能正确解析（它是「数据可能被 12000 行截断」的唯一信号，
 *    解析不到就等于静默丢数据）；
 * 3. Python 侧开了 extra="allow"，tushare 新增的列会透传过来，模型必须忽略而不是整包失败。
 */
class StockIndicatorParsingTest {

    private val mapper = ObjectMapper()

    @Test
    fun `全市场报文能正确反序列化`() {
        val json = """
            {"code":0,"msg":"获取关键指标成功","data":{
              "items":[
                {"ts_code":"600519.SH","ann_date":"20251031","end_date":"20250930",
                 "eps":51.53,"roe":24.47,"update_flag":"1","unknown_new_field":123},
                {"ts_code":"000001.SZ","ann_date":"20251025","end_date":"20250930","eps":1.24}
              ],
              "total":2,
              "truncated":false
            }}
        """.trimIndent()

        val body = mapper.readValue(json, AkshareStockIndicatorResponse::class.java)

        assertEquals(0, body.code)
        assertEquals(2, body.data?.total)
        assertEquals(false, body.data?.truncated)

        val items = body.data!!.items!!
        assertEquals(2, items.size)
        // 同一报告期下能区分不同股票
        assertEquals("600519.SH", items[0].tsCode)
        assertEquals("000001.SZ", items[1].tsCode)
        assertEquals(BigDecimal("51.53"), items[0].eps)
        assertEquals("1", items[0].updateFlag)
        // 上游没给该字段时为 null，不会反序列化失败
        assertNull(items[1].roe)
    }

    @Test
    fun `顶层多出 ts_code 也能解析`() {
        // Python 侧传了 ts_code 时会在 data 顶层回显；同步不用它，但不能因此解析失败
        val json = """
            {"code":0,"data":{"ts_code":"600519.SH",
              "items":[{"ts_code":"600519.SH","end_date":"20250930","eps":51.53}],
              "total":1,"truncated":false}}
        """.trimIndent()

        val body = mapper.readValue(json, AkshareStockIndicatorResponse::class.java)

        assertEquals(1, body.data?.total)
        assertEquals("600519.SH", body.data!!.items!![0].tsCode)
    }

    @Test
    fun `触及单次上限时 truncated 为 true`() {
        val json = """{"code":0,"data":{"items":[],"total":12000,"truncated":true}}"""

        val body = mapper.readValue(json, AkshareStockIndicatorResponse::class.java)

        assertTrue(body.data!!.truncated!!)
    }

    @Test
    fun `缺少 truncated 时不误判为截断`() {
        // 老报文（或未来字段改名）没有该字段时，不能默认成 true 让同步无故告警
        val json = """{"code":0,"data":{"items":[],"total":0}}"""

        val body = mapper.readValue(json, AkshareStockIndicatorResponse::class.java)

        assertNull(body.data!!.truncated)
    }
}
