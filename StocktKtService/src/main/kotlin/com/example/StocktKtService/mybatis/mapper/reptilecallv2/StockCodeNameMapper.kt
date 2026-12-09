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
}
