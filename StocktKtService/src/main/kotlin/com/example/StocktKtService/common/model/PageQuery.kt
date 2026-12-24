package com.example.StocktKtService.common.model

import com.example.StocktKtService.common.exception.BizException

/**
 * 通用分页入参（已校验并归一化）。
 *
 * @property page 页码，从 1 开始
 * @property size 每页条数
 */
data class PageQuery(
    val page: Int,
    val size: Int
) {
    /** LIMIT 偏移量（已校验不会溢出 Int） */
    val offset: Int
        get() = ((page - 1L) * size).toInt()

    companion object {
        /**
         * 校验并归一化分页参数：不传用默认值，非法值一律 400。
         *
         * @param defaultSize 不传 size 时的默认条数
         * @param maxSize     size 上限（含）
         */
        fun of(
            page: Int?,
            size: Int?,
            defaultSize: Int,
            maxSize: Int
        ): PageQuery {
            val p = page ?: 1
            val s = size ?: defaultSize
            if (p < 1) throw BizException.badRequest("page 必须大于等于 1")
            if (s < 1 || s > maxSize) throw BizException.badRequest("size 必须在 1~$maxSize 之间")
            if ((p - 1L) * s > Int.MAX_VALUE) throw BizException.badRequest("page 超出可查询范围")
            return PageQuery(p, s)
        }
    }
}
