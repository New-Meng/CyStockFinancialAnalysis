package com.example.StocktKtService.mybatis.mapper.reptilecall

import com.example.StocktKtService.mybatis.entity.reptilecall.StockPriceDailyEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

/**
 * stock_price_daily 表的数据访问接口。
 *
 * SQL 位于 resources/mappers/reptilecall/StockPriceDailyMapper.xml。
 */
@Mapper
interface StockPriceDailyMapper {

    /**
     * 批量插入或更新，依赖表上的唯一索引 uk_code_date_adjust。
     *
     * 注意：同一个 (code, trade_date) 在不复权/前复权/后复权下是三行，
     * 所以 adjust 必须一起进唯一索引，否则三种口径会互相覆盖。
     *
     * @param list 单批数据，调用方负责分批（500 条一批）
     * @return 受影响行数（新增 1 / 更新 2 / 未变 0，不等于 list.size）
     */
    fun upsertBatch(@Param("list") list: List<StockPriceDailyEntity>): Int
}
