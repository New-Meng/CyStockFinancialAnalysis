package com.example.StocktKtService.mybatis.entity.reptilecall

import java.time.LocalDateTime

/**
 * 批量同步游标实体，对应表 stock_sync_batch_cursor（单行表，id 恒为 1）。
 *
 * **存在一行 = 有一个未完成的本轮。** 跑完即删除，所以「表里有行」本身就是
 * 「上一轮没跑完」的标志，不需要额外的状态列。
 *
 * 只有 roundStartedAt 是真正的游标：候选集按 last_success_at 升序取，
 * 本轮成功的股票 last_success_at 会 > roundStartedAt，下次拿它当 since 重新查，
 * 成功的自动消失、剩下的正好是「没跑完的 + 失败的」。
 * phase / lastCode / handledCount 只是给人看的断点位置，**不参与取数**——
 * 排序键在跑的过程中会漂移，用「上次跑到 code=X」按位置续会漏跑。
 */
data class StockBatchCursorEntity(
    /** 固定 1 */
    var id: Int = 1,

    /** 本轮起点，续跑时原样作为候选查询的 since */
    var roundStartedAt: LocalDateTime? = null,

    /** 当前阶段：1=全量，2=补失败 */
    var phase: Int = 1,

    /** 最近处理完的股票代码，仅用于展示断点位置 */
    var lastCode: String? = null,

    /** 本轮累计处理只数（跨阶段累加） */
    var handledCount: Int = 0,

    /** 本轮被续跑的次数 */
    var resumedCount: Int = 0
)
