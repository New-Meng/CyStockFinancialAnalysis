package com.example.StocktKtService.common.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import java.util.concurrent.ThreadPoolExecutor

/**
 * 后台长任务专用线程池（批量同步 / 关键指标 v2 全量）。
 *
 * 为什么必须独立，不能借用 Spring 默认的调度线程池：
 * 1. **@Scheduled 的池默认只有 1 个线程**。批次要跑 25 分钟，如果它直接在这个池里跑，
 *    期间任何其他定时任务都只能排队，表现为「别的定时任务莫名不执行」。
 * 2. **不能占用 Tomcat 线程**。启动接口如果把循环跑在请求线程里，
 *    这个 HTTP 请求会挂 25 分钟然后被网关掐断——正是单只同步接口当初要绕开的坑。
 *
 * 单线程（core=max=1）是有意的：上游是爬虫，并发只会更容易被封。
 * 队列留 1、拒绝策略 Abort，配合业务侧的 running 标志——
 * 正常情况下第二个任务根本提交不进来（被 409 挡住），
 * 万一漏过去也会在建队时抛异常，而不是静默排队等 25 分钟。
 *
 * 两个池**不共用**：批量同步一轮可能跑几小时，占着池子时关键指标全量要么被 Abort 拒绝、
 * 要么排在它后面等几个小时，两种表现都很糟。各占一个线程，互不阻塞。
 */
@Configuration
class BatchExecutorConfig {

    @Bean(name = [STOCK_BATCH_EXECUTOR])
    fun stockBatchExecutor(): ThreadPoolTaskExecutor = ThreadPoolTaskExecutor().apply {
        corePoolSize = 1
        maxPoolSize = 1
        queueCapacity = 1
        setThreadNamePrefix("stock-batch-")
        setRejectedExecutionHandler(ThreadPoolExecutor.AbortPolicy())

        // 停机时让正在跑的那一只收尾（它自带 20s 读超时兜底），而不是硬中断。
        // 即便真的被中断也无害：那只股票会停在 RUNNING + last_success_at 为空，
        // 下一次自动排到队首重跑。
        setWaitForTasksToCompleteOnShutdown(true)
        setAwaitTerminationSeconds(30)
        initialize()
    }

    /**
     * 关键指标 v2 全量逐期同步专用。
     *
     * 同样单线程：一次只跑一期，期与期之间本来就有间隔，加线程不会更快，
     * 只会让同一个上游接口被并发打。
     */
    @Bean(name = [STOCK_INDICATOR_EXECUTOR])
    fun stockIndicatorExecutor(): ThreadPoolTaskExecutor = ThreadPoolTaskExecutor().apply {
        corePoolSize = 1
        maxPoolSize = 1
        queueCapacity = 1
        setThreadNamePrefix("stock-indicator-")
        setRejectedExecutionHandler(ThreadPoolExecutor.AbortPolicy())

        // 停机时让当前这一期跑完（单期自带 20s 读超时兜底）。
        // 被硬中断也无害：那一期是幂等 upsert，重跑覆盖即可。
        setWaitForTasksToCompleteOnShutdown(true)
        setAwaitTerminationSeconds(30)
        initialize()
    }

    /**
     * v2 合计同步专用：循环 `stock_code_name_v2` 全表，逐股拉股东户数 / 分红送股。
     *
     * 又开一个池而不是复用的理由，和上面两个不共用是同一件事：
     * 这一轮实测要跑约 1.5 小时（5583 只 × 2 类 = 11166 个单元，0.46s/单元）。
     * 如果借指标那个池，指标全量在跑时这里会被 AbortPolicy 直接拒绝，
     * 或者排一个多小时才能开始 —— 两种都很难向调用方解释。
     *
     * 仍然是单线程 + 队列 1 + AbortPolicy：上游是爬虫，并发只会更容易被限流，
     * 而且这里本来就没什么可并行的（瓶颈在等上游返回）。
     */
    @Bean(name = [STOCK_ALL_EXECUTOR])
    fun stockAllExecutor(): ThreadPoolTaskExecutor = ThreadPoolTaskExecutor().apply {
        corePoolSize = 1
        maxPoolSize = 1
        queueCapacity = 1
        setThreadNamePrefix("stock-all-")
        setRejectedExecutionHandler(ThreadPoolExecutor.AbortPolicy())

        // 停机时让「当前这一只股票」跑完，最坏多等一次读超时（20s）。
        // 被硬中断也无害：断点续跑靠账本，下次传同一个 batchId 就从没成功的继续。
        setWaitForTasksToCompleteOnShutdown(true)
        setAwaitTerminationSeconds(30)
        initialize()
    }

    /**
     * v2 增量同步（按公告日）专用。
     *
     * 为什么不和合计同步共用：增量是「每天跑一次、10 秒级」的高频任务，
     * 合计同步一跑就是 1.5 小时。共用的话，增量提交进来会被 AbortPolicy 直接拒绝，
     * 或者排在合计同步后面等一个多小时 —— 而增量恰恰是「合计同步在跑」时最该能跑的那个
     * （补当天的公告不该被历史回填挡住）。
     *
     * 单线程 + 队列 1 + AbortPolicy 与其它池一致：上游是爬虫，并发只会更容易被限流。
     */
    @Bean(name = [STOCK_INCREMENTAL_EXECUTOR])
    fun stockIncrementalExecutor(): ThreadPoolTaskExecutor = ThreadPoolTaskExecutor().apply {
        corePoolSize = 1
        maxPoolSize = 1
        queueCapacity = 1
        setThreadNamePrefix("stock-incremental-")
        setRejectedExecutionHandler(ThreadPoolExecutor.AbortPolicy())

        // 停机时让当前「日期 × 维度」跑完，最坏多等一次读超时（20s）。
        // 被硬中断也无害：账本按天记账，下次调用会重跑没成功的天。
        setWaitForTasksToCompleteOnShutdown(true)
        setAwaitTerminationSeconds(30)
        initialize()
    }

    companion object {
        const val STOCK_BATCH_EXECUTOR = "stockBatchExecutor"
        const val STOCK_INDICATOR_EXECUTOR = "stockIndicatorExecutor"
        const val STOCK_ALL_EXECUTOR = "stockAllExecutor"
        const val STOCK_INCREMENTAL_EXECUTOR = "stockIncrementalExecutor"
    }
}
