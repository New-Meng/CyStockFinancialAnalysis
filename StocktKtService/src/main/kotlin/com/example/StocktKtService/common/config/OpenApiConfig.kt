package com.example.StocktKtService.common.config

import io.swagger.v3.oas.annotations.OpenAPIDefinition
import io.swagger.v3.oas.annotations.info.Contact
import io.swagger.v3.oas.annotations.info.Info
import org.springdoc.core.GroupedOpenApi
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Swagger / OpenAPI 3 文档配置（springdoc-openapi）。
 *
 * 对位参考项目的 SwaggerConfig：那边是 springfox 的 5 个 Docket 按路径分组，
 * 这里用 GroupedOpenApi 表达同一件事，UI 右上角同样会出现分组下拉框。
 *
 * 新增分组只需再写一个 Bean，按 B 端路径分组的写法参见 commonApi() 的 pathsToMatch。
 */
@Configuration
@OpenAPIDefinition(
    info = Info(
        title = "StocktKtService 接口文档",
        version = "v1.0.0",
        description = "最小架构示例：统一响应 / 统一异常 / 接口分组",
        contact = Contact(name = "stock-kt")
    )
)
class OpenApiConfig {

    /*
     * 注意：每个 GroupedOpenApi 都必须显式 addOpenApiCustomiser。
     * 分组文档走的是"分组自己的 customiser 列表"，容器里 @Component 的全局
     * OpenApiCustomiser 只作用于默认的 /v3/api-docs，不会自动带进分组文档。
     * 新增分组时别忘了这一行，否则该组文档的响应结构又会变回裸对象。
     */

    /** 兜底分组，方便一眼看全量接口；接口多了可以删掉 */
    @Bean
    fun allApi(customizer: ApiResultOpenApiCustomizer): GroupedOpenApi = GroupedOpenApi.builder()
        .group("99-全部")
        .displayName("全部")
        .pathsToMatch("/**")
        .addOpenApiCustomiser(customizer)
        .build()

    /** 通用端：探活、字典等不需要业务身份的能力 */
    @Bean
    fun commonApi(customizer: ApiResultOpenApiCustomizer): GroupedOpenApi = GroupedOpenApi.builder()
        .group("01-通用")
        .displayName("通用")
        .pathsToMatch("/api/v1/sys/**")
        .addOpenApiCustomiser(customizer)
        .build()

    @Bean
    fun reptileApi(customizer: ApiResultOpenApiCustomizer): GroupedOpenApi = GroupedOpenApi.builder()
        .group("1-爬虫服务调用api")
        .displayName("爬虫服务调用")
        .pathsToMatch("/api/v1/reptile/**")
        .addOpenApiCustomiser(customizer)
        .build()

    @Bean
    fun reptileApiV2(customizer: ApiResultOpenApiCustomizer): GroupedOpenApi = GroupedOpenApi.builder()
        .group("2-爬虫服务调用api")
        .displayName("爬虫服务调用V2")
        .pathsToMatch("/api/v2/reptile/**")
        .addOpenApiCustomiser(customizer)
        .build()
}
