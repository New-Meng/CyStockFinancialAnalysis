package com.example.StocktKtService.common.config

import com.example.StocktKtService.common.annotation.ExcludeResultHandler
import com.example.StocktKtService.common.model.ApiResult
import org.springframework.core.MethodParameter
import org.springframework.core.io.Resource
import org.springframework.http.MediaType
import org.springframework.http.converter.HttpMessageConverter
import org.springframework.http.server.ServerHttpRequest
import org.springframework.http.server.ServerHttpResponse
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice

/**
 * 统一响应包装：Controller 里只返回业务对象，这里自动套上 ApiResult。
 *
 * 对位参考项目的 GlobalControllerResponseHandler。
 * 生效范围限定在本项目包下，避免污染 springdoc、actuator 等框架自带接口。
 *
 * 三类必须放行：
 * 1. ApiResult —— 已经包过了，重复包会变成 data 里再套一层；
 * 2. String —— 返回 String 时 MVC 用的是 StringHttpMessageConverter，塞 ApiResult 会类型转换失败；
 * 3. Resource / ByteArray —— 文件流、字节流不能被包。
 */
@RestControllerAdvice(basePackages = ["com.example.StocktKtService"])
class GlobalResponseAdvice : ResponseBodyAdvice<Any> {

    override fun supports(
        returnType: MethodParameter,
        converterType: Class<out HttpMessageConverter<*>>
    ): Boolean {
        val method = returnType.method ?: return true
        return !method.isAnnotationPresent(ExcludeResultHandler::class.java)
    }

    override fun beforeBodyWrite(
        body: Any?,
        returnType: MethodParameter,
        selectedContentType: MediaType,
        selectedConverterType: Class<out HttpMessageConverter<*>>,
        request: ServerHttpRequest,
        response: ServerHttpResponse
    ): Any? = when (body) {
        null -> ApiResult.ok<Any>(null)
        is ApiResult<*> -> body
        is String -> body
        is ByteArray -> body
        is Resource -> body
        else -> ApiResult.ok(body)
    }
}
