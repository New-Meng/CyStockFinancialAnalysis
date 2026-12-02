package com.example.StocktKtService.mybatis.mapper.reptilecall

import com.example.StocktKtService.mybatis.entity.reptilecall.StockFinancialIndicatorEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

/**
 * stock_financial_indicator 表的数据访问接口。
 *
 * SQL 位于 resources/mappers/reptilecall/StockFinancialIndicatorMapper.xml。
 */
@Mapper
interface StockFinancialIndicatorMapper {

    /**
     * 批量插入或更新，依赖表上的唯一索引 uk_code_report_metric。
     *
     * 单只股票一次同步约 50 期 × 24 指标 ≈ 1200 行，按 500 条一批共 3 批。
     *
     * @param list 单批数据，调用方负责分批
     * @return 受影响行数（新增 1 / 更新 2 / 未变 0，不等于 list.size）
     */
    fun upsertBatch(@Param("list") list: List<StockFinancialIndicatorEntity>): Int
}
