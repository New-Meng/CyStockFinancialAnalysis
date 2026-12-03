package com.example.StocktKtService.mybatis.mapper.reptilecall

import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Options
import org.apache.ibatis.annotations.Param


@Mapper
interface DbTableProbeMapper {
    /**
     * 查这些表在当前库里是否存在（当前库 = JDBC 连接的 schema）。
     * @Options(timeout = 2)：SQL 执行最多 2 秒，防止库卡住时探活把自己也拖死
     */
    @Options(timeout = 2)
    fun selectExistingTableNames(@Param("names") names: List<String>): List<String>
}
