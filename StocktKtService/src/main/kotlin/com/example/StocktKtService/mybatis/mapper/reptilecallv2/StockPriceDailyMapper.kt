package com.example.StocktKtService.mybatis.mapper.reptilecallv2

import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockPriceDailyEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param
import java.time.LocalDate

/**
 * stock_price_daily_v2 表的数据访问接口。
 *
 * 与 v1 的 `reptilecall.StockPriceDailyMapper` **类短名相同、包不同**：
 * 两张表的键不同（v1 是 code + trade_date + adjust，v2 是 ts_code + trade_date），
 * 列集合也不同（v1 是腾讯口径的 turnover/volume，v2 是 tushare daily_basic 的
 * turnover_rate/pe/pb/dv_ratio/total_mv…），混在一个 XML 里只会让两边都难改。
 *
 * bean 名由 MyBatisMapperConfig 统一换成全限定名，同短名不会互相覆盖，这里不用处理。
 *
 * 只有 upsertBatch 一个方法：v2 的同步是「给什么参数拉什么区间」，没有 v1 那种
 * 「查水位线后算增量缺口」的逻辑，所以不需要 selectMaxTradeDate。
 * 将来要做增量，再按 (ts_code) 加一个 MAX(trade_date) 查询即可，唯一索引的最左前缀正好覆盖。
 */
@Mapper
interface StockPriceDailyMapper {

    /**
     * 批量插入或更新，依赖表上的唯一索引 uk_ts_code_trade_date。
     *
     * 同一 (ts_code, trade_date) 已存在时覆盖指标列，不产生新行，
     * 所以同一段区间可以反复同步。
     *
     * @param list 单批数据，调用方负责分批（500 条一批），避免 SQL 过长
     * @return 受影响行数：MySQL 对 ON DUPLICATE KEY UPDATE 的计数是
     *         新增算 1、更新算 2、值未变算 0，所以这个数不等于 list.size
     */
    fun upsertBatch(@Param("list") list: List<StockPriceDailyEntity>): Int

    /**
     * 查询单只股票在 [startDate, endDate] 内的每日指标，按 trade_date 升序（图表基准序列）。
     *
     * 命中唯一索引 uk_ts_code_trade_date 的最左前缀 + 范围扫描，无需额外索引。
     * 列全部显式映射到 [StockPriceDailyEntity]（项目没开驼峰自动映射，`close` 是关键字）。
     */
    fun selectRange(
        @Param("tsCode") tsCode: String,
        @Param("startDate") startDate: LocalDate,
        @Param("endDate") endDate: LocalDate
    ): List<StockPriceDailyEntity>
}
