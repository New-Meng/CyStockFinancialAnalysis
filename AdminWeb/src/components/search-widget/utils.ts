import type {
  SearchCondition,
  SearchFieldConfig,
  SearchFieldValue,
  SearchOption,
  SearchValues,
} from './types'

/** 判断值是否为空（undefined / null / 空串 / 空数组 / 元素全空的数组） */
export function isEmptyValue(value: unknown): boolean {
  if (value === undefined || value === null || value === '') return true
  if (Array.isArray(value)) return value.every((item) => isEmptyValue(item))
  return false
}

/** 判断单个声明式联动条件是否成立 */
export function matchCondition(condition: SearchCondition, values: SearchValues): boolean {
  const actual = values[condition.field]
  const expected = condition.value
  switch (condition.operator ?? 'eq') {
    case 'eq':
      return actual === expected
    case 'ne':
      return actual !== expected
    case 'in':
      return Array.isArray(expected) && expected.includes(actual)
    case 'notIn':
      return Array.isArray(expected) && !expected.includes(actual)
    case 'empty':
      return isEmptyValue(actual)
    case 'notEmpty':
      return !isEmptyValue(actual)
    default:
      return false
  }
}

/** 判断字段当前是否可见（visible 与 visibleWhen 同时存在时需同时满足） */
export function isFieldVisible(field: SearchFieldConfig, values: SearchValues): boolean {
  const { visible, visibleWhen } = field
  if (visible !== undefined) {
    const passed = typeof visible === 'function' ? visible(values) : visible
    if (!passed) return false
  }
  if (visibleWhen) {
    const conditions = Array.isArray(visibleWhen) ? visibleWhen : [visibleWhen]
    if (!conditions.every((condition) => matchCondition(condition, values))) return false
  }
  return true
}

/** 判断字段当前是否禁用 */
export function isFieldDisabled(field: SearchFieldConfig, values: SearchValues): boolean {
  const { disabled } = field
  return typeof disabled === 'function' ? disabled(values) : Boolean(disabled)
}

/** 解析 select 选项（支持函数根据当前表单值动态计算） */
export function resolveOptions(field: SearchFieldConfig, values: SearchValues): SearchOption[] {
  if (typeof field.options === 'function') return field.options(values)
  return field.options ?? []
}

/**
 * 收集当前可见字段的查询值：
 * - 仅保留可见字段（隐藏字段不参与查询）
 * - 字符串自动 trim
 * - 执行字段的 transform
 * - 剔除空值（undefined / null / '' / 空数组）
 */
export function collectSearchValues(
  searchConfig: SearchFieldConfig[],
  values: SearchValues,
): SearchValues {
  const result: SearchValues = {}
  searchConfig.forEach((field) => {
    if (!isFieldVisible(field, values)) return
    let value: unknown = values[field.name]
    if (typeof value === 'string') value = value.trim()
    if (field.transform) value = field.transform(value as SearchFieldValue, values)
    if (isEmptyValue(value)) return
    result[field.name] = value
  })
  return result
}

/** 合并配置内的 initialValue 与外部传入的 initialValues（外部优先） */
export function mergeInitialValues(
  searchConfig: SearchFieldConfig[],
  initialValues?: SearchValues,
): SearchValues {
  const merged: SearchValues = {}
  searchConfig.forEach((field) => {
    if (field.initialValue !== undefined) merged[field.name] = field.initialValue
  })
  return { ...merged, ...(initialValues ?? {}) }
}
