package com.example.StocktKtService.client.reptilecallv2

import com.example.StocktKtService.client.AkshareClient as V1AkshareClient
import com.example.StocktKtService.common.config.AkShareProperties
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.model.reptilecallv2.AkshareShareOutBonusData
import com.example.StocktKtService.model.reptilecallv2.AkshareShareOutBonusResponse
import com.example.StocktKtService.model.reptilecallv2.AkshareShareholderTotalData
import com.example.StocktKtService.model.reptilecallv2.AkshareShareholderTotalResponse
import com.example.StocktKtService.model.reptilecallv2.AkshareStockIndicatorData
import com.example.StocktKtService.model.reptilecallv2.AkshareStockIndicatorResponse
import com.example.StocktKtService.model.reptilecallv2.AkshareStockItem
import com.example.StocktKtService.model.reptilecallv2.AkshareStockListResponse
import com.example.StocktKtService.model.reptilecallv2.AkshareStockPriceData
import com.example.StocktKtService.model.reptilecallv2.AkshareStockPriceResponse
import org.springframework.core.ParameterizedTypeReference
import org.springframework.stereotype.Component
import org.springframework.web.client.RestTemplate

/**
 * Python 服务 **v2** 接口的 HTTP 客户端（股票列表 / 关键指标 / 每日指标 / 股东户数 / 分红送股）。
 *
 * 为什么继承 v1 的 [V1AkshareClient] 而不是另写一个：v2 与 v1 是同一台服务、同一个响应外壳
 * （`{code,msg,data}`，成功码 0）、同一套错误语义（上游 400 = 入参问题，其余 = 502）。
 * 这些「判码 + 异常翻译」的逻辑已经在父类里验证过，复制一份只会让两边口径慢慢分叉。
 * 子类只负责声明「哪个路径、用哪个响应模型」。
 *
 * 包名带 v2、类名不带后缀，是为了让「v2 是一套独立的目录」这件事在 import 上也看得出来：
 * 调用方写 `reptilecallv2.AkshareClient`，一眼能区分是哪一版。与 v1 同名不冲突，
 * 因为包不同——Kotlin/Kotlin 的 import 以包名为准。
 *
 * 与 v1 的差别仅两处：
 * 1. 路径前缀是 `/api/v2`；
 * 2. 字段集合完全不同（tushare 原生英文字段，共 17 个），所以响应模型是独立的
 *    [AkshareStockListResponse]，不复用 v1 的 AkshareStockItem。
 *
 * 注意：本类和 v1 的客户端都是 @Component，**类短名相同，Spring 默认会用同一个 bean 名**
 * 而冲突，所以这里显式命名 akshareClientV2。注入时按类型区分，不会有歧义；
 * 两个 bean 共用同一个 RestTemplate / AkShareProperties，连接池与超时配置天然一致。
 */
