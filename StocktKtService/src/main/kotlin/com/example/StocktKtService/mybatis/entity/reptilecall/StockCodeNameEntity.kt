package com.example.StocktKtService.mybatis.entity.reptilecall

/**
 * 股票代码名称映射实体，对应表 stock_code_name。
 *
 * 与 mapper/reptilecall/StockCodeNameMapper 同属「爬虫调用」域，
 * 包路径与 controller/reptilecall、service/reptilecall 保持对称，方便按域找代码。
 *
 * 字段用 var + 全默认值而不是 val，有两个原因：
 * 1. Kotlin 全默认值的 data class 会生成无参构造，MyBatis 才能反射创建实例；
 * 2. 纯 val 没有 setter，insert 不受影响，但以后 select 回实体会直接失败。
 *
 * 刻意不映射 created_at / updated_at：两列由数据库默认值和 ON UPDATE 维护，
 * 应用侧不参与写入。等确实需要在接口里展示时间时再加字段。
 */
data class StockCodeNameEntity(
    /** 自增主键，insert 时不写，查询/更新时用 */
    var id: Long? = null,

    /** 股票代码，唯一，如 600519 */
    var code: String = "",

    /** 股票名称，如 贵州茅台 */
    var name: String = "",

    /** 证券类型：A（A 股）/ B（B 股） */
    var type: String = "A",

    /** 交易所英文代码：sh / sz / bj */
    var bourse: String = "",

    /** 交易所中文名称，如 上海证券交易所 */
    var bourseName: String = ""
)
