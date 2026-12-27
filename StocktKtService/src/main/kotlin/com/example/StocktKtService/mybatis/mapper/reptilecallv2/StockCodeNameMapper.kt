package com.example.StocktKtService.mybatis.mapper.reptilecallv2

import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockCodeNameEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

/**
 * stock_code_name_v2 表的数据访问接口。
 *
 * 与 v1 的 `reptilecall.StockCodeNameMapper` 分开两个接口（而不是在同一个 Mapper 里加方法）：
 * 两张表的字段集合完全不兼容，放在一起只会让 XML 里混着两套列清单，读起来更累。
 *
 * 两个接口短名相同，靠包区分；Spring 的默认 bean 名只取短名，会撞车，
 * 因此全局 Mapper 扫描改成「全限定名做 bean 名」，见 MyBatisMapperConfig。这一点不用在这里处理。
 *
 * SQL 位于 resources/mappers/reptilecallv2/StockCodeNameMapper.xml，
 * namespace 必须等于本接口全限定名，statement id 必须等于方法名。
 */
@Mapper
interface StockCodeNameMapper {

    /**
     * 批量插入或更新，依赖表上的唯一索引 uk_ts_code。
     *
     * 同一 ts_code 已存在时更新其余 16 个字段，不产生新行，
     * 所以「同步」接口可以反复调用而不会堆出重复数据。
     *
     * @param list 单批数据，调用方负责分批（500 条一批），避免 SQL 过长
     * @return 受影响行数：MySQL 对 ON DUPLICATE KEY UPDATE 的计数是
     *         新增算 1、更新算 2、值未变算 0，所以这个数不等于 list.size
     */
    fun upsertBatch(@Param("list") list: List<StockCodeNameEntity>): Int

    /**
     * v2 股票总只数。
     *
     * 和 v1 一样用于「同步完到底进了多少」的核对：只看接口返回的 saved 不够直观，
     * 直接数一遍表更快（表只有几千行，COUNT(*) 可忽略）。
     */
    fun countAll(): Long

    /**
     * 全部 ts_code，**按 ts_code 升序**。
     *
     * 给「合计同步」当循环名单用。排序不是可有可无的：
     * 断点续跑时靠账本判断哪些股票已经成功过，但进度展示、失败排查、
     * 以及「停在第 3000 只」这类描述都要求两轮遍历的顺序一致，
     * 否则同一份数据两次跑出来的「第几只」对不上。
     *
     * 只取 ts_code 一列：这一轮只需要代码，名字/行业等字段用不上，
     * 传 17 列会让 5 千多行的结果集多出几倍的内存占用。
     */
    fun selectAllTsCodes(): List<String>

    /**
     * 按条件统计股票条数（与 [selectPage] 共用 XML 里的 StockBasicFilter 片段，保证总数与列表同口径）。
     *
     * @param symbol        代码（不带后缀，精确匹配 symbol）；与 tsCode 二选一，由调用方按入参含不含 '.' 决定
     * @param tsCode        TS 代码（带后缀，精确匹配 ts_code）
     * @param name          股票名称（模糊）
     * @param area          地区（模糊）
     * @param industry      行业（模糊）
     * @param actEntType    实控人企业性质（模糊，列 act_ent_type）
     * @param industryType  行业分类编制类型：仅传 SW（申万）时生效（Service 已校验，空 = 不按行业分类过滤）
     * @param industryLevel 行业分类等级 L1 / L2 / L3（仅在 industryType 非空时参与过滤；空 = 不限等级）
     * @param industryCode  行业分类代码，已由 Service 归一化为申万 index_code（空 = 不限代码）
     */
    fun countByFilter(
        @Param("symbol") symbol: String?,
        @Param("tsCode") tsCode: String?,
        @Param("name") name: String?,
        @Param("area") area: String?,
        @Param("industry") industry: String?,
        @Param("actEntType") actEntType: String?,
        @Param("industryType") industryType: String?,
        @Param("industryLevel") industryLevel: String?,
        @Param("industryCode") industryCode: String?
    ): Long

    /**
     * 按条件分页查询股票基础信息，按 ts_code 升序（分页顺序稳定）。
     * 条件语义与 [countByFilter] 完全一致；offset 为 LIMIT 偏移量（已由 PageQuery 校验不溢出）。
     *
     * 结果额外 LEFT JOIN stock_industry_member_v2 带出当前申万一/二/三级行业（swL1Code/swL1Name 等 6 个字段），
     * 无申万归属时为 null；返回实体中其它查询不会填充这几个字段。
     */
    fun selectPage(
        @Param("symbol") symbol: String?,
        @Param("tsCode") tsCode: String?,
        @Param("name") name: String?,
        @Param("area") area: String?,
        @Param("industry") industry: String?,
        @Param("actEntType") actEntType: String?,
        @Param("industryType") industryType: String?,
        @Param("industryLevel") industryLevel: String?,
        @Param("industryCode") industryCode: String?,
        @Param("offset") offset: Int,
        @Param("limit") limit: Int
    ): List<StockCodeNameEntity>

    /**
     * 按 ts_code 或 symbol 精确查单只股票（图表接口按股票代码定位用，两个入参二选一，调用方已归一化）。
     * 查不到返回 null，由调用方翻译成 400「未找到股票」。
     */
    fun selectByTsCodeOrSymbol(
        @Param("tsCode") tsCode: String?,
        @Param("symbol") symbol: String?
    ): StockCodeNameEntity?
}
