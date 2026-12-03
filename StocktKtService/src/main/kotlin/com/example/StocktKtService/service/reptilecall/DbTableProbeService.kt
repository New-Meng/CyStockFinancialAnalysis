package com.example.StocktKtService.service.reptilecall

import com.example.StocktKtService.mybatis.mapper.reptilecall.DbTableProbeMapper
import org.springframework.stereotype.Service

@Service
class DbTableProbeService(
    private val dbTableProbeMapper: DbTableProbeMapper
) {
    /**
     * 返回缺失的表名。
     *
     * @param required 需要的表名列表
     * @return 缺失的表名列表，空列表表示全部就绪
     */
    fun missingTables(required: List<String>): List<String> {
        //  没传，不做校验，返回空list
        if (required.isEmpty()) {
            return emptyList()
        }

        val existing = dbTableProbeMapper.selectExistingTableNames(required).toSet()
        return required.filterNot { it in existing }
    }
}
