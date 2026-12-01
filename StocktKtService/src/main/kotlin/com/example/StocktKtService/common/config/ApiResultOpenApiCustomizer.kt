package com.example.StocktKtService.common.config

import com.example.StocktKtService.common.model.ApiResult
import io.swagger.v3.core.converter.AnnotatedType
import io.swagger.v3.core.converter.ModelConverters
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.media.ObjectSchema
import io.swagger.v3.oas.models.media.Schema
import org.springdoc.core.customizers.OpenApiCustomiser
import org.springframework.stereotype.Component

/**
 * 文档层统一响应包装：把每个接口 200 响应的 schema 套成 ApiResult。
 *
 * 包装结构不手写，而是从 ApiResult 类反射生成，
 * 以后 ApiResult 增删字段、改 @Schema 描述，文档自动同步，不需要改这里。
 */
@Component
class ApiResultOpenApiCustomizer : OpenApiCustomiser {

    /**
     * 从 ApiResult 类解析出的 schema，进程内只算一次。
     * 包含字段名、类型、@Schema 上的 description 和 example。
     * 下面只复制不改它，所以多个接口共用是安全的。
     */
    private val apiResultBase: Schema<*> by lazy {
        ModelConverters.getInstance()
            .resolveAsResolvedSchema(AnnotatedType(ApiResult::class.java))
            .schema
    }

    override fun customise(openApi: OpenAPI) {
        val paths = openApi.paths ?: return
        for ((path, pathItem) in paths) {
            if (!path.startsWith("/api/")) continue
            for (operation in pathItem.readOperations()) {
                val mediaMap = operation.responses?.get("200")?.content ?: continue
                for (media in mediaMap.values) {
                    val original = media.schema ?: continue
                    if (isWrapped(original)) continue
                    media.schema = wrapperOf(original)
                }
            }
        }
    }

    private fun isWrapped(schema: Schema<*>): Boolean =
        schema.`$ref`?.endsWith("ApiResult") == true ||
            schema.properties?.containsKey("code") == true

    /**
     * 用反射拿到的 ApiResult 字段拼出包装壳，只把 data 换成当前接口的真实结构。
     */
    private fun wrapperOf(original: Schema<*>): Schema<*> {
        val wrapper = ObjectSchema()
        wrapper.description = apiResultBase.description
        apiResultBase.properties
            ?.filterKeys { it != "data" }        // data 要单独处理，先排除
            ?.forEach { (name, schema) ->
                wrapper.addProperty(name, schema) // code / success / message / timestamp 原样搬过来
            }
        wrapper.addProperty("data", original)
        return wrapper
    }
}
