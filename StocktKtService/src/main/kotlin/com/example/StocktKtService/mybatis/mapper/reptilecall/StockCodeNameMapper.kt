package com.example.StocktKtService.mybatis.mapper.reptilecall

import com.example.StocktKtService.mybatis.entity.reptilecall.StockCodeNameEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

/**
 * stock_code_name 表的数据访问接口。
 *
 * 标 @Mapper 即可：由 MyBatisMapperConfig 上的 @MapperScan 统一扫描
 * （扫 com.example.StocktKtService.mybatis.mapper 整个包，只收带 @Mapper 的接口）。
 * 之所以不再依赖 starter 的自动扫描，见该配置类的注释：v2 引入了同短名的
 * reptilecallv2.StockCodeNameMapper，默认 bean 名会撞车。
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

    /**
     * 股票总只数。
     *
     * 批量同步用它判断「有没有可跑的股票」：表建好了但是空的，跑批会一次都不执行就
     * 以 FINISHED 结束，调用方从接口上看不出「是跑完了还是没数据」，这属于必须当场拒绝的静默错误。
     */
    fun countAll(): Long
}
