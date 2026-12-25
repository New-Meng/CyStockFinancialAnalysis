package com.example.StocktKtService.service.reptilecallv2.query

import com.example.StocktKtService.common.model.PageQuery
import com.example.StocktKtService.common.model.PageResult
import com.example.StocktKtService.model.reptilecallv2.query.StockBasicItem
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockCodeNameMapper
import org.springframework.stereotype.Service

/**
 * v2 股票基础信息查询（stock_code_name_v2）。
 *
 * 与同步任务体系相互独立：只做只读分页查询，不读写 sync_task_v2 等任务表；
 * 数据由 STOCK_BASIC 任务或 POST /api/v2/reptile/sync-stock-list 负责写入。
 *
 * 过滤口径：
 *  - symbol：股票代码，精确匹配（不带后缀，如 600519）；若入参带 '.' 则按 ts_code 精确匹配（兼容 600519.SH）；
 *  - name / area / industry / actEntType：包含匹配（LIKE '%值%'）；
 *  - 所有条件都为空表示不过滤，按 ts_code 升序分页返回全部。
 */
@Service
class StockQueryService(
    private val stockCodeNameMapper: StockCodeNameMapper
) {

    fun list(
        symbol: String?,
        name: String?,
        area: String?,
        industry: String?,
        actEntType: String?,
        page: Int?,
        size: Int?
    ): PageResult<StockBasicItem> {
        val q = PageQuery.of(page, size, DEFAULT_PAGE_SIZE, MAX_PAGE_SIZE)

        // 代码：带 '.' 视为 ts_code（转大写匹配后缀），否则按不带后缀的 symbol 精确匹配
        val symbolRaw = symbol?.trim().orEmpty()
        val symbolFilter: String?
        val tsCodeFilter: String?
        if (symbolRaw.isEmpty()) {
            symbolFilter = null
            tsCodeFilter = null
        } else if (symbolRaw.contains('.')) {
            symbolFilter = null
            tsCodeFilter = symbolRaw.uppercase()
        } else {
            symbolFilter = symbolRaw
            tsCodeFilter = null
        }
        val nameFilter = name?.trim()?.takeIf { it.isNotEmpty() }
        val areaFilter = area?.trim()?.takeIf { it.isNotEmpty() }
        val industryFilter = industry?.trim()?.takeIf { it.isNotEmpty() }
        val actEntTypeFilter = actEntType?.trim()?.takeIf { it.isNotEmpty() }

        val total = stockCodeNameMapper.countByFilter(
            symbolFilter, tsCodeFilter, nameFilter, areaFilter, industryFilter, actEntTypeFilter
        )
        val items = if (total == 0L) {
            emptyList()
        } else {
            stockCodeNameMapper.selectPage(
                symbolFilter, tsCodeFilter, nameFilter, areaFilter, industryFilter, actEntTypeFilter,
                q.offset, q.size
            ).map { StockBasicItem.from(it) }
        }
        return PageResult.of(items, total, q.page, q.size)
    }

    private companion object {
        const val DEFAULT_PAGE_SIZE = 20
        const val MAX_PAGE_SIZE = 100
    }
}
