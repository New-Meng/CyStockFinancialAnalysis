package com.example.StocktKtService.common.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import java.util.concurrent.ThreadPoolExecutor

/**
 * 批量同步专用线程池。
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

    companion object {
        const val STOCK_BATCH_EXECUTOR = "stockBatchExecutor"
    }
}
