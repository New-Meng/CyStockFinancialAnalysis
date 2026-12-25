/** 把 YYYYMMDD 格式的日期转成 YYYY-MM-DD，格式不符时原样返回；空值返回 '-' */
export function formatYmd(value?: string | null): string {
  if (!value) return '-'
  const text = value.trim()
  if (/^\d{8}$/.test(text)) {
    return `${text.slice(0, 4)}-${text.slice(4, 6)}-${text.slice(6, 8)}`
  }
  return text
}
