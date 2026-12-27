/** 申万行业分类等级元信息（与后端 level 口径一致：L1 / L2 / L3） */
export const INDUSTRY_LEVEL_META: Record<string, { label: string; color: string }> = {
  L1: { label: '一级行业', color: 'geekblue' },
  L2: { label: '二级行业', color: 'purple' },
  L3: { label: '三级行业', color: 'cyan' },
}

/** 编制行业类型：SW 申万 / CSI 中证（股票列表按行业分类筛选时的「编制行业类型」口径） */
export const INDUSTRY_TYPE_META: Record<string, { label: string; color: string }> = {
  SW: { label: '申万', color: 'geekblue' },
  CSI: { label: '中证', color: 'orange' },
}

/** 编制行业类型下拉选项（顺序：申万 → 中证） */
export const INDUSTRY_TYPE_OPTIONS = (Object.keys(INDUSTRY_TYPE_META) as string[]).map(
  (value) => ({ value, label: INDUSTRY_TYPE_META[value].label }),
)

/** 分类等级下拉选项（顺序：一级 → 二级 → 三级） */
export const INDUSTRY_LEVEL_OPTIONS = (Object.keys(INDUSTRY_LEVEL_META) as string[]).map(
  (value) => ({ value, label: INDUSTRY_LEVEL_META[value].label }),
)

/** 是否发布口径（is_pub：Y 是 / N 否） */
export const INDUSTRY_IS_PUB_META: Record<string, { label: string; color: string }> = {
  Y: { label: '是', color: 'success' },
  N: { label: '否', color: 'default' },
}
