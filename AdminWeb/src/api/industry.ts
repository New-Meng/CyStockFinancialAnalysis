import { httpGet } from './http'

/** 申万行业分类条目（对应 stock_industry_classify_v2，与后端 IndustryClassifyItem 一致） */
export interface IndustryClassifyItem {
  /** 指数代码，行业唯一标识，如 801010.SI */
  indexCode: string
  /** 行业名称 */
  industryName: string
  /** 行业分级：L1 一级 / L2 二级 / L3 三级 */
  level: string
  /** 行业代码，如 110000 */
  industryCode?: string | null
  /** 父级行业代码：上游原值，是上级行业的 industryCode（如 110000），一级行业为 0 */
  parentCode?: string | null
  /** 是否发布：Y 是 / N 否 */
  isPub?: string | null
}

/** 申万行业分类分页查询参数 */
export interface IndustryClassifyListParams {
  /** 行业分级过滤：L1 / L2 / L3；不传查全部分级 */
  level?: string
  /** 父级行业过滤：传上级的 indexCode（如 801010.SI，推荐）或上级的 industryCode（如 110000）均可 */
  parentCode?: string
  /** 行业名称（包含匹配） */
  name?: string
  /** 指数代码（精确匹配，如 801010.SI；与 level 组合可定位单个行业节点） */
  indexCode?: string
  /** 页码，从 1 开始，默认 1 */
  page?: number
  /** 每页条数，默认 50，范围 1~100 */
  size?: number
}

/** 申万行业分类分页结果（复用后端公共 PageResult） */
export interface IndustryClassifyPage {
  total: number
  page: number
  size: number
  pages: number
  items: IndustryClassifyItem[]
}

/**
 * 分页查询申万行业分类（按 level、indexCode 升序）
 * GET /api/v2/reptile/industry/classify
 */
export function fetchIndustryClassify(
  params: IndustryClassifyListParams = {},
): Promise<IndustryClassifyPage> {
  return httpGet<IndustryClassifyPage>('/v2/reptile/industry/classify', params)
}

/**
 * 查询某个申万行业节点从根到自身的完整路径（一级 → 二级 → 三级，含目标节点自身）
 * 后端沿 parent_code 逐级回溯；节点不存在返回空数组，indexCode 为空返回 400
 * GET /api/v2/reptile/industry/classify/path
 */
export function fetchIndustryClassifyPath(indexCode: string): Promise<IndustryClassifyItem[]> {
  return httpGet<IndustryClassifyItem[]>('/v2/reptile/industry/classify/path', { indexCode })
}
