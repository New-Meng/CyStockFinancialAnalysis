package com.example.StocktKtService.mybatis.mapper.reptilecall

import com.example.StocktKtService.mybatis.entity.reptilecall.StockShareholderTotalEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

/**
 * stock_shareholder_total 表的数据访问接口。
 *
 * SQL 位于 resources/mappers/reptilecall/StockShareholderTotalMapper.xml，
 * namespace 必须等于本接口全限定名，statement id 必须等于方法名。
 */
@Mapper
interface StockShareholderTotalMapper {

    /**
     * 批量插入或更新，依赖表上的唯一索引 uk_code_end_date。
     *
     * @param list 单批数据，调用方负责分批（500 条一批），避免 SQL 过长
     * @return 受影响行数。MySQL 对 ON DUPLICATE KEY UPDATE 的计数规则是
     *         新增算 1、更新算 2、值未变算 0，所以这个数不等于 list.size
     */
    fun upsertBatch(@Param("list") list: List<StockShareholderTotalEntity>): Int
}
