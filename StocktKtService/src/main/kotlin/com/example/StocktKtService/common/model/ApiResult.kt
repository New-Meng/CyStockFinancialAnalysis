package com.example.StocktKtService.common.model

import com.example.StocktKtService.common.exception.ErrorCode
import io.swagger.v3.oas.annotations.media.Schema

/**
 * 统一响应体。
 *
 * 字段顺序与参考项目的 ApiResult 保持一致：code / success / message / timestamp / data。
 * 成功：ApiResult.ok(data)。失败：ApiResult.fail(code, message) 或 ApiResult.error()。
 *
 * 说明：data 用泛型而不是 Any，配合 Kotlin data class 出参时能保留类型信息，
 * Swagger 里也能推导出具体结构（虽然最终返回被包装，见 README 注释）。
 */
@Schema(description = "统一响应体")
data class ApiResult<T>(
    @Schema(description = "业务码：200 成功，其余失败", example = "200")
    val code: Int,

    @Schema(description = "是否成功", example = "true")
    val success: Boolean,

    @Schema(description = "提示信息，失败时为可展示给用户的文案", example = "OK")
    val message: String,

    @Schema(description = "服务器时间戳（毫秒）", example = "1764211336000")
    val timestamp: Long,

    @Schema(description = "业务数据，失败时为 null")
    val data: T? = null
) {

    companion object {

        const val SUCCESS_CODE: Int = 200
        const val ERROR_CODE: Int = 500

        /** 成功：HTTP 200 + code 200 */
        fun <T> ok(data: T? = null): ApiResult<T> =
            ApiResult(SUCCESS_CODE, true, "OK", System.currentTimeMillis(), data)

        /** 失败：指定业务码与文案 */
        fun <T> fail(code: Int, message: String): ApiResult<T> =
            ApiResult(code, false, message, System.currentTimeMillis(), null)

        /** 失败：兜底 500，对外不暴露异常细节 */
        fun <T> error(message: String = ErrorCode.SYSTEM_ERROR.message): ApiResult<T> =
            fail(ERROR_CODE, message)
    }
}
