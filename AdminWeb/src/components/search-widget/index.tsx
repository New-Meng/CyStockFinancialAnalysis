import { forwardRef, useEffect, useImperativeHandle, useMemo } from 'react'
import { Button, Col, DatePicker, Form, Input, Row, Select, TimePicker, type ColProps } from 'antd'
import { ReloadOutlined, SearchOutlined } from '@ant-design/icons'
import type {
  SearchFieldConfig,
  SearchOption,
  SearchValues,
  SearchWidgetActions,
  SearchWidgetProps,
} from './types'
import {
  collectSearchValues,
  isEmptyValue,
  isFieldDisabled,
  isFieldVisible,
  mergeInitialValues,
  resolveOptions,
} from './utils'
import './index.css'

const { RangePicker } = DatePicker

/** 默认响应式栅格：手机 1 列 / 平板 2 列 / 中屏 3 列 / 大屏 4 列 */
const defaultColProps: ColProps = { xs: 24, sm: 12, md: 8, xl: 6 }

/** 根据配置渲染内置控件 */
function renderBuiltinControl(field: SearchFieldConfig, values: SearchValues) {
  const disabled = isFieldDisabled(field, values)
  const allowClear = field.allowClear ?? true
  const extraProps = field.componentProps ?? {}
  const isSelectLike = field.type === 'select' || field.type === 'time' || field.type === 'date'
  const placeholderText =
    typeof field.placeholder === 'string'
      ? field.placeholder
      : `${isSelectLike ? '请选择' : '请输入'}${field.label ?? ''}`

  switch (field.type ?? 'input') {
    case 'select': {
      const options: SearchOption[] = resolveOptions(field, values)
      return (
        <Select
          placeholder={placeholderText}
          allowClear={allowClear}
          disabled={disabled}
          options={options}
          {...extraProps}
        />
      )
    }
    case 'time':
      return (
        <TimePicker
          style={{ width: '100%' }}
          placeholder={placeholderText}
          allowClear={allowClear}
          disabled={disabled}
          {...extraProps}
        />
      )
    case 'date':
      return (
        <DatePicker
          style={{ width: '100%' }}
          placeholder={placeholderText}
          allowClear={allowClear}
          disabled={disabled}
          {...extraProps}
        />
      )
    case 'dateRange': {
      const rangePlaceholder: [string, string] = Array.isArray(field.placeholder)
        ? field.placeholder
        : typeof field.placeholder === 'string'
          ? [field.placeholder, field.placeholder]
          : ['开始日期', '结束日期']
      return (
        <RangePicker
          style={{ width: '100%' }}
          placeholder={rangePlaceholder}
          allowClear={allowClear}
          disabled={disabled}
          {...extraProps}
        />
      )
    }
    case 'input':
    default:
      return (
        <Input
          placeholder={placeholderText}
          allowClear={allowClear}
          disabled={disabled}
          {...extraProps}
        />
      )
  }
}

/**
 * 通用搜索组件
 *
 * 根据 searchConfig 渲染输入框 / 下拉框 / 时间 / 日期 / 日期范围，
 * 支持字段间的动态联动（可见性、禁用、动态选项），自动清空被隐藏字段的值，
 * 自带查询、重置按钮，并通过 extraButtons 预留自定义按钮位置。
 */
const SearchWidget = forwardRef<SearchWidgetActions, SearchWidgetProps>(function SearchWidget(
  {
    searchConfig,
    initialValues,
    loading = false,
    searchOnReset = true,
    onSearch,
    onReset,
    onValuesChange,
    extraButtons,
    className,
    style,
  },
  ref,
) {
  const [form] = Form.useForm<SearchValues>()

  const mergedInitialValues = useMemo(
    () => mergeInitialValues(searchConfig, initialValues),
    [searchConfig, initialValues],
  )

  // 监听全部字段值，驱动联动（可见性 / 禁用 / 动态选项）实时更新
  const watchedValues = Form.useWatch([], form)
  const values = useMemo<SearchValues>(
    () => ({ ...mergedInitialValues, ...(watchedValues ?? {}) }),
    [mergedInitialValues, watchedValues],
  )

  // 字段被联动隐藏后，自动清空其值，避免隐藏条件继续影响查询
  useEffect(() => {
    searchConfig.forEach((field) => {
      if (isFieldVisible(field, values)) return
      if (!isEmptyValue(form.getFieldValue(field.name))) {
        form.setFieldValue(field.name, undefined)
      }
    })
  }, [searchConfig, values, form])

  /** 收集当前可见字段的查询值 */
  const getQueryValues = () => {
    const raw = { ...mergedInitialValues, ...form.getFieldsValue(true) }
    return collectSearchValues(searchConfig, raw)
  }

  const handleFinish = () => {
    onSearch?.(getQueryValues())
  }

  const handleReset = () => {
    form.resetFields()
    const nextValues = getQueryValues()
    onReset?.(nextValues)
    if (searchOnReset) {
      onSearch?.(nextValues)
    }
  }

  const handleValuesChange = (changedValues: SearchValues, allValues: SearchValues) => {
    const nextValues = collectSearchValues(searchConfig, { ...mergedInitialValues, ...allValues })
    onValuesChange?.(nextValues, changedValues)
  }

  const actions: SearchWidgetActions = {
    form,
    search: () => form.submit(),
    reset: handleReset,
    getValues: getQueryValues,
  }

  useImperativeHandle(ref, () => actions)

  const extraNode = typeof extraButtons === 'function' ? extraButtons(actions) : extraButtons

  return (
    <div className={`search-widget${className ? ` ${className}` : ''}`} style={style}>
      <Form
        form={form}
        layout="vertical"
        initialValues={mergedInitialValues}
        preserve={false}
        onFinish={handleFinish}
        onValuesChange={handleValuesChange}
      >
        <Row gutter={[16, 12]}>
          {searchConfig.map((field) => {
            if (!isFieldVisible(field, values)) return null
            const colProps: ColProps = field.span ? { span: field.span } : defaultColProps
            return (
              <Col key={field.name} {...colProps}>
                <Form.Item name={field.name} label={field.label} rules={field.rules}>
                  {field.render
                    ? field.render({ form, values, field })
                    : renderBuiltinControl(field, values)}
                </Form.Item>
              </Col>
            )
          })}
        </Row>

        {/* 操作区独立成行，靠右排列，按钮多时可自动换行 */}
        <div className="search-widget__actions">
          <Button type="primary" htmlType="submit" icon={<SearchOutlined />} loading={loading}>
            查询
          </Button>
          <Button htmlType="button" icon={<ReloadOutlined />} onClick={handleReset}>
            重置
          </Button>
          {extraNode ? <div className="search-widget__extra">{extraNode}</div> : null}
        </div>
      </Form>
    </div>
  )
})

export { SearchWidget }
export default SearchWidget
export type {
  SearchCondition,
  SearchConditionOperator,
  SearchFieldConfig,
  SearchFieldRenderContext,
  SearchFieldType,
  SearchFieldValue,
  SearchOption,
  SearchValues,
  SearchVisibleRule,
  SearchWidgetActions,
  SearchWidgetProps,
} from './types'
export {
  collectSearchValues,
  isEmptyValue,
  isFieldDisabled,
  isFieldVisible,
  matchCondition,
  mergeInitialValues,
} from './utils'
