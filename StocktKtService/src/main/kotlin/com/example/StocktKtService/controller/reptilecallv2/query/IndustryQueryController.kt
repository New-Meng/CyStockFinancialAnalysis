package com.example.StocktKtService.controller.reptilecallv2.query

import com.example.StocktKtService.common.model.PageResult
import com.example.StocktKtService.model.reptilecallv2.query.IndustryClassifyItem
import com.example.StocktKtService.model.reptilecallv2.query.IndustryMemberItem
import com.example.StocktKtService.service.reptilecallv2.query.IndustryQueryService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * v2 申万行业查询接口：只读查询 stock_industry_classify_v2 / stock_industry_member_v2。
 *
 * 与同步任务接口（/sync-task）、同步调用接口（/sync-xxx）在 Swagger 分组与包结构上都分开：
 *  - 行业分类分页：查行业树（一级 / 对应二级 / 对应三级）
 *  - 按行业查个股：按一/二/三级行业代码查当前成分股
 *
 * 参数用 query 参数（与项目其它接口一致，不是 JSON body）；分页入参/出参复用公共 PageQuery / PageResult。
 * 数据由 INDUSTRY 任务（一次同时同步分类与成分股）或 POST /api/v2/reptile/sync-industry-classify、
 * POST /api/v2/reptile/sync-industry-member 负责写入。
 */
@Tag(
    name = "申万行业查询-v2",
    description = "v2 申万行业只读查询：行业分类分页（stock_industry_classify_v2，支持一级/二级/三级层级过滤，默认一页 50 个）、" +
        "按一/二/三级行业查个股（stock_industry_member_v2，当前最新归属）"
)
@RestController("industryQueryControllerV2")
@RequestMapping("/api/v2/reptile/industry")
class IndustryQueryController(
    private val industryQueryService: IndustryQueryService
) {

    @Operation(
        summary = "分页查询申万行业分类（v2）",
        operationId = "listIndustryClassifyV2",
        description = "按条件分页查询 stock_industry_classify_v2（申万行业分类树），按 level、indexCode 升序返回。" +
            "层级过滤用法：查一级分类 level=L1；查某一级对应的二级分类 level=L2&parentCode=<一级 indexCode>；" +
            "查某二级对应的三级分类 level=L3&parentCode=<二级 indexCode>（只传 parentCode 也可，查全部下级）。" +
            "parentCode 支持传上级的 indexCode（如 801010.SI，推荐；服务端会解析成该节点的 industryCode 再匹配 parent_code），" +
            "也兼容直接传上级的 industryCode（如 110000）；注意返回项里的 parentCode 是表内原值（上级的 industryCode）。" +
            "level 传 L1/L2/L3 之外返回 400；name 为行业名称包含匹配；" +
            "indexCode 为指数代码精确匹配（如 801010.SI，可与 level 组合定位单个行业节点；股票列表点击申万行业跳转时使用）；" +
            "所有条件不传返回全部分类。" +
            "page 从 1 开始默认 1，size 默认 50、范围 1~100；响应为通用分页结构：total / page / size / pages / items"
    )
    @GetMapping("/classify")
    fun classify(
        @Parameter(description = "行业分级过滤：L1 一级 / L2 二级 / L3 三级；不传查全部分级", example = "L1")
        @RequestParam("level", required = false) level: String?,

        @Parameter(
            description = "父级行业过滤：可传上级的 indexCode（如 801010.SI，推荐）或上级的 industryCode（如 110000）；" +
                "用于查该行业对应的下级分类（如 level=L2&parentCode=801010.SI 查农林牧渔下的二级行业）；不传不过滤",
            example = "801010.SI"
        )
        @RequestParam("parentCode", required = false) parentCode: String?,

        @Parameter(description = "行业名称（包含匹配）", example = "白酒")
        @RequestParam("name", required = false) name: String?,

        @Parameter(
            description = "指数代码（精确匹配，如 801010.SI，大小写不敏感）；" +
                "可与 level 组合定位单个行业节点（股票列表点击申万行业跳转时带 level + indexCode）",
            example = "801010.SI"
        )
        @RequestParam("indexCode", required = false) indexCode: String?,

        @Parameter(description = "页码，从 1 开始，默认 1", example = "1")
        @RequestParam("page", required = false) page: Int?,

        @Parameter(description = "每页条数，默认 50，范围 1~100", example = "50")
        @RequestParam("size", required = false) size: Int?
    ): PageResult<IndustryClassifyItem> =
        industryQueryService.classify(level, parentCode, name, indexCode, page, size)

    @Operation(
        summary = "查询申万行业节点从根到自身的路径（v2）",
        operationId = "classifyPathIndustryV2",
        description = "按行业指数代码（indexCode，如 801013.SI）沿 parent_code 逐级向上回溯，返回「一级 → 二级 → 三级」" +
            "的完整路径（含目标节点自身），用于前端点击股票列表申万行业跳转后的面包屑与「返回上级」。\n" +
            "- 入参 indexCode 必填（大小写不敏感），为空返回 400；\n" +
            "- 节点不存在返回空数组（不是错误）；父级缺失/数据异常时能回溯到哪层就返回到哪层；\n" +
            "- 返回元素字段与 /classify 一致（indexCode / industryName / level / industryCode / parentCode / isPub），按根到自身排序"
    )
    @GetMapping("/classify/path")
    fun classifyPath(
        @Parameter(
            description = "行业指数代码（精确匹配，大小写不敏感），如 801013.SI；节点不存在返回空数组",
            example = "801013.SI"
        )
        @RequestParam("indexCode", required = false) indexCode: String?
    ): List<IndustryClassifyItem> =
        industryQueryService.classifyPath(indexCode)

    @Operation(
        summary = "按申万行业分类查询个股（v2）",
        operationId = "listIndustryStocksV2",
        description = "按申万一级/二级/三级行业代码分页查询 stock_industry_member_v2（当前最新成分股），按 tsCode 升序返回。" +
            "l1Code / l2Code / l3Code 均为申万行业的指数代码（indexCode，如 801010.SI），可单独使用，也可组合（取交集）；" +
            "至少传一个，全不传返回 400。查不到返回空分页（total=0）。" +
            "每行返回股票代码/名称与该股所属一/二/三级行业代码/名称、纳入日期 inDate、isNew；" +
            "page 从 1 开始默认 1，size 默认 50、范围 1~100；响应为通用分页结构：total / page / size / pages / items"
    )
    @GetMapping("/stocks")
    fun stocks(
        @Parameter(description = "申万一级行业代码（indexCode），如 801010.SI；查该一级行业下全部股票", example = "801120.SI")
        @RequestParam("l1Code", required = false) l1Code: String?,

        @Parameter(description = "申万二级行业代码（indexCode）；查该二级行业下全部股票", example = "801124.SI")
        @RequestParam("l2Code", required = false) l2Code: String?,

        @Parameter(description = "申万三级行业代码（indexCode）；查该三级行业下全部股票", example = "801125.SI")
        @RequestParam("l3Code", required = false) l3Code: String?,

        @Parameter(description = "页码，从 1 开始，默认 1", example = "1")
        @RequestParam("page", required = false) page: Int?,

        @Parameter(description = "每页条数，默认 50，范围 1~100", example = "50")
        @RequestParam("size", required = false) size: Int?
    ): PageResult<IndustryMemberItem> =
        industryQueryService.stocks(l1Code, l2Code, l3Code, page, size)
}
