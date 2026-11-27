package com.example.StocktKtService.common.annotation

/**
 * 加在 Controller 方法上，表示该方法的返回值**不要**被 GlobalResponseAdvice 包装。
 *
 * 典型场景：文件下载、第三方回调需要返回裸文本/裸 JSON 的接口。
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class ExcludeResultHandler
