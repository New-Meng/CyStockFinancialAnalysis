package com.example.StocktKtService.common.config

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component

@Component
@ConfigurationProperties(prefix = "akshareservice")
class AkShareProperties {
    /** 三方服务根地址，不要以 / 结尾也无所谓，Client 会 trim */
    var baseUrl: String = ""
    /** 建连超时（毫秒） */
    var connectTimeout: Int = 2000
    /** 读超时（毫秒） */
    var readTimeout: Int = 10000
    /** 从连接池借连接的超时（毫秒），池满时快速失败 */
    var connectionRequestTimeout: Int = 1000
    /** 池内最大连接数 */
    var maxTotal: Int = 50
    /** 单目标 host 最大连接数 */
    var maxPerRoute: Int = 20

    /**
     * v2 接口是否把三方错误报文里的 detail 透传到对外 message。
     *
     * 默认关闭：三方报错文案不受我们控制，可能带内部地址、库名等细节，
     * 直接返回给调用方不合适。排查「tushare 频率超限」这类问题时临时打开即可。
     * 只作用于 v2，v1 的对外文案保持固定，避免影响已对接的下游。
     */
    var exposeUpstreamDetailV2: Boolean = false
}
