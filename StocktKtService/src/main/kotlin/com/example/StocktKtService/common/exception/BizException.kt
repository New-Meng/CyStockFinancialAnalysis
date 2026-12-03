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

        /**
         * 外部依赖失败的统一出口。
         * message 是给调用方看的文案，三方返回的原始错误码/报文放 cause，不要拼进 message。
         */
        fun upstreamError(
            message: String = ErrorCode.UPSTREAM_ERROR.message,
            cause: Throwable? = null
        ): BizException = BizException(ErrorCode.UPSTREAM_ERROR.code, message, cause)

        /** 并发冲突：同一操作正在执行中 */
        fun conflict(message: String = ErrorCode.CONFLICT.message): BizException =
            BizException(ErrorCode.CONFLICT.code, message)

        /**
         * 本地数据库不可用的统一出口。
         * 与 upstreamError() 并列：本地库没准备好时不该报「外部数据服务不可用」。
         */
        fun localDbError(
            message: String = ErrorCode.LOCAL_DB_ERROR.message,
            cause: Throwable? = null
        ): BizException = BizException(ErrorCode.LOCAL_DB_ERROR.code, message, cause)
    }
}
