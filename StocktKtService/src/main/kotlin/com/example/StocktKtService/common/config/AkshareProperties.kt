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
}
