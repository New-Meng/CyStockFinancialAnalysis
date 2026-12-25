package com.example.StocktKtService.mybatis.mapper.reptilecallv2

import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockShareOutBonusEntity
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param
import java.time.LocalDate

/**
 * stock_share_out_bonus_v2 表的数据访问接口。
 *
 * 与 v1 的 `reptilecall.StockShareOutBonusMapper` 类短名相同、包不同。
 * 键也不同：v1 是 (code, report_period 文本)，v2 是 (ts_code, end_date, div_proc) ——
 * 前者把「方案进度」压成了同一行的覆盖关系，后者按进度分行保留，见实体类注释。
 */
@Mapper
interface StockShareOutBonusMapper {

    /**
     * 批量插入或更新，依赖唯一索引 uk_ts_code_end_proc。
     *
     * @param list 单批数据，调用方负责分批（500 条一批）
     * @return 受影响行数（新增 1 / 更新 2 / 未变 0），不等于 list.size
     */
    fun upsertBatch(@Param("list") list: List<StockShareOutBonusEntity>): Int

    /** 表内总条数，仅用于同步日志核对（单只股票九十多条，全市场几十万条，COUNT 代价可接受） */
    fun countAll(): Long

    /**
     * 查询单只股票在区间内的**最终分红方案**（只取 div_proc='实施'），按事件日升序。
     *
     * 区间按 COALESCE(ex_date, record_date) 过滤：与 Service 选事件原始日期的口径一致；
     * ex_date / record_date 都为空的实施记录无法在时间轴上落位，不返回。
     */
    fun selectImplementedRange(
        @Param("tsCode") tsCode: String,
        @Param("startDate") startDate: LocalDate,
        @Param("endDate") endDate: LocalDate
    ): List<StockShareOutBonusEntity>
}
