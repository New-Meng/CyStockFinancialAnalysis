import type { CSSProperties, ReactNode } from 'react'
import type { FormInstance, FormRule } from 'antd'
import type { Dayjs } from 'dayjs'

/** 内置控件类型：输入框 / 下拉框 / 时间 / 日期 / 日期范围（天） */
export type SearchFieldType = 'input' | 'select' | 'time' | 'date' | 'dateRange'

/** 搜索表单值集合 */
export type SearchValues = Record<string, any>

/** 字段值类型 */
export type SearchFieldValue =
  | string
  | number
  | boolean
  | Dayjs
  | [Dayjs | null, Dayjs | null]
  | null
  | undefined

export interface SearchOption {
  label: ReactNode
  value: string | number | boolean
  disabled?: boolean
}

/** 声明式联动条件的运算符 */
export type SearchConditionOperator = 'eq' | 'ne' | 'in' | 'notIn' | 'empty' | 'notEmpty'

/** 声明式联动条件：判断 values[field] 是否满足条件 */
export interface SearchCondition {
  /** 依赖的字段 name */
  field: string
  /** 运算符，默认 eq */
  operator?: SearchConditionOperator
  /** 比较值；in / notIn 时传数组 */
  value?: unknown
}

/** 可见性规则：布尔值或函数（函数可读取所有字段的当前值） */
export type SearchVisibleRule = boolean | ((values: SearchValues) => boolean)

export interface SearchFieldRenderContext {
  form: FormInstance
  /** 当前所有字段的值 */
  values: SearchValues
  field: SearchFieldConfig
}

export interface SearchFieldConfig {
  /** 字段名，同时作为查询结果对象的 key */
  name: string
  /** 展示标签 */
  label?: string
  /** 控件类型，默认 input；传入 render 时以 render 为准 */
  type?: SearchFieldType
  /** 占位提示；日期范围可传 [开始, 结束] */
  placeholder?: string | [string, string]
  /** select 选项；传函数可根据当前表单值动态计算（级联联动） */
  options?: SearchOption[] | ((values: SearchValues) => SearchOption[])
  /** 是否展示：布尔值或函数；与 visibleWhen 同时存在时需同时满足 */
  visible?: SearchVisibleRule
  /** 声明式联动条件，数组表示「且」；与 visible 同时存在时需同时满足 */
  visibleWhen?: SearchCondition | SearchCondition[]
  /** 是否禁用：布尔值或函数 */
  disabled?: boolean | ((values: SearchValues) => boolean)
  /** 是否允许清空，默认 true */
  allowClear?: boolean
  /** 栅格宽度（24 栅格）；不传使用默认响应式布局 */
  span?: number
  /** 字段初始值（组件初始化及重置时生效） */
  initialValue?: SearchFieldValue
  /** 校验规则 */
  rules?: FormRule[]
  /** 值转换：收集查询值时调用；返回 undefined 则从结果中剔除 */
  transform?: (value: SearchFieldValue, values: SearchValues) => unknown
  /** 透传给底层 AntD 控件的 props（优先级最高） */
  componentProps?: Record<string, any>
  /** 自定义渲染控件（需返回单个受控组件）；配置后忽略 type 内置控件 */
  render?: (context: SearchFieldRenderContext) => ReactNode
}

/** 通过 ref 或自定义按钮渲染函数拿到的操作集合 */
export interface SearchWidgetActions {
  form: FormInstance
  /** 触发查询（会先校验再回调 onSearch） */
  search: () => void
  /** 重置表单并回调 onReset / onSearch */
  reset: () => void
  /** 获取当前可见字段的查询值（已做 trim / transform / 剔除空值） */
  getValues: () => SearchValues
}

export interface SearchWidgetProps {
  /** 搜索项配置 */
  searchConfig: SearchFieldConfig[]
  /** 整组初始值（优先级高于单个字段的 initialValue） */
  initialValues?: SearchValues
  /** 查询按钮 loading */
  loading?: boolean
  /** 重置后是否自动触发 onSearch，默认 true */
  searchOnReset?: boolean
  /** 点击查询（或回车）时回调，参数为清理后的查询值 */
  onSearch?: (values: SearchValues) => void
  /** 点击重置时回调 */
  onReset?: (values: SearchValues) => void
  /** 表单任意值变化时回调 */
  onValuesChange?: (values: SearchValues, changedValues: SearchValues) => void
  /** 自定义按钮区域，渲染在查询/重置按钮右侧；可传节点或渲染函数 */
  extraButtons?: ReactNode | ((actions: SearchWidgetActions) => ReactNode)
  className?: string
  style?: CSSProperties
}
