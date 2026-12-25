/** 上市状态元信息（与后端 list_status 口径一致：L / D / G / P / UN） */
export const STOCK_LIST_STATUS_META: Record<string, { label: string; color: string }> = {
  L: { label: '上市', color: 'success' },
  D: { label: '退市', color: 'default' },
  G: { label: '过会未交易', color: 'processing' },
  P: { label: '暂停上市', color: 'warning' },
  UN: { label: '未上市', color: 'default' },
}

/** 沪深港通标的口径（is_hs：N 否 / H 沪股通 / S 深股通） */
export const STOCK_IS_HS_META: Record<string, { label: string; color: string }> = {
  N: { label: '否', color: 'default' },
  H: { label: '沪股通', color: 'purple' },
  S: { label: '深股通', color: 'magenta' },
}
