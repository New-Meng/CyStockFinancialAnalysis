import type { CSSProperties, ReactNode } from 'react'
import { Tabs } from 'antd'
import './index.css'

/** 单个标签页配置 */
export interface TagTopItem {
  /** 唯一标识（与路由 pathname 一致） */
  key: string
  /** 标签文案（一般取路由 meta.title） */
  label: string
  /** 标签图标 */
  icon?: ReactNode
  /** 是否可关闭，默认 true */
  closable?: boolean
}

export interface TagTopProps {
  /** 已打开的标签页列表 */
  items: TagTopItem[]
  /** 当前激活标签 key */
  activeKey: string
  /** 切换标签回调 */
  onChange: (key: string) => void
  /** 关闭标签回调 */
  onClose: (key: string) => void
  className?: string
  style?: CSSProperties
}

/**
 * 标签页导航条（tag-top）
 *
 * 放在内容路由上方，记录打开过的页面：点击标签切换、点击 × 关闭。
 * 与路由缓存配合使用时，切换标签只隐藏/显示已挂载的页面，不会丢失页面状态。
 */
export default function TagTop({
  items,
  activeKey,
  onChange,
  onClose,
  className,
  style,
}: TagTopProps) {
  return (
    <div className={`tag-top${className ? ` ${className}` : ''}`} style={style}>
      <Tabs
        type="editable-card"
        hideAdd
        size="small"
        activeKey={activeKey}
        onChange={onChange}
        onEdit={(targetKey, action) => {
          if (action === 'remove' && typeof targetKey === 'string') {
            onClose(targetKey)
          }
        }}
        items={items.map((item) => ({
          key: item.key,
          closable: item.closable ?? true,
          label: (
            <span className="tag-top__label">
              {item.icon ? <span className="tag-top__icon">{item.icon}</span> : null}
              <span>{item.label}</span>
            </span>
          ),
        }))}
      />
    </div>
  )
}
