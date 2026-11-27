package com.example.StocktKtService

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * 统一响应 / 统一异常 / 健康检查的接口级验证。
 *
 * 注意：即使 body 里 code=500，HTTP 状态码也是 200（与参考项目约定一致）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class SysKtHealthApiTest @Autowired constructor(
    private val mockMvc: MockMvc
) {

    @Test
    fun `健康检查返回被包装的成功响应`() {
        mockMvc.perform(get("/api/v1/sys/kt/health"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("OK"))
            .andExpect(jsonPath("$.timestamp").isNumber)
            .andExpect(jsonPath("$.data.status").value("UP"))
            .andExpect(jsonPath("$.data.app").value("stock-kt-service"))
            .andExpect(jsonPath("$.data.version").value("0.0.1-SNAPSHOT"))
    }

    @Test
    fun `业务异常返回 code=500 且 data 为 null`() {
        mockMvc.perform(get("/api/v1/sys/kt/demo-error"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(500))
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.message").value("系统繁忙，请稍后重试"))
            .andExpect(jsonPath("$.data").isEmpty)
    }

    @Test
    fun `OpenAPI 文档可访问`() {
        mockMvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.info.title").value("StocktKtService 接口文档"))
    }
}
