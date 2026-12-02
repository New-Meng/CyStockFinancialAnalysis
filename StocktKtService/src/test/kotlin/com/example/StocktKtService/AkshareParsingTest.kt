package com.example.StocktKtService

import com.example.StocktKtService.model.reptilecall.nullIfPlaceholder
import com.example.StocktKtService.model.reptilecall.toDecimalOrNull
import com.example.StocktKtService.model.reptilecall.toLocalDateOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

/**
 * 三方字符串字段解析的纯函数测试（不启动 Spring、不联网）。
 *
 * 这三种解析是三方数据落库前唯一的兜底：akshare 的空值不是一个统一的值，
 * 有 null、""、"nan"、"--" 四种写法，任一没挡住就会在 BigDecimal / LocalDate
 * 转换处抛异常，导致整批同步失败。这里把已知的写法都钉住。
 */
class AkshareParsingTest {

    @Test
    fun `占位符与空白都归一成 null`() {
        assertNull(null.nullIfPlaceholder())
        assertNull("".nullIfPlaceholder())
        assertNull("   ".nullIfPlaceholder())
        assertNull("--".nullIfPlaceholder())
        assertNull("nan".nullIfPlaceholder())
        assertNull("NULL".nullIfPlaceholder())
        assertEquals("10派20元(含税)", " 10派20元(含税) ".nullIfPlaceholder())
    }

    @Test
    fun `数值解析失败返回 null 而不是抛异常`() {
        assertNull("".toDecimalOrNull())
        assertNull("--".toDecimalOrNull())
        assertNull("abc".toDecimalOrNull())
        assertEquals(BigDecimal("5617745000.0000"), "5617745000.0000".toDecimalOrNull())
        assertEquals(BigDecimal("-0.33318888"), "-0.33318888".toDecimalOrNull())
    }

    @Test
    fun `日期兼容三种写法与斜杠分隔`() {
        val expected = LocalDate.of(2025, 1, 2)
        assertEquals(expected, "2025-01-02".toLocalDateOrNull())
        // pandas 的 Timestamp 序列化后可能带时间部分
        assertEquals(expected, "2025-01-02T00:00:00".toLocalDateOrNull())
        assertEquals(expected, "2025-01-02 00:00:00".toLocalDateOrNull())
        assertEquals(expected, "2025/01/02".toLocalDateOrNull())
        assertNull("--".toLocalDateOrNull())
        assertNull("2025年报".toLocalDateOrNull())
    }
}
