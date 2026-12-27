package com.example.StocktKtService.mybatis.mapper.reptilecallv2

import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockIndustryClassifyEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

/**
 * stock_industry_classify_v2（申万行业分类）的数据访问接口。
 *
 * SQL 位于 resources/mappers/reptilecallv2/StockIndustryClassifyMapper.xml，
 * namespace 必须等于本接口全限定名，statement id 必须等于方法名。
 *
 * 同步策略是「全量快照替换」：调用方在同一个本地事务里先 [deleteAll] 再分批 [insertBatch]，
 * 所以没有 upsert 方法；唯一键 uk_index_code 仍保留，防止同批数据出现重复节点。
 */
@Mapper
interface StockIndustryClassifyMapper {

    /**
     * 批量纯插入（不做 ON DUPLICATE KEY），配合 [deleteAll] 做整表替换。
     *
     * @param list 单批数据，调用方负责分批与去重（同批出现重复 index_code 会违反唯一键）
     * @return 实际插入行数
     */
    fun insertBatch(@Param("list") list: List<StockIndustryClassifyEntity>): Int

    /** 清空整表（全量快照替换的第一步，与 insertBatch 在同一事务内） */
    fun deleteAll(): Int

    /** 表内总条数（同步后日志核对用） */
    fun countAll(): Long

    /**
     * 按指数代码（index_code，如 801010.SI）查单个行业节点。
     *
     * 上游 index_classify 的 parent_code 存的是上级的 industry_code（如 110000），
     * 查询接口传上级 index_code 时用它解析出上级的 industry_code 再按 parent_code 过滤。
     */
    fun selectByIndexCode(@Param("indexCode") indexCode: String): StockIndustryClassifyEntity?

    /**
     * 按行业代码（industry_code，如 110100）查单个行业节点，可带 level 限定（industry_code 跨层级可能重复）。
     *
     * 用途：行业分类树向上回溯父级（上一条目 parent_code 存的是上级的 industry_code），
     * 配合 [selectByIndexCode] 拼出「根 → 当前节点」的完整路径（/classify/path）。
     */
    fun selectByIndustryCode(
        @Param("industryCode") industryCode: String,
        @Param("level") level: String?
    ): StockIndustryClassifyEntity?

    /**
     * 按行业代码（industry_code，如 110101）反查指数代码（index_code，如 850111.SI）。
     *
     * 股票列表按行业筛选时，成分股表存的是 index_code；调用方若直接传 industry_code，
     * 先用本方法换成 index_code 再过滤。industry_code 跨层级理论上可能重复，因此可带上 level 限定。
     */
    fun selectIndexCodeByIndustryCode(
        @Param("industryCode") industryCode: String,
        @Param("level") level: String?
    ): String?

    /**
     * 按条件统计行业节点数（与 [selectPage] 共用 XML 里的 IndustryClassifyFilter 片段，保证总数与列表同口径）。
     *
     * @param level      行业分级 L1 / L2 / L3（精确匹配；空 = 不过滤）
     * @param parentCode 父级行业代码（精确匹配，查某行业的下级分类；空 = 不过滤）
     * @param name       行业名称（包含匹配）
     * @param indexCode  指数代码（精确匹配，如 801010.SI；空 = 不过滤）
     */
    fun countByFilter(
        @Param("level") level: String?,
        @Param("parentCode") parentCode: String?,
        @Param("name") name: String?,
        @Param("indexCode") indexCode: String?
    ): Long

    /**
     * 按条件分页查询行业节点，按 level、index_code 升序（分页顺序稳定）。
     * 条件语义与 [countByFilter] 完全一致；offset 为 LIMIT 偏移量（已由 PageQuery 校验不溢出）。
     */
    fun selectPage(
        @Param("level") level: String?,
        @Param("parentCode") parentCode: String?,
        @Param("name") name: String?,
        @Param("indexCode") indexCode: String?,
        @Param("offset") offset: Int,
        @Param("limit") limit: Int
    ): List<StockIndustryClassifyEntity>
}
