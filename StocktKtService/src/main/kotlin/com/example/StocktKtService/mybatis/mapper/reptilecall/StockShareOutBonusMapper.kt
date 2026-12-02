package com.example.StocktKtService.mybatis.mapper.reptilecall

import com.example.StocktKtService.mybatis.entity.reptilecall.StockShareOutBonusEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

/**
 * stock_share_out_bonus 表的数据访问接口。
 *
 * SQL 位于 resources/mappers/reptilecall/StockShareOutBonusMapper.xml。
 */
@Mapper
interface StockShareOutBonusMapper {

    /**
     * 批量插入或更新，依赖表上的唯一索引 uk_code_report_period。
     *
     * @param list 单批数据，调用方负责分批（500 条一批）
     * @return 受影响行数（新增 1 / 更新 2 / 未变 0，不等于 list.size）
     */
    fun upsertBatch(@Param("list") list: List<StockShareOutBonusEntity>): Int
}
