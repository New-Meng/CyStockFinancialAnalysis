package com.example.StocktKtService.common.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import java.util.concurrent.ThreadPoolExecutor

/**
 * 后台长任务专用线程池（v1 批量同步）。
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
     * 全量同步任务（v2）的后台执行线程池。
     *
     * 与 v1 批量同步池分开：两套任务体系互不阻塞（v1 跑 25 分钟时 v2 任务仍能提交）。
     * 同样 core=max=1、队列 1、AbortPolicy：全局同一时刻只允许一个任务在跑（由 SyncTaskService 的
     * 占位检查挡住第二个），上游是爬虫服务，并发没有收益。
     */
    @Bean(name = [SYNC_TASK_EXECUTOR])
    fun syncTaskExecutor(): ThreadPoolTaskExecutor = ThreadPoolTaskExecutor().apply {
        corePoolSize = 1
        maxPoolSize = 1
        queueCapacity = 1
        setThreadNamePrefix("sync-task-")
        setRejectedExecutionHandler(ThreadPoolExecutor.AbortPolicy())
        // 停机时让当前那条明细收尾（HTTP 自带 60s 读超时）；真被中断也无害：
        // 那条明细停在 RUNNING，下次 start 会重置为 PENDING 重新领取。
        setWaitForTasksToCompleteOnShutdown(true)
        setAwaitTerminationSeconds(30)
        initialize()
    }

    companion object {
        const val STOCK_BATCH_EXECUTOR = "stockBatchExecutor"
        const val SYNC_TASK_EXECUTOR = "syncTaskExecutor"
    }
}
