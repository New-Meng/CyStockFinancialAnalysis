package com.example.StocktKtService.mybatis.mapper.reptilecallv2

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
     * 图表用：查询单只股票在 [startDate, endDate] 内的关键指标，**只取调用方指定的指标列**。
     *
     * 接口按报告期筛选、按 end_date 升序；不返回全部 163 列，避免无意义的大结果集。
     * columns 必须是 [com.example.StocktKtService.model.reptilecallv2.query.StockIndicatorFields.ALL]
     * 白名单中的列名（Service 已校验），SQL 里用反引号包列名；调用方不要绕过 Service 直接传用户输入。
     *
     * @return 每行一个 Map：key 为 "ann_date"（yyyy-MM-dd 字符串，可为 null）、"end_date"（yyyy-MM-dd 字符串）
     *         以及 columns 里的每个指标列名（BigDecimal，可为 null）
     */
    fun selectIndicatorRows(
        @Param("tsCode") tsCode: String,
        @Param("startDate") startDate: LocalDate,
        @Param("endDate") endDate: LocalDate,
        @Param("columns") columns: List<String>
    ): List<Map<String, Any?>>

    /** 某一报告期的关键指标行数（衍生指标任务的 total 口径；无行则该期记 EMPTY） */
    fun countByEndDate(@Param("endDate") endDate: LocalDate): Long

    /**
     * 重算某一报告期的分红衍生指标（纯本地 SQL，不调上游）：
     *  - fenhongtotal（元）= 税前每股派现 cash_div_tax × 股权登记日前最近交易日总股本 total_share(万股) × 10000；
     *  - fenhonglv（%）= fenhongtotal / 同期利润表（report_type=1）归母净利润 n_income_attr_p × 100。
     * 只取 stock_share_out_bonus_v2 中 div_proc='实施' 的最终方案；无实施分红、纯送转、缺股本，
     * 或归母净利润 ≤ 0 时对应列置 NULL。整期所有行都会被重写（含置回 NULL），可反复重跑幂等。
     */
    fun recalculateDividendByEndDate(@Param("endDate") endDate: LocalDate): Int

    /** 某一报告期中分红总额非空的行数（= 衍生指标任务实际写入行数） */
    fun countDividendByEndDate(@Param("endDate") endDate: LocalDate): Long
}
