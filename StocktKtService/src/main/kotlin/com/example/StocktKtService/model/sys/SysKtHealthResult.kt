package com.example.StocktKtService.model.sys

import io.swagger.v3.oas.annotations.media.Schema

/**
 * 健康检查出参（与 controller/sys 目录镜像）。
 *
 * 目前全部是固定值 + 本进程运行时长，不读写数据库/Redis，
 * 所以它能在任何环境下返回，适合做部署后的第一道验活。
 */
@Schema(description = "健康检查结果")
data class SysKtHealthResult(

    @Schema(description = "服务状态，固定 UP", example = "UP")
    val status: String,

    @Schema(description = "应用名", example = "stock-kt-service")
    val app: String,

    @Schema(description = "版本号", example = "0.0.1-SNAPSHOT")
    val version: String,

    @Schema(description = "运行环境", example = "dev")
    val env: String,

    @Schema(description = "服务器当前时间（ISO-8601，带时区）", example = "2026-11-27T11:32:16.123+08:00")
    val serverTime: String,

    @Schema(description = "本进程已运行毫秒数", example = "128034")
    val uptimeMs: Long
)
