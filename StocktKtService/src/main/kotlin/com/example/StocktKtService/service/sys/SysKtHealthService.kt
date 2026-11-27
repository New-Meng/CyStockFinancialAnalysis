package com.example.StocktKtService.service.sys

import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.sys.SysKtHealthResult
import org.springframework.stereotype.Service
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/**
 * 健康检查服务。
 *
 * 逻辑很薄也单独成类，是为了保持「Controller 只做路由、Service 只做组装」的分层约定：
 * 以后要加 DB / Redis / 三方接口探活，只改这里，Controller 一行不动。
 */
@Service
class SysKtHealthService {

    private val log = logger()

    /** 进程启动时间：类初始化时取一次，用来算 uptime */
    private val startedAt: Long = System.currentTimeMillis()

    fun health(): SysKtHealthResult {
        val result = SysKtHealthResult(
            status = STATUS_UP,
            app = APP_NAME,
            version = APP_VERSION,
            env = ENV,
            serverTime = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
            uptimeMs = System.currentTimeMillis() - startedAt
        )
        log.info("健康检查 status={} uptimeMs={}", result.status, result.uptimeMs)
        return result
    }

    companion object {
        private const val STATUS_UP = "UP"
        private const val APP_NAME = "stock-kt-service"
        private const val APP_VERSION = "0.0.1-SNAPSHOT"
        private const val ENV = "dev"
    }
}
