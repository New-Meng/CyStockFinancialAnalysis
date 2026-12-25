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
     * 池大小 = 任务内并发数 + 1：
     *   · 1 个线程给 runTask 自己（它负责提交 worker、等全部结束后收尾）；
     *   · concurrency 个线程给 worker（每条 worker 一个，从共享队列抢单执行）。
     * 所以 concurrency 改大时池会自动跟着变大，不会出现 worker 排不上队、await 卡死。
     *
     * queueCapacity 不能只留 1：ThreadPoolExecutor 的线程数达到 core 后，新提交的任务会**先进队列**，
     * 队列满了才走拒绝策略。而 runTask 自己就占着 core 线程，连续提交 concurrency 个 worker 时
     * 队列会被瞬时打满（实测 queueCapacity=1 时第 2 个 worker 直接 RejectedExecutionException）。
     * 所以队列按 concurrency 放宽，保证并发提交一定放得下。
     */
    @Bean(name = [SYNC_TASK_EXECUTOR])
    fun syncTaskExecutor(properties: SyncTaskProperties): ThreadPoolTaskExecutor {
        // 与 SyncTaskProperties.concurrency 对齐；非法值兜底为 1（runTask 里另有严格校验会报错）
        val workers = properties.concurrency.coerceIn(1, SyncTaskProperties.MAX_CONCURRENCY) + 1
        return ThreadPoolTaskExecutor().apply {
            corePoolSize = workers
            maxPoolSize = workers
            queueCapacity = workers + 1
            setThreadNamePrefix("sync-task-")
            setRejectedExecutionHandler(ThreadPoolExecutor.AbortPolicy())
            // 停机时让正在跑的明细收尾（HTTP 自带 60s 读超时）；真被中断也无害：
            // 那条明细停在 RUNNING，下次 start 会重置为 PENDING 重新领取。
            setWaitForTasksToCompleteOnShutdown(true)
            setAwaitTerminationSeconds(30)
            initialize()
        }
    }

    companion object {
        const val STOCK_BATCH_EXECUTOR = "stockBatchExecutor"
        const val SYNC_TASK_EXECUTOR = "syncTaskExecutor"
    }
}
