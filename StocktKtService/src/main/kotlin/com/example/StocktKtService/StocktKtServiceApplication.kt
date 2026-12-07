package com.example.StocktKtService

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

/**
 * 刻意没有 @EnableScheduling。
 *
 * 项目里唯一的定时任务 StockSyncJob 已删除：批量同步改成了「用户点一次、跑完两阶段就结束」
 * 的手动任务，再挂一个固定时刻的 cron 会和手动触发抢同一个 running 标志，
 * 而且「一轮要跑几小时」和「每天 01:30 触发」本身就是冲突的语义。
 *
 * 以后真要加无人值守任务，再加回 @EnableScheduling，并注意它的调度线程池默认只有 1 个线程
 * （spring.task.scheduling.pool.size）：耗时任务必须提交到独立线程池，否则别的定时任务会被排队卡住。
 */
@SpringBootApplication
class StocktKtServiceApplication

fun main(args: Array<String>) {
    println("kt服务已启动")
    runApplication<StocktKtServiceApplication>(*args)
}
