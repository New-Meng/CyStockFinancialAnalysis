package com.example.StocktKtService.service.reptilecallv2.query

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.model.PageQuery
import com.example.StocktKtService.common.model.PageResult
import com.example.StocktKtService.model.reptilecallv2.query.IndustryClassifyItem
import com.example.StocktKtService.model.reptilecallv2.query.IndustryMemberItem
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockIndustryClassifyMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockIndustryMemberMapper
import org.springframework.stereotype.Service

/**
 * 申万行业 v2 查询：行业分类树分页 + 按一/二/三级行业查个股。
 *
 * 与同步任务体系相互独立：只做只读查询，不读写 sync_task_v2 等任务表；
 * 数据由 INDUSTRY 任务（一次同时同步分类与成分股）或两个单次同步接口负责写入。
 *
 * 查询口径：
 *  - 行业分类 [classify]：level（L1/L2/L3）与 parentCode（上级 index_code）可组合，实现
 *    「查一级分类」「查某一级下的二级分类」「查某一二级下的三级分类」；name 为行业名称包含匹配；
 *    indexCode 为指数代码精确匹配（股票列表点击某申万行业跳转时带 level + indexCode 定位单个节点）；
 *  - 成分股 [stocks]：l1Code / l2Code / l3Code 三个级别代码任意组合（交集），至少传一个；
 *    表内只存 is_new=Y 的当前归属，不按历史过滤。
 *
 * 分页默认 size=50（需求指定），上限 100；非法分页参数由 PageQuery 统一返回 400。
 */
@Service
class IndustryQueryService(
    private val classifyMapper: StockIndustryClassifyMapper,
    private val memberMapper: StockIndustryMemberMapper
) {

    /**
     * 分页查询申万行业分类。
     *
     * parentCode 传上级的 indexCode（如 801010.SI，推荐）或直接传上级的 industryCode（如 110000）都可以：
     * 上游 index_classify 的 parent_code 存的是上级 industry_code，这里先按 index_code 查节点解析出
     * 该节点的 industry_code 再按 parent_code 过滤，查不到就把入参原样当 industry_code 用（兼容两种传法）。
     *
     * @param level      行业分级过滤：L1 / L2 / L3（大小写不敏感；不传查全部分级，传其它值 400）
     * @param parentCode 父级行业过滤（上级 indexCode 如 801010.SI，或上级 industryCode 如 110000；不传不过滤）
     * @param name       行业名称包含匹配（不传不过滤）
     * @param indexCode  指数代码精确过滤（如 801010.SI，大小写不敏感；不传不过滤）。股票列表点击某个申万行业时
     *                   带 level + indexCode 跳转本页，定位到该行业节点
     */
    fun classify(
        level: String?,
        parentCode: String?,
        name: String?,
        indexCode: String?,
        page: Int?,
        size: Int?
    ): PageResult<IndustryClassifyItem> {
        val q = PageQuery.of(page, size, DEFAULT_PAGE_SIZE, MAX_PAGE_SIZE)

        val levelFilter = level?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (levelFilter != null && levelFilter !in ALLOWED_LEVELS) {
            throw BizException.badRequest("level 只支持 L1（一级）/ L2（二级）/ L3（三级）")
        }
        val parentInput = parentCode?.trim()?.takeIf { it.isNotEmpty() }
        val parentFilter = parentInput?.let { input ->
            classifyMapper.selectByIndexCode(input)?.industryCode?.takeIf { it.isNotBlank() } ?: input
        }
        val nameFilter = name?.trim()?.takeIf { it.isNotEmpty() }
        val indexCodeFilter = indexCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }

        val total = classifyMapper.countByFilter(levelFilter, parentFilter, nameFilter, indexCodeFilter)
        val items = if (total == 0L) {
            emptyList()
        } else {
            classifyMapper.selectPage(levelFilter, parentFilter, nameFilter, indexCodeFilter, q.offset, q.size)
                .map { IndustryClassifyItem.from(it) }
        }
        return PageResult.of(items, total, q.page, q.size)
    }

    /**
     * 查询某个行业节点从根到自身的完整路径（面包屑 / 返回上级用）。
     *
     * 沿 parent_code（上级的 industry_code）逐级向上回溯：L3 → L2 → L1，按 level 限定查父节点，
     * 任一环缺失或成环即停止（不报错），返回顺序为「一级 → 二级 → 三级」。
     * 入参 indexCode 不存在时返回空列表（不是错误）；indexCode 为空返回 400。
     *
     * @param indexCode 行业指数代码（如 801013.SI，大小写不敏感）
     */
    fun classifyPath(indexCode: String?): List<IndustryClassifyItem> {
        val code = indexCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
            ?: throw BizException.badRequest("indexCode 不能为空（如 801010.SI）")
        val node = classifyMapper.selectByIndexCode(code) ?: return emptyList()

        val chain = mutableListOf(node)
        val visited = mutableSetOf(node.indexCode)
        var current = node
        while (!current.level.equals("L1", ignoreCase = true)) {
            val parentLevel = when (current.level.uppercase()) {
                "L3" -> "L2"
                "L2" -> "L1"
                else -> null
            } ?: break
            val parentCode = current.parentCode?.trim()?.takeIf { it.isNotEmpty() && it != "0" } ?: break
            val parent = classifyMapper.selectByIndustryCode(parentCode, parentLevel) ?: break
            if (!visited.add(parent.indexCode)) break
            chain.add(parent)
            current = parent
        }
        return chain.asReversed().map { IndustryClassifyItem.from(it) }
    }

    /**
     * 按申万一/二/三级行业代码分页查询个股。
     *
     * 三个代码都可选，但至少传一个；同时传多个时取交集（如 l1Code + l2Code 只返回该二级行业下的股票）。
     * 查不到返回空分页（total=0），不视为错误。
     *
     * @param l1Code 申万一级行业代码（如 801010.SI）
     * @param l2Code 申万二级行业代码（如 801011.SI）
     * @param l3Code 申万三级行业代码
     */
    fun stocks(
        l1Code: String?,
        l2Code: String?,
        l3Code: String?,
        page: Int?,
        size: Int?
    ): PageResult<IndustryMemberItem> {
        val q = PageQuery.of(page, size, DEFAULT_PAGE_SIZE, MAX_PAGE_SIZE)

        val l1 = l1Code?.trim()?.takeIf { it.isNotEmpty() }
        val l2 = l2Code?.trim()?.takeIf { it.isNotEmpty() }
        val l3 = l3Code?.trim()?.takeIf { it.isNotEmpty() }
        if (l1 == null && l2 == null && l3 == null) {
            throw BizException.badRequest("l1Code / l2Code / l3Code 至少传一个（申万一/二/三级行业代码）")
        }

        val total = memberMapper.countByFilter(l1, l2, l3)
        val items = if (total == 0L) {
            emptyList()
        } else {
            memberMapper.selectPage(l1, l2, l3, q.offset, q.size)
                .map { IndustryMemberItem.from(it) }
        }
        return PageResult.of(items, total, q.page, q.size)
    }

    private companion object {
        /** 需求指定：申万行业分类默认一页 50 个 */
        const val DEFAULT_PAGE_SIZE = 50
        const val MAX_PAGE_SIZE = 100
        val ALLOWED_LEVELS = setOf("L1", "L2", "L3")
    }
}
