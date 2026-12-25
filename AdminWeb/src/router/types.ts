import type { ReactNode } from 'react'

/** 路由元信息（同时用于生成左侧菜单） */
export interface RouteMeta {
  /** 菜单标题；不配置时不会出现在左侧菜单中 */
  title?: string
  /** 菜单图标 */
  icon?: ReactNode
  /** 是否在左侧菜单中隐藏（隐藏后仍可通过地址访问） */
  hideInMenu?: boolean
  /** 不在菜单中的子页面（如详情页）指定高亮的菜单路径 */
  activeMenu?: string
}

/**
 * 业务路由配置（路由唯一数据源）
 * - 带 meta.title 的路由会自动生成左侧菜单
 * - 配置 redirect 表示访问该地址时重定向到目标路径
 */
export interface AppRouteConfig {
  path?: string
  index?: boolean
  /** 重定向目标路径 */
  redirect?: string
  /** 页面组件 */
  element?: ReactNode
  /** 路由元信息 */
  meta?: RouteMeta
  children?: AppRouteConfig[]
}
