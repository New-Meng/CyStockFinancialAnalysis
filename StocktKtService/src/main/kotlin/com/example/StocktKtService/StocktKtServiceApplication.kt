package com.example.StocktKtService

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class StocktKtServiceApplication

fun main(args: Array<String>) {
    println("kt服务已启动")
    runApplication<StocktKtServiceApplication>(*args)
}
