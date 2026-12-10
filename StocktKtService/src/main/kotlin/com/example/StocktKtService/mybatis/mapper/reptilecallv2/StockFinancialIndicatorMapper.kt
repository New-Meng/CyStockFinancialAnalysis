package com.example.StocktKtService.mybatis.mapper.reptilecallv2

import com.example.StocktKtService.model.reptilecallv2.IndicatorPeriodStat
import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockFinancialIndicatorEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param
import java.time.LocalDate

/**
 * stock_financial_indicator_v2 表的数据访问接口。
 *
 * 与 v1 的 `reptilecall.StockFinancialIndicatorMapper` **类短名相同、包不同**：
 * 两张表的形态不同（v1 长表按 metric_name 一行一指标，本表宽表一期一行），
 * SQL 的列清单差 160 多列，混在一个 XML 里只会让两边都难维护。
 * 命名沿用 v2 的约定：目录名带 v2，类名与 v1 保持一致，靠包区分。
 *
 * bean 名由 MyBatisMapperConfig 统一换成全限定名，同短名不会互相覆盖，这里不用处理。
 *
 * SQL 位于 resources/mappers/reptilecallv2/StockFinancialIndicatorMapper.xml，
 * namespace 必须等于本接口全限定名，statement id 必须等于方法名。
 */
@Mapper
interface StockFinancialIndicatorMapper {

    /**
     * 批量插入或更新，依赖表上的唯一索引 uk_ts_code_end_date。
     *
     * 同一 (ts_code, end_date) 已存在时覆盖其余 163 个指标列，不产生新行，
     * 所以「同步」接口可以反复调用而不会堆出重复期数。
     *
     * @param list 单批数据，调用方负责分批（500 条一批），避免 SQL 过长
     * @return 受影响行数：MySQL 对 ON DUPLICATE KEY UPDATE 的计数是
     *         新增算 1、更新算 2、值未变算 0，所以这个数不等于 list.size
     */
    fun upsertBatch(@Param("list") list: List<StockFinancialIndicatorEntity>): Int

    /**
     * v2 指标总行数（= 总期数）。
     *
     * 和 v1 一样用于「同步完到底进了多少期」的核对：单只股票只有几十期，
     * COUNT(*) 代价可忽略，比翻批次日志直观。
     */
    fun countAll(): Long

    /**
     * 表内最新的报告期（`MAX(end_date)`），表空时返回 null。
     *
     * 只给「增量刷新」算起点用：最新一期往前退 N 期就是这次要重刷的窗口。
     * 走的是 `end_date` 上的索引（uk_ts_code_end_date 的次列不能单独用，
     * 但 MySQL 会选 idx 或全索引扫描，一亿行以下都是毫秒级；真要更快可以加
     * `KEY idx_end_date`，目前 25 万行实测 < 5ms，先不加）。
     *
     * 注意它回答的是「库里最新到哪期」，**不是**「上游最新有哪期」——
     * 后者只有上游知道，所以增量窗口的真正锚点是「今天之前的最后一个季度末」，
     * 这个值只用来判断有没有缺口。
     */
    fun selectMaxEndDate(): LocalDate?

    /**
     * 每期已入库行数（`GROUP BY end_date`），给增量窗口的「空壳期」判定用。
     *
     * 为什么不只看账本：账本记的是「这一期跑过」，不代表「库里这一期是完整的」。
     * 上游截断、落库中途被打断、旧数据被误删，这三种情况账本都会是 SUCCESS，
     * 只有行数能看出异常。47 个分组、25 万行的扫描实测 < 100ms，成本可以忽略。
     *
     * @return 按报告期升序；表空时返回空列表
     */
    fun selectEndDateCounts(): List<IndicatorPeriodStat>
}
