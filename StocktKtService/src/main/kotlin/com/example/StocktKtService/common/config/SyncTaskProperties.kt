package com.example.StocktKtService.common.config

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component

/**
 * 全量同步任务（v2）的执行节奏配置。
 *
 * 为什么需要间隔：一个 FULL 任务可能连续调几千次上游（股东户数/分红逐只约 5500 次，
 * 每日指标逐交易日约 3000 次）。上游是爬虫服务，连发只会更容易触发限流/风控。
 * 间隔只加不减、线性可控：嫌慢调小，别用并发。
 *
 * 0 允许（测试/桩场景关掉等待），上限 600 秒防止误配。
 */
@Component
@ConfigurationProperties(prefix = "stock.sync.task")
class SyncTaskProperties {

    /** 两条明细之间的等待秒数；0 表示不等 */
    var intervalSeconds: Int = 3
}
