package com.example.StocktKtService.controller.sys

import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.exception.ErrorCode
import com.example.StocktKtService.model.sys.SysKtHealthResult
import com.example.StocktKtService.service.sys.SysKtHealthService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 系统健康检查（对位参考项目的 controller/task、controller/common 这类无业务身份的入口）。
 *
 * 方法直接返回业务对象，最终 HTTP 响应由 GlobalResponseAdvice 包成 ApiResult。
 */
@Tag(name = "系统-健康检查", description = "固定值探活，不依赖数据库与 Redis")
@RestController
@RequestMapping("/api/v1/sys/kt")
class SysKtHealthController(
    private val sysKtHealthService: SysKtHealthService
) {

    @Operation(
        summary = "服务健康检查",
        description = "返回固定的服务状态信息；响应体由统一响应包装器补充 code/message/timestamp"
    )
    @GetMapping("/health")
    fun health(): SysKtHealthResult = sysKtHealthService.health()

    /**
     * 500 响应体演示：抛业务异常，由 GlobalExceptionHandler 翻译成 code=500。
     * 联调看完后可以直接删掉这个方法。
     */
    @Operation(summary = "异常演示（联调后删除）", description = "抛出 BizException，验证统一异常处理返回 code=500")
    @GetMapping("/demo-error")
    fun demoError(): Nothing = throw BizException(ErrorCode.SYSTEM_ERROR)
}
