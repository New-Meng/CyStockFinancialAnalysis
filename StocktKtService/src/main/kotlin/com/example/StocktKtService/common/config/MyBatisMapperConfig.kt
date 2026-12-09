package com.example.StocktKtService.common.config

import org.apache.ibatis.annotations.Mapper
import org.mybatis.spring.annotation.MapperScan
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator

/**
 * MyBatis Mapper 扫描配置。
 *
 * **为什么要显式配置一个 @MapperScan**（原来靠 mybatis-spring-boot-starter 自动扫 @Mapper）：
 * 自动扫描注册 bean 时用的是「类短名首字母小写」做 bean 名。v2 引入后
 * `mybatis.mapper.reptilecall.StockCodeNameMapper` 与
 * `mybatis.mapper.reptilecallv2.StockCodeNameMapper` 短名相同，
 * 会撞成同一个 bean 名，启动时直接抛 BeanDefinitionOverrideException。
 *
 * 这里做两件事：
 * 1. **一次扫完整个 mapper 包**（含 reptilecall 与 reptilecallv2）—— 只要存在
 *    MapperScannerConfigurer bean，starter 的自动扫描就会让位（@ConditionalOnMissingBean），
 *    所以必须由这一处把 v1 的 mapper 也一起扫上，否则 v1 全部注入失败；
 * 2. **bean 名换成接口全限定名**（FullyQualifiedAnnotationBeanNameGenerator），
 *    同短名不同包的接口从此不会互相覆盖，将来再加 v3 也不用改这里。
 *
 * 只扫带 @Mapper 注解的接口（annotationClass = Mapper::class），与原来自动扫描的口径一致，
 * 包下若有非 Mapper 的接口不会被误注册。
 *
 * 副作用：v1 mapper 的 bean 名从 `stockCodeNameMapper` 变成全限定名。项目里所有 mapper
 * 都是构造器按类型注入，没有按名字取 bean 的地方，因此不受影响。
 */
@Configuration
@MapperScan(
    basePackages = ["com.example.StocktKtService.mybatis.mapper"],
    annotationClass = Mapper::class,
    nameGenerator = FullyQualifiedAnnotationBeanNameGenerator::class
)
class MyBatisMapperConfig
