package com.example.StocktKtService.common.model

import io.swagger.v3.oas.annotations.media.Schema

/**
 * 通用分页出参。
 *
 * 约定：
 *  - page 从 1 开始；size 为每页条数；
 *  - pages = ceil(total / size)，total 为 0 时 pages 为 0（不是 1），方便前端判断「无数据」；
 *  - items 是当前页数据，页码超出范围时返回空列表、total 不变。
 */
@Schema(description = "通用分页结果")
data class PageResult<T>(
    @get:Schema(description = "符合条件的记录总数", example = "35")
    val total: Long,

    @get:Schema(description = "页码（从 1 开始）", example = "1")
    val page: Int,

    @get:Schema(description = "每页条数", example = "20")
    val size: Int,

    @get:Schema(description = "总页数（total 为 0 时为 0）", example = "2")
    val pages: Long,

    @get:Schema(description = "当前页数据")
    val items: List<T>
) {
    companion object {
        /** 总页数：total 为 0 返回 0 */
        fun pagesOf(total: Long, size: Int): Long =
            if (total <= 0L) 0L else (total + size - 1) / size

        fun <T> of(items: List<T>, total: Long, page: Int, size: Int): PageResult<T> =
            PageResult(total = total, page = page, size = size, pages = pagesOf(total, size), items = items)
    }
}
