package com.example.StocktKtService.common.config

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.exception.ErrorCode
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.common.model.ApiResult
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.validation.BindException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import javax.validation.ConstraintViolationException

/**
 * 全局异常处理：把各类异常翻译成统一的 ApiResult。
 *
 * 对位参考项目的 GlobalControllerExceptionHandler。
 * 关键约定：HTTP 状态码恒为 200，错误通过 body 的 code 表达（对接方若要求真实 HTTP 语义，
 * 可把返回值改成 ResponseEntity 并带上对应 status）。
 *
 * 有三条分支刻意区分：
 * - BizException：可预期，WARN 级别，只记 code + message；
 * - 参数类异常：WARN 级别，记异常类型与字段提示，**不回显原始入参**（可能含敏感信息）；
 * - 其他 Exception：ERROR + 堆栈，对外只返回「系统繁忙」。
 *
 * basePackages 限定本项目：springdoc / actuator 等框架自带接口抛的异常仍走它们自己的处理，
 * 否则 "/v3/api-docs/不存在的分组" 这类请求会被这里误翻译成 500。
 */
@RestControllerAdvice(basePackages = ["com.example.StocktKtService"])
class GlobalExceptionHandler {

    private val log = logger()

    @ExceptionHandler(BizException::class)
    fun handleBizException(e: BizException): ApiResult<Unit> {
        log.warn("业务异常 code={} message={}", e.code, e.message)
        return ApiResult.fail(e.code, e.message)
    }

    /**
     * 参数类异常统一归到 400：
     * - MethodArgumentNotValidException：@RequestBody + @Valid 校验失败
     * - BindException：表单 / Query 对象绑定校验失败
     * - ConstraintViolationException：方法参数上的 @NotNull 等约束失败
     * - MissingServletRequestParameterException：缺少必填 Query 参数
     * - MethodArgumentTypeMismatchException：参数类型不匹配
     * - HttpMessageNotReadableException：请求体不是合法 JSON
     */
    @ExceptionHandler(
        MethodArgumentNotValidException::class,
        BindException::class,
        ConstraintViolationException::class,
        MissingServletRequestParameterException::class,
        MethodArgumentTypeMismatchException::class,
        HttpMessageNotReadableException::class
    )
    fun handleBadRequest(e: Exception): ApiResult<Unit> {
        val detail = when (e) {
            is MethodArgumentNotValidException -> e.bindingResult.fieldErrors.firstOrNull()?.defaultMessage
            is BindException -> e.bindingResult.fieldErrors.firstOrNull()?.defaultMessage
            is ConstraintViolationException -> e.constraintViolations.firstOrNull()?.message
            else -> null
        }
        log.warn("参数异常 type={} detail={}", e.javaClass.simpleName, detail)
        return ApiResult.fail(ErrorCode.BAD_REQUEST.code, detail ?: ErrorCode.BAD_REQUEST.message)
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException::class)
    fun handleMethodNotAllowed(e: HttpRequestMethodNotSupportedException): ApiResult<Unit> {
        log.warn("请求方法不支持 method={}", e.method)
        return ApiResult.fail(ErrorCode.METHOD_NOT_ALLOWED.code, ErrorCode.METHOD_NOT_ALLOWED.message)
    }

    /** 兜底：任何未预期的异常都不把堆栈和内部信息返回给调用方 */
    @ExceptionHandler(Exception::class)
    fun handleException(e: Exception): ApiResult<Unit> {
        log.error("未捕获异常 type={}", e.javaClass.name, e)
        return ApiResult.error()
    }
}
