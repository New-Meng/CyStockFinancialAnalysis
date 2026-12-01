package com.example.StocktKtService.common.config

import org.apache.http.impl.client.CloseableHttpClient
import org.apache.http.impl.client.HttpClients
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory
import org.springframework.web.client.RestTemplate
import java.util.concurrent.TimeUnit

@Configuration
class RestTemplateConfig(private val props: AkShareProperties) {

    /** 连接池本体：maxTotal 是池上限，defaultMaxPerRoute 才是对单个 host 的真并发 */
    @Bean(destroyMethod = "close")
    fun akshareHttpClient(): CloseableHttpClient {
        val cm = PoolingHttpClientConnectionManager().apply {
            maxTotal = props.maxTotal
            defaultMaxPerRoute = props.maxPerRoute
            validateAfterInactivity = 2000   // 借出前校验，防死连接
        }
        return HttpClients.custom()
            .setConnectionManager(cm)
            .evictIdleConnections(30, TimeUnit.SECONDS)
            .evictExpiredConnections()
            .build()
    }

    @Bean
    fun restTemplate(httpClient: CloseableHttpClient): RestTemplate {
        val factory = HttpComponentsClientHttpRequestFactory(httpClient).apply {
            setConnectTimeout(props.connectTimeout)
            setReadTimeout(props.readTimeout)
            setConnectionRequestTimeout(props.connectionRequestTimeout)
        }
        return RestTemplate(factory)
    }
}