@Component("akshareClientV2")
class AkshareClient(
    restTemplate: RestTemplate,
    private val v2Props: AkShareProperties
) : V1AkshareClient(restTemplate, v2Props) {

    /**
     * v2 是否把三方报错的 detail 透传给调用方。
     *
     * 由 `akshareservice.expose-upstream-detail-v2` 控制（默认 false，当前配置为 true，
     * 便于排查 tushare 频率超限这类问题）。v1 沿用父类默认值 false，对外文案保持稳定。
     */
    override val exposeUpstreamDetail: Boolean
        get() = v2Props.exposeUpstreamDetailV2

    /**
     * v2 的 400 覆盖两类入参问题：关键指标的期限条件、以及另外三个接口的 ts_code / 日期条件。
     * 所以文案不再只说「期限条件」，而是把两类都点出来 —— 否则调用方看到 400 会以为只有日期传错了。
     */
    override val upstreamBadRequestMessage: String
        get() = "入参不符合上游要求，请检查 ts_code（如 600519.SH）、日期格式（YYYYMMDD）与必填条件"

    /**
     * v2 股票基础信息全量列表（tushare stock_basic，Python 侧默认只查 list_status='L'）。
     *
     * 方法名刻意不叫 getStockList：父类已有同名的 v1 版本，Kotlin 的方法隐藏判定
     * 只看名字和参数、不看返回类型，同名会直接编译失败。这里用上游的表名 stock_basic
     * 命名，同时避免「两个 getStockList 只差字段结构」这种容易看错的歧义。
     *
     * 与 v1 一样返回 List 而不是带 total 的对象：调用方（service）只关心逐条落库，
     * total 就是 items.size，多传一层没有意义。真正的条数以「上游原始条数」为准，
     * 由 service 落库前统计。
     */
    fun getStockBasicList(): List<AkshareStockItem> =
        fetch(
            path = STOCK_LIST_PATH,
            params = emptyMap(),
            type = object : ParameterizedTypeReference<AkshareStockListResponse>() {},
            label = "股票列表(v2)"
        ).data?.items ?: emptyList()

    /**
     * v2 财务关键指标（tushare fina_indicator_vip），一行 = 一只股票的一个报告期。
     *
     * 上游接口是「一个期限 × 全市场」：**没有股票代码入参**，一次返回该期限下所有股票
     * （实测 20250930 一期约 7175 行 / 5811 只股票，报文约 16MB）。
     *
     * 与 Python 侧 `GET /api/v2/stocks/stock-data-single` 对齐：
     * period / start_date / end_date / ann_date 至少传一个，可组合；日期是 tushare 的
     * "YYYYMMDD" 文本，原样透传，不在客户端做格式转换。
     *
     * 注意：tushare 单次最多返回 12000 行，跨多期查询会被截断，同步场景应一次一个 period。
     *
     * 刻意**不暴露 ts_code**：Python 侧该参数是可选的单只股票口径（传了只返回一只股票，
     * 且可以不带期限条件），但同步场景要的是「一期 × 全市场」，带上它只会把数据缩成一只。
     *
     * 刻意**不暴露 fields**：Python 侧支持只返回指定字段，但落库是整行 upsert，
     * 上游少给的列会被写成 null，把库里已有的值覆盖掉。要按需取字段应该另开查询接口，
     * 而不是让「同步」接口带一个会让数据缺列的参数。
     *
     * 父类的 fetchRequired 是 private，这里用 fetch + 判空：data 为 null 属于报文异常
     * （code=0 但没 data），翻成上游错误，避免 service 层每处都写一遍空判断。
     */
    fun getStockIndicator(
        period: String? = null,
        startDate: String? = null,
        endDate: String? = null,
        annDate: String? = null,
        tsCode: String? = null
    ): AkshareStockIndicatorData {
        val params = LinkedHashMap<String, Any?>()
        period?.let { params["period"] = it }
        startDate?.let { params["start_date"] = it }
        endDate?.let { params["end_date"] = it }
        annDate?.let { params["ann_date"] = it }
        // 单股口径：传了它就可以不带期限条件（单只股票全历史也就一两百行，
        // 实测 600519.SH 全历史 197 行 / 104 期，远低于 12000 行上限，不存在截断风险）
        tsCode?.let { params["ts_code"] = it }

        val body = fetch(
            path = STOCK_INDICATOR_PATH,
            params = params,
            type = object : ParameterizedTypeReference<AkshareStockIndicatorResponse>() {},
            label = "关键指标(v2)"
        )
        return body.data ?: throw BizException.upstreamError("关键指标(v2)获取失败，请稍后重试")
    }

    /**
     * v2 每日指标（tushare daily_basic），一行 = 一只股票的一个交易日。
     *
     * 对应 Python 侧 `GET /api/v2/stocks/get-stock-price`，参数原样透传（都是 YYYYMMDD 文本）：
     * - 全不传：最近一个交易日的全市场（实测 5580 行）
     * - tradeDate：指定交易日的全市场
     * - tsCode：**只返回该股最近 1 个交易日**（daily_basic 不返回全历史），
     *   叠 startDate/endDate 才是一段指标序列
     *
     * 拿到的是收盘价 + 换手/量比 + PE/PB/PS/股息率 + 股本/市值，
     * **不是** 日线的开高低收与成交量额（那是 tushare daily 的事）。
     *
     * **方法名为什么不叫 getStockPrice**：父类已有
     * `getStockPrice(symbol: String, startDate, endDate, adjust)`，
     * Kotlin 的 nullability 不参与 JVM 签名，两个都是 (String,String,String,String)，
     * 同名会直接「platform declaration clash」。这里按上游表名 `daily_basic` 命名，
     * 与 getStockBasicList 的处理一致（那里是为了避开父类同名方法）。
     */
    fun getStockPriceDailyBasic(
        tsCode: String?,
        tradeDate: String?,
        startDate: String?,
        endDate: String?
    ): AkshareStockPriceData {
        val params = LinkedHashMap<String, Any?>()
        tsCode?.let { params["ts_code"] = it }
        tradeDate?.let { params["trade_date"] = it }
        startDate?.let { params["start_date"] = it }
        endDate?.let { params["end_date"] = it }

        val body = fetch(
            path = STOCK_PRICE_PATH,
            params = params,
            type = object : ParameterizedTypeReference<AkshareStockPriceResponse>() {},
            label = "每日指标(v2)"
        )
        return body.data ?: throw BizException.upstreamError("每日指标(v2)获取失败，请稍后重试")
    }

    /**
     * v2 历史股东户数（tushare stk_holdernumber），一行 = 一只股票一个报告期末。
     *
     * 对应 Python 侧 `GET /api/v2/stocks/get-shareholder-total`。
     * **注意两个名字相近的参数**（上游原样定义，客户端不合并、不改名）：
     * - [enddate]：截止日期（报告期末，20260930），精确到某一期时用；
     * - [endDate]：公告结束日期，与 [startDate] 组成**公告日**区间。
     *
     * 父类有 getShareholderTotal(symbol)：本方法 5 个参数，JVM 签名不同，属正常重载。
     */
    fun getShareholderTotal(
        tsCode: String?,
        annDate: String?,
        enddate: String?,
        startDate: String?,
        endDate: String?
    ): AkshareShareholderTotalData {
        val params = LinkedHashMap<String, Any?>()
        tsCode?.let { params["ts_code"] = it }
        annDate?.let { params["ann_date"] = it }
        enddate?.let { params["enddate"] = it }
        startDate?.let { params["start_date"] = it }
        endDate?.let { params["end_date"] = it }

        val body = fetch(
            path = SHAREHOLDER_TOTAL_PATH,
            params = params,
            type = object : ParameterizedTypeReference<AkshareShareholderTotalResponse>() {},
            label = "股东户数(v2)"
        )
        return body.data ?: throw BizException.upstreamError("股东户数(v2)获取失败，请稍后重试")
    }

    /**
     * v2 分红送股（tushare dividend），一行 = 一只股票某分红年度的某条进度记录。
     *
     * 对应 Python 侧 `GET /api/v2/stocks/get-share-out-bonus`。
     * 上游要求「定位条件至少给一个」：tsCode / annDate / recordDate / exDate / impAnnDate，
     * 全空时 tushare 会直接 400，由 service 在调这里之前挡住（省一次必然失败的爬虫请求）。
     *
     * [divProc] 是 Python 侧在返回结果上做的本地筛选（上游不接受这个入参），
     * 所以它只能作为附加条件，不能单独使用。
     *
     * 父类有 getShareOutBonus(symbol)：本方法 6 个参数，JVM 签名不同，属正常重载。
     */
    fun getShareOutBonus(
        tsCode: String?,
        annDate: String?,
        recordDate: String?,
        exDate: String?,
        impAnnDate: String?,
        divProc: String?
    ): AkshareShareOutBonusData {
        val params = LinkedHashMap<String, Any?>()
        tsCode?.let { params["ts_code"] = it }
        annDate?.let { params["ann_date"] = it }
        recordDate?.let { params["record_date"] = it }
        exDate?.let { params["ex_date"] = it }
        impAnnDate?.let { params["imp_ann_date"] = it }
        divProc?.let { params["div_proc"] = it }

        val body = fetch(
            path = SHARE_OUT_BONUS_PATH,
            params = params,
            type = object : ParameterizedTypeReference<AkshareShareOutBonusResponse>() {},
            label = "分红送股(v2)"
        )
        return body.data ?: throw BizException.upstreamError("分红送股(v2)获取失败，请稍后重试")
    }

    private companion object {
        /** v2 股票列表路径，与 base-url 拼成完整地址 */
        const val STOCK_LIST_PATH = "/api/v2/stocks/get-stock-list"

        /** v2 财务关键指标路径（tushare fina_indicator） */
        const val STOCK_INDICATOR_PATH = "/api/v2/stocks/stock-data-single"

        /** v2 每日指标路径（tushare daily_basic：收盘价 + 估值/换手/股本市值） */
        const val STOCK_PRICE_PATH = "/api/v2/stocks/get-stock-price"

        /** v2 历史股东户数路径（tushare stk_holdernumber） */
        const val SHAREHOLDER_TOTAL_PATH = "/api/v2/stocks/get-shareholder-total"

        /** v2 分红送股路径（tushare dividend） */
        const val SHARE_OUT_BONUS_PATH = "/api/v2/stocks/get-share-out-bonus"
    }
}
