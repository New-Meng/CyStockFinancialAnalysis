package com.example.StocktKtService.service.reptilecall

import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * 「某只股票正在跑全量同步」的登记簿。
 *
 * 为什么单独抽一个 bean 而不是留在 StockFullSyncService 里：
 * 单任务同步（股东户数 / 分红 / 关键指标 / 日线）需要**在开跑前**查这个状态，
 * 而 StockFullSyncService 又依赖 StockDataSyncService。把它放进任意一侧都会形成循环依赖，
 * 抽成不依赖任何业务服务的组件，两边都只依赖它。
 *
 * 两件事：
 * 1. **准入**：同一只股票的全量同步不并发（tryAcquire 失败即 409）。
 * 2. **区分内层调用**：全量同步内部会调 StockDataSyncService / StockPriceHistoryService
 *    的单任务方法，那些方法看到「本 code 正在全量同步」会拒绝执行——必须让编排层
 *    自己发起的调用放行，否则全量同步每次都各块全 FAILED。用 ThreadLocal 记住「本线程正代谁跑」，
 *    只有同一个线程、同一个 code 才放行，多个 HTTP 线程依然会被挡住。
 *
 * 单实例有效。多实例部署要换成 Redis 分布式锁（与下游那几个 AtomicBoolean 是同一个遗留问题）。
 */
@Component
class StockFullSyncGuard {

    /** 正在跑全量同步的 code 集合；add/remove 本身就是原子的 */
    private val fullSyncingCodes: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * 当前线程正在代哪只股票跑全量同步。
     *
     * 只用于放行编排层自己发起的单任务调用，必须在 finally 里 remove：
     * 线程池线程是复用的，残留值会让下一个批次里同 code 的单任务调用被静默放行。
     */
    private val ownerCode: ThreadLocal<String?> = ThreadLocal()

    /** 占位。返回 false 表示该 code 已有全量同步在跑 */
    fun tryAcquire(code: String): Boolean = fullSyncingCodes.add(code)

    /** 释放占位，同时清掉本线程的 owner 标记 */
    fun release(code: String) {
        fullSyncingCodes.remove(code)
        ownerCode.remove()
    }

    /** 该 code 是否有全量同步在跑（给单任务同步做准入判断） */
    fun isFullSyncing(code: String): Boolean = code in fullSyncingCodes

    /** 当前线程是否正在代该 code 跑全量同步（编排层自己发起的调用） */
    fun isCurrentThreadOwner(code: String): Boolean = ownerCode.get() == code

    /**
     * 在「本线程代 code 跑全量同步」的上下文里执行 block。
     *
     * 包住整个任务清单而不是逐个包：一次全量同步只写一次 ThreadLocal，退出时必然清理。
     */
    fun <T> runAsOwner(code: String, block: () -> T): T {
        ownerCode.set(code)
        try {
            return block()
        } finally {
            ownerCode.remove()
        }
    }
}
