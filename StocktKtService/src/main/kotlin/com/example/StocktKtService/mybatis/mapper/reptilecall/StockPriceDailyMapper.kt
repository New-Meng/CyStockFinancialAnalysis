package com.example.StocktKtService.mybatis.mapper.reptilecall

import com.example.StocktKtService.mybatis.entity.reptilecall.StockPriceDailyEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param
import java.time.LocalDate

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

    /**
     * 该股票在某个复权口径下已落库的最新交易日。
     *
     * 历史股价增量拉取的「水位线」：返回 null 表示这只股票一行都没有，需要从头拉；
     * 返回非 null 就从这一天（含）往后拉，库里已有的部分不再回填。
     *
     * 走 uk_code_date_adjust 的 (code, ...) 前缀，额外带 adjust 过滤，代价可忽略。
     *
     * @return 最新交易日；无数据时为 null
     */
    fun selectMaxTradeDate(
        @Param("code") code: String,
        @Param("adjust") adjust: String
    ): LocalDate?
}
