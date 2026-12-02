package com.example.StocktKtService.mybatis.mapper.reptilecall

import com.example.StocktKtService.mybatis.entity.reptilecall.StockCodeNameEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

/**
 * stock_code_name 表的数据访问接口。
 *
 * 标 @Mapper 即可：mybatis-spring-boot-starter 会从主类所在包
 * com.example.StocktKtService 往下递归扫描，本接口在子包内，能被扫到。
 * 因此不需要在启动类上加 @MapperScan（加了反而可能重复注册）。
 *
 * SQL 位于 resources/mappers/reptilecall/StockCodeNameMapper.xml，
 * namespace 必须等于本接口全限定名，statement id 必须等于方法名。
 */
@Mapper
interface StockCodeNameMapper {

    /**
     * 批量插入或更新，依赖表上的唯一索引 uk_code。
     *
     * 同一 code 已存在时只更新 name / type，不产生新行，
     * 所以「同步」接口可以反复调用而不会堆出重复数据。
     *
     * @param list 单批数据，调用方负责分批（建议 500 条一批），避免 SQL 过长
     * @return 受影响行数：MySQL 对 ON DUPLICATE KEY UPDATE 的计数规则是
     *         新增算 1、更新算 2、值未变算 0，所以这个数不等于 list.size
     */
    fun upsertBatch(@Param("list") list: List<StockCodeNameEntity>): Int
}
