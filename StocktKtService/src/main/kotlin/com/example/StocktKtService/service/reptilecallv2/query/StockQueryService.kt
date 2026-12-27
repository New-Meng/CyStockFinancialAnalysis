package com.example.StocktKtService.service.reptilecallv2.query

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.model.PageQuery
import com.example.StocktKtService.common.model.PageResult
import com.example.StocktKtService.model.reptilecallv2.query.StockBasicItem
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockCodeNameMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockIndustryClassifyMapper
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
 *  - industryType / industryLevel / industryCode：行业分类过滤。只有传了 industryType（编制行业类型）才生效，
 *    没传类型时等级与代码一律忽略（传了也不管）；目前仅接入 SW（申万），数据在 stock_industry_member_v2；
 *  - 所有条件都为空表示不过滤，按 ts_code 升序分页返回全部。
 */
@Service
class StockQueryService(
    private val stockCodeNameMapper: StockCodeNameMapper,
    private val stockIndustryClassifyMapper: StockIndustryClassifyMapper
) {

    fun list(
        symbol: String?,
        name: String?,
        area: String?,
        industry: String?,
        actEntType: String?,
        industryType: String?,
        industryLevel: String?,
        industryCode: String?,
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

        // 行业分类过滤：类型不传则等级/代码全部忽略（不校验、不生效）；传类型才继续解析等级与代码
        val typeFilter = normalizeIndustryType(industryType)
        val levelFilter: String?
        val codeFilter: String?
        if (typeFilter == null) {
            levelFilter = null
            codeFilter = null
        } else {
            levelFilter = normalizeIndustryLevel(industryLevel)
            codeFilter = normalizeIndustryCode(industryCode, levelFilter)
        }

        val total = stockCodeNameMapper.countByFilter(
            symbolFilter, tsCodeFilter, nameFilter, areaFilter, industryFilter, actEntTypeFilter,
            typeFilter, levelFilter, codeFilter
        )
        val items = if (total == 0L) {
            emptyList()
        } else {
            stockCodeNameMapper.selectPage(
                symbolFilter, tsCodeFilter, nameFilter, areaFilter, industryFilter, actEntTypeFilter,
                typeFilter, levelFilter, codeFilter, q.offset, q.size
            ).map { StockBasicItem.from(it) }
        }
        return PageResult.of(items, total, q.page, q.size)
    }

    /**
     * 归一化编制行业类型：空 = 不按行业分类过滤；只接受 SW（申万）/ CSI（中证）。
     * 中证行业分类尚未接入（无对应同步表），显式 400 比返回空列表更不容易被误读为「该行业没有股票」。
     */
    private fun normalizeIndustryType(industryType: String?): String? {
        val raw = industryType?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when (raw.uppercase()) {
            "SW", "申万" -> INDUSTRY_TYPE_SW
            "CSI", "中证" -> throw BizException.badRequest(
                "中证（CSI）行业分类数据尚未接入，当前仅支持 SW（申万）"
            )
            else -> throw BizException.badRequest("industryType 只支持 SW（申万）/ CSI（中证）")
        }
    }

    /** 归一化行业分类等级：空 = 不限等级；只接受 L1 / L2 / L3（大小写不敏感） */
    private fun normalizeIndustryLevel(industryLevel: String?): String? {
        val level = industryLevel?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        if (level !in ALLOWED_INDUSTRY_LEVELS) {
            throw BizException.badRequest("industryLevel 只支持 L1（一级）/ L2（二级）/ L3（三级）")
        }
        return level
    }

    /**
     * 归一化行业分类代码：申万成分股表存的是 index_code（如 850111.SI）。
     * 入参带 '.' 视为 index_code 直接使用；纯数字视为 industry_code（如 110101），
     * 用行业分类表反查成 index_code；查不到就原样返回（查不到成分股 = 空结果，不报错）。
     */
    private fun normalizeIndustryCode(industryCode: String?, level: String?): String? {
        val code = industryCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        if (code.contains('.')) return code
        return stockIndustryClassifyMapper.selectIndexCodeByIndustryCode(code, level) ?: code
    }

    private companion object {
        const val DEFAULT_PAGE_SIZE = 20
        const val MAX_PAGE_SIZE = 100
        const val INDUSTRY_TYPE_SW = "SW"
        val ALLOWED_INDUSTRY_LEVELS = setOf("L1", "L2", "L3")
    }
}
