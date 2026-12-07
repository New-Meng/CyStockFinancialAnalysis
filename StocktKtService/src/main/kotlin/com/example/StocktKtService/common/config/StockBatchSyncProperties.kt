package com.example.StocktKtService.common.config

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component

/**
 * 批量同步（全量 + 失败重试）的配置项。
 *
 * 只剩一个参数：节奏。工作量不再由条数/时间上限控制——
 * 一轮的定义是「把所有待更新的股票跑一遍」，候选集跑完即结束。
 *
 * 之所以用「间隔」而不是「并发」控速：上游是爬虫服务，并发只会更容易被风控，
 * 而间隔是线性可控的——想慢就把数字调大，不需要改代码逻辑。
 */
@Component
@ConfigurationProperties(prefix = "stock.sync.batch")
class StockBatchSyncProperties {

    /**
     * 每只股票之间的基础间隔（秒）。
     *
     * 实际等待 = 本值 + 随机 2~5 秒（只加不减）：固定节奏的请求本身就是特征，
     * 加抖动让它不像机器；只加不减是为了绝不可能算出负数（负数等于没停、变相提并发）。
     *
     * 第二阶段（重试）在这个基础上再加 10 秒，同样叠加这段抖动。
     */
    var intervalSeconds: Int = 3
}
