package com.example.StocktKtService

import com.example.StocktKtService.model.reptilecallv2.AkshareStockPriceResponse
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * v2 每日指标报文的反序列化测试（不启动 Spring、不联网）。
 *
 * 钉住三件事：
 * 1. daily_basic 的 18 个字段都能落到模型上（尤其 close / turnoverRate / pe / totalMv 这些
 *    参与估值计算的列，解析错了不会报错、只会算错）；
 * 2. 老报文里的日线字段（open / vol / pre_close…）现在已不在接口返回里，
 *    真出现时必须被忽略而不是整包失败；
 * 3. truncated 能正确解析 —— 它是「6000 行可能被截断」的唯一信号。
 */
class StockPriceParsingTest {

    private val mapper = ObjectMapper()

    @Test
    fun `每日指标报文能正确反序列化`() {
        val json = """
            {"code":0,"msg":"获取每日指标成功","data":{
              "items":[
                {"ts_code":"000001.SZ","trade_date":"20261209","close":12.08,
                 "turnover_rate":0.6772,"turnover_rate_f":1.6103,"volume_ratio":1.03,
                 "pe":5.4986,"pe_ttm":5.3915,"pb":0.4918,"ps":1.7835,"ps_ttm":1.7511,
                 "dv_ratio":4.9504,"dv_ttm":5.0414,
                 "total_share":1940591.8198,"float_share":1940568.4991,"free_share":816056.5553,
                 "total_mv":23442349.1832,"circ_mv":23442067.4691}
              ],
              "total":1,"truncated":false
            }}
        """.trimIndent()

        val body = mapper.readValue(json, AkshareStockPriceResponse::class.java)

        assertEquals(0, body.code)
        assertEquals(1, body.data?.total)
        assertEquals(false, body.data?.truncated)

        val item = body.data!!.items!![0]
        assertEquals("000001.SZ", item.tsCode)
        assertEquals("20261209", item.tradeDate)
        assertEquals(BigDecimal("12.08"), item.close)
        assertEquals(BigDecimal("0.6772"), item.turnoverRate)
        assertEquals(BigDecimal("5.4986"), item.pe)
        // 股本/市值保持上游的万股、万元口径，不在解析层换算
        assertEquals(BigDecimal("1940591.8198"), item.totalShare)
        assertEquals(BigDecimal("23442349.1832"), item.totalMv)
    }

    @Test
    fun `亏损股的空字段解析为null`() {
        // daily_basic 对亏损股的 pe / pe_ttm 给 null（不是 0），模型要如实收下
        val json = """
            {"code":0,"data":{"items":[
              {"ts_code":"600001.SH","trade_date":"20261209","close":3.21,
               "pe":null,"pe_ttm":null,"pb":0.31,"dv_ratio":null}
            ],"total":1,"truncated":false}}
        """.trimIndent()

        val item = mapper.readValue(json, AkshareStockPriceResponse::class.java).data!!.items!![0]

        assertNull(item.pe)
        assertNull(item.peTtm)
        assertNull(item.dvRatio)
        assertEquals(BigDecimal("0.31"), item.pb)
    }

    @Test
    fun `多出日线字段也能解析`() {
        // 万一上游把 daily 的列也塞进来（open/vol/amount…），模型不认识的键必须被忽略
        val json = """
            {"code":0,"data":{"items":[
              {"ts_code":"600519.SH","trade_date":"20261209","close":1502.0,
               "open":1535.0,"high":1535.0,"vol":40334.79,"amount":6113999.599,
               "unknown_new_field":123}
            ],"total":1,"truncated":false}}
        """.trimIndent()

        val item = mapper.readValue(json, AkshareStockPriceResponse::class.java).data!!.items!![0]

        assertEquals(BigDecimal("1502.0"), item.close)
    }

    @Test
    fun `触及单次上限时 truncated 为 true`() {
        // 跨 2 天以上的全市场区间就会触顶，同步侧据此告警并改按单日拉
        val json = """{"code":0,"data":{"items":[],"total":6000,"truncated":true}}"""

        val body = mapper.readValue(json, AkshareStockPriceResponse::class.java)

        assertTrue(body.data!!.truncated!!)
    }
}
