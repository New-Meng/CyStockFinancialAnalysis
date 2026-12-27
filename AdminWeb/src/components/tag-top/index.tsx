import type { CSSProperties, ReactNode } from 'react'
import { Button, Tabs, Tooltip } from 'antd'
import { ReloadOutlined } from '@ant-design/icons'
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
  /** 刷新标签回调（刷新当前激活的子路由页面） */
  onRefresh?: (key: string) => void
  /** 是否正在刷新（按钮转圈 + 禁用） */
  refreshing?: boolean
  className?: string
  style?: CSSProperties
}

/**
 * 标签页导航条（tag-top）
 *
 * 固定在页面顶部，记录打开过的页面：点击标签切换、点击 × 关闭。
 * 右侧提供刷新按钮，点击后刷新当前激活标签对应的子路由（重新挂载页面）。
 * 与路由缓存配合使用时，切换标签只隐藏/显示已挂载的页面，不会丢失页面状态。
 */
export default function TagTop({
  items,
  activeKey,
  onChange,
  onClose,
  onRefresh,
  refreshing = false,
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
        tabBarExtraContent={
          onRefresh ? (
            <Tooltip title="刷新当前页面">
              <Button
                className="tag-top__refresh"
                type="text"
                size="small"
                icon={<ReloadOutlined spin={refreshing} />}
                disabled={!activeKey || refreshing}
                aria-label="刷新当前页面"
                onClick={() => onRefresh(activeKey)}
              />
            </Tooltip>
          ) : undefined
        }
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
