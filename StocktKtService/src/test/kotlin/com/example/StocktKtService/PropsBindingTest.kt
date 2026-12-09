package com.example.StocktKtService

import com.example.StocktKtService.common.config.AkShareProperties
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.mock.env.MockEnvironment

/**
 * 配置项绑定测试（不启动 Spring 上下文，用 Binder + MockEnvironment 直接绑定）。
 *
 * 钉住 `akshareservice.expose-upstream-detail-v2` 与 [AkShareProperties.exposeUpstreamDetailV2]
 * 的映射关系：属性名以 `v2` 结尾，Spring Boot 的宽松绑定存在把它误判成集合索引的风险，
 * 一旦绑不上，开关会永远停在默认值 false，而且**不会有任何报错**——这类静默失效只能靠测试发现。
 */
class PropsBindingTest {

    @Test
    fun `kebab-case 配置能绑定到 V2 开关`() {
        val env = MockEnvironment().apply {
            setProperty("akshareservice.expose-upstream-detail-v2", "true")
        }
        val props = Binder.get(env)
            .bind("akshareservice", Bindable.of(AkShareProperties::class.java))
            .get()
        assertTrue(props.exposeUpstreamDetailV2)
    }

    @Test
    fun `未配置时默认为 false`() {
        val props = Binder.get(MockEnvironment())
            .bind("akshareservice", Bindable.of(AkShareProperties::class.java))
            .orElseGet { AkShareProperties() }
        assertFalse(props.exposeUpstreamDetailV2)
    }
}
