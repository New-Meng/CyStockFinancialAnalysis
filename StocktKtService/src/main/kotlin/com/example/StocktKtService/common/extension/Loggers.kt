package com.example.StocktKtService.common.extension

import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * 类内一行拿到 logger：private val log = logger()
 *
 * reified 让 T 推断为当前类，等价于 LoggerFactory.getLogger(this::class.java)，
 * 这样全项目不用 @Slf4j，也不用到处手写 LoggerFactory。
 */
inline fun <reified T : Any> T.logger(): Logger = LoggerFactory.getLogger(T::class.java)
