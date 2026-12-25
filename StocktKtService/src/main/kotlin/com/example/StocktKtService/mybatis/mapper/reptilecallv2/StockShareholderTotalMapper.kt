package com.example.StocktKtService.mybatis.mapper.reptilecallv2

import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockShareholderTotalEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param
import java.time.LocalDate

/**
 * stock_shareholder_total_v2 表的数据访问接口。
 *
 * 与 v1 的 `reptilecall.StockShareholderTotalMapper` 类短名相同、包不同：
 * v1 是东财的 13 列衍生指标，v2 是 tushare 的 4 列原始数据，SQL 没有可复用的部分。
 *
 * 另外提供 countAll：这张表小（单只股票一百多期、全市场几千条量级），
 * 同步后顺手数一遍总行数，比翻批次日志更快定位「同步了 108 条但表里只有 3 条」这类问题。
 */
@Mapper
interface StockShareholderTotalMapper {

    /**
     * 批量插入或更新，依赖唯一索引 uk_ts_code_end_date。
     *
     * @param list 单批数据，调用方负责分批（500 条一批）
     * @return 受影响行数（新增 1 / 更新 2 / 未变 0），不等于 list.size
     */
    fun upsertBatch(@Param("list") list: List<StockShareholderTotalEntity>): Int

    /** 表内总条数，仅用于同步日志核对 */
    fun countAll(): Long

    /**
     * 查询单只股票在 [startDate, endDate] 内的股东户数（按报告期末 end_date 筛区间），按 end_date 升序。
     * 命中唯一索引 uk_ts_code_end_date 的最左前缀。
     */
    fun selectRange(
        @Param("tsCode") tsCode: String,
        @Param("startDate") startDate: LocalDate,
        @Param("endDate") endDate: LocalDate
    ): List<StockShareholderTotalEntity>
}
