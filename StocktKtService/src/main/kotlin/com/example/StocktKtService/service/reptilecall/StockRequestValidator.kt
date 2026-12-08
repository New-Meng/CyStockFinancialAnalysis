package com.example.StocktKtService.service.reptilecall

import com.example.StocktKtService.common.exception.BizException
import java.time.LocalDate
import java.util.regex.Pattern

/**
 * 「单只股票 + 复权方式」这类入参的校验与归一化。
 *
 * 抽出来的原因很简单：日线行情的两条链路（/sync-stock-price 与 /stock-price-history）
 * 必须用同一套口径，一旦两处各写一份，某天改了正则或复权白名单就会出现
 * 「同步接口能过、查询接口报错」这种诡异现象。三元里的错误文案也放在这里，
 * 保证调用方在同一个参数上收到的提示永远一致。
 *
 * 只在 service 包内使用，不对外暴露。
 */
internal object StockRequestValidator {

    /** 6 位数字代码；配合 requireCode 的「取出第一段 6 位数字」实现与 Python 侧 normalize_symbol 一致 */
    private val CODE_PATTERN: Pattern = Pattern.compile("\\d{6}")

    /** 三方支持的三档复权；空字符串表示不复权（与 Python 侧 Literal["", "qfq", "hfq"] 对齐） */
    val ADJUST_VALUES: Set<String> = setOf("", "qfq", "hfq")

    /**
     * 入参代码归一化。
     *
     * 只做「取出 6 位数字」这一件事：
     * 600519 / sh600519 / 600519.SH 都能过，明显不是股票代码的直接 400，
     * 不把明显非法的请求打到上游去（一次上游调用等于一次真实爬虫请求，成本不低）。
     */
    fun requireCode(symbol: String): String = CODE_PATTERN.matcher(symbol).let { matcher ->
        if (matcher.find()) matcher.group()
        else throw BizException.badRequest("股票代码格式不正确，请传入 6 位数字代码，例如 600519")
    }

    /**
     * 复权方式归一化：去空格、转小写，非法值直接 400。
     *
     * 上游（Python 侧）也有一层同样的校验，这里先挡一次，省掉一次必然失败的上游调用。
     *
     * @return 归一化后的复权方式：'' / 'qfq' / 'hfq'
     */
    fun requireAdjust(adjust: String): String {
        val normalized = adjust.trim().lowercase()
        if (normalized !in ADJUST_VALUES) {
            throw BizException.badRequest("复权方式只支持不传、qfq（前复权）、hfq（后复权）")
        }
        return normalized
    }

    /**
     * 区间校验：开始晚于结束直接 400，与 Python 侧「开始时间不能晚于结束时间」同一层拦截。
     */
    fun requireRange(startDate: LocalDate?, endDate: LocalDate?) {
        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            throw BizException.badRequest("开始日期不能晚于结束日期")
        }
    }
}
