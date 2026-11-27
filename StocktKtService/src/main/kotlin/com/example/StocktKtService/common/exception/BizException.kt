package com.example.StocktKtService.common.exception

/**
 * 业务异常：可预期的失败，由 GlobalExceptionHandler 翻译成 ApiResult。
 *
 * 用法：throw BizException(ErrorCode.FORBIDDEN) 或 throw BizException.badRequest("活动ID必须为正整数")
 *
 * 注意：message 是**给用户看**的文案，内部原因放 cause，不要拼进 message。
 */
class BizException(
    val code: Int,
    override val message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause) {

    constructor(errorCode: ErrorCode) : this(errorCode.code, errorCode.message)

    companion object {
        fun badRequest(message: String): BizException =
            BizException(ErrorCode.BAD_REQUEST.code, message)

        fun forbidden(message: String = ErrorCode.FORBIDDEN.message): BizException =
            BizException(ErrorCode.FORBIDDEN.code, message)

        fun systemError(
            message: String = ErrorCode.SYSTEM_ERROR.message,
            cause: Throwable? = null
        ): BizException = BizException(ErrorCode.SYSTEM_ERROR.code, message, cause)
    }
}
