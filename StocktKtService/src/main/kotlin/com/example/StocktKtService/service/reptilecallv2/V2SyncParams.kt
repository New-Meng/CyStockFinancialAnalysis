package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.common.exception.BizException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * v2 同步接口共用的入参校验/转换工具。
 *
 * 为什么单独抽一个文件而不是各 service 里各写一份：
 * 每日指标、股东户数、分红送股三个接口的日期入参规则完全一样（YYYYMMDD 定长纯数字），
 * 复制三份的话，将来「要不要也支持 yyyy-MM-dd」这类改动会漏改其中一两个。
 *
 * 与 [StockIndicatorSyncService] 里那两个 private 方法的关系：功能等价，但那边是历史实现，
 * 这次没有顺手改它 —— 它已被全量逐期同步在跑，重构的收益不抵一次回归验证的成本。
 * 新代码统一走这里，等指标同步下次有别的改动时再合并。
 */
internal object CompactDate {

    private val BASIC: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE

    /**
     * 校验 YYYYMMDD 入参：空串视为「不传」，非 8 位纯数字直接 400。
     *
     * 在调上游之前挡一次，省掉一次必然失败的爬虫请求 ——
     * 一次上游调用就是一次真实的第三方请求，成本远高于本地判断。
     */
    fun require(value: String?, label: String): String? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (text.length != 8 || !text.all { it.isDigit() }) {
            throw BizException.badRequest("$label 格式不正确，请传 YYYYMMDD，例如 20260930")
        }
        return text
    }

    /**
     * tushare 的 "YYYYMMDD" → LocalDate，解析不了返回 null。
     *
     * 不用 ISO 解析器：它只认 "2026-09-30"，遇到 "20260930" 会全部返回 null，
     * 表现为「每一行都被跳过、库里一条没有」这种最难查的坑。
     */
    fun toLocalDate(value: String?): LocalDate? {
        val text = value?.trim().orEmpty()
        if (text.length != 8 || !text.all { it.isDigit() }) return null
        return try {
            LocalDate.parse(text, BASIC)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    /** 两个已校验的 YYYYMMDD 字符串：定长纯数字，字典序即时间序，不必转成 LocalDate 再比 */
    fun requireAscending(start: String?, end: String?, startLabel: String, endLabel: String) {
        if (start != null && end != null && start > end) {
            throw BizException.badRequest("$startLabel($start) 不能晚于 $endLabel($end)")
        }
    }
}

/**
 * TS 代码校验（`600519.SH` 形式）。
 *
 * 为什么在本地挡而不是交给上游：
 * - 上游对非法代码返回 400，报文里只有一句 tushare 的英文报错，调用方很难定位是自己的入参问题；
 * - 更重要的是，v2 三个接口都是「一次拉一批」的量级（全市场数千行），
 *   传错代码白打一次上游，代价比本地正则高得多。
 *
 * 只接受大写后缀（SH / SZ / BJ）：tushare 认的就是大写，小写在部分接口会静默返回空列表，
 * 那种「成功但零行」比 400 更难排查，所以这里直接拒掉并在文案里写清正确格式。
 */
internal object TsCode {

    private val PATTERN = Regex("""^\d{6}\.(SH|SZ|BJ)$""")

    /** 空串视为「不传」；非空但格式不对 → 400 */
    fun require(value: String?, label: String = "tsCode"): String? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (!PATTERN.matches(text)) {
            throw BizException.badRequest(
                "$label 格式不正确，应为 6 位数字 + .SH/.SZ/.BJ，例如 600519.SH（后缀必须大写）"
            )
        }
        return text
    }
}
