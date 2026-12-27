package com.example.StocktKtService.mybatis.mapper.reptilecallv2

import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockCashflowStatementEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param
import java.time.LocalDate

/**
 * stock_cashflow_statement_v2 表的数据访问接口。
 *
 * 与另外两张报表的 Mapper 类短名不同、包相同，靠类名区分；
 * bean 名由 MybatisMapperConfig 统一换成全限定名，不会冲突。
 *
 * SQL 位于 resources/mappers/reptilecallv2/StockCashflowStatementMapper.xml，
 * namespace 必须等于本接口全限定名，statement id 必须等于方法名。
 */
@Mapper
interface StockCashflowStatementMapper {

    /**
     * 批量插入或更新，依赖唯一索引 uk_ts_code_end_report (ts_code, end_date, report_type)。
     *
     * 同一 (股票, 报告期, 报表类型) 已存在时覆盖其余列，不产生新行，
     * 所以同一只股票可以反复同步（重跑/修正数据都安全）。
     *
     * @param list 单批数据，调用方负责分批（500 条一批），避免 SQL 过长
     * @return 受影响行数：MySQL 对 ON DUPLICATE KEY UPDATE 的计数是
     *         新增算 1、更新算 2、值未变算 0，所以这个数不等于 list.size
     */
    fun upsertBatch(@Param("list") list: List<StockCashflowStatementEntity>): Int

    /** 表内总条数，仅用于同步日志核对 */
    fun countAll(): Long

    /**
     * 按报告期末 end_date 查询单只股票的报表历史（[startDate, endDate] 闭区间），
     * 按 end_date、report_type 升序返回整行（列名保持 tushare snake_case）。
     *
     * 返回 Map 而不是实体：报表列有一百多列，前端要完整展示，用 Map 免去再抄一份巨大 DTO；
     * 日期列的格式化（yyyy-MM-dd）与审计列（id / created_at / updated_at）的剔除在 Service 层统一处理。
     */
    fun selectRangeRows(
        @Param("tsCode") tsCode: String,
        @Param("startDate") startDate: LocalDate,
        @Param("endDate") endDate: LocalDate
    ): List<Map<String, Any?>>

    /**
     * 图表聚合专用：按报告期末区间查询单只股票 report_type='1'（合并报表，累计口径）的指定列。
     *
     * 只 SELECT `ann_date`、`end_date` 和 columns 指定的列，避免把 100 多列都查出来；
     * columns 必须是 [com.example.StocktKtService.model.reptilecallv2.query.StockIndicatorFields.STATEMENT_METRICS]
     * 中用到的报表列名（Service 已校验，不接收用户输入）。
     */
    fun selectChartFields(
        @Param("tsCode") tsCode: String,
        @Param("startDate") startDate: LocalDate,
        @Param("endDate") endDate: LocalDate,
        @Param("columns") columns: List<String>
    ): List<Map<String, Any?>>
}
