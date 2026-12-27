package com.example.StocktKtService.mybatis.mapper.reptilecallv2

import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockIndustryMemberEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

/**
 * stock_industry_member_v2（申万行业成分股，当前最新归属）的数据访问接口。
 *
 * SQL 位于 resources/mappers/reptilecallv2/StockIndustryMemberMapper.xml，
 * namespace 必须等于本接口全限定名，statement id 必须等于方法名。
 *
 * 同步策略是「全量快照替换」：调用方在同一本地事务里先 [deleteAll] 再分批 [insertBatch]。
 * 上游只返回当前 is_new=Y 的快照，不再出现的旧归属（股票调出/换行业）必须靠整表替换清掉，
 * 所以这里刻意不提供 upsert。
 */
@Mapper
interface StockIndustryMemberMapper {

    /**
     * 批量纯插入（不做 ON DUPLICATE KEY），配合 [deleteAll] 做整表替换。
     *
     * @param list 单批数据，调用方负责分批与去重
     * @return 实际插入行数
     */
    fun insertBatch(@Param("list") list: List<StockIndustryMemberEntity>): Int

    /** 清空整表（全量快照替换的第一步，与 insertBatch 在同一事务内） */
    fun deleteAll(): Int

    /** 表内总条数（同步后日志核对用） */
    fun countAll(): Long

    /**
     * 按行业条件统计成分股数（与 [selectPage] 共用 XML 里的 IndustryMemberFilter 片段）。
     * 三个条件都可单独使用，同时传时取交集（如 l1Code + l2Code 查某二级行业）。
     *
     * @param l1Code 申万一级行业代码（精确匹配；空 = 不过滤）
     * @param l2Code 申万二级行业代码（精确匹配；空 = 不过滤）
     * @param l3Code 申万三级行业代码（精确匹配；空 = 不过滤）
     */
    fun countByFilter(
        @Param("l1Code") l1Code: String?,
        @Param("l2Code") l2Code: String?,
        @Param("l3Code") l3Code: String?
    ): Long

    /**
     * 按行业条件分页查询成分股，按 ts_code 升序（分页顺序稳定）。
     * 条件语义与 [countByFilter] 完全一致；offset 为 LIMIT 偏移量（已由 PageQuery 校验不溢出）。
     */
    fun selectPage(
        @Param("l1Code") l1Code: String?,
        @Param("l2Code") l2Code: String?,
        @Param("l3Code") l3Code: String?,
        @Param("offset") offset: Int,
        @Param("limit") limit: Int
    ): List<StockIndustryMemberEntity>
}
