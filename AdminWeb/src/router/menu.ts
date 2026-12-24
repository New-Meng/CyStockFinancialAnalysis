import type { ReactNode } from 'react'
import type { AppRouteConfig } from './types'

export interface MenuNode {
  key: string
  label: string
  icon?: ReactNode
  children?: MenuNode[]
}

export interface MenuState {
  /** 当前高亮的菜单 key */
  selectedKeys: string[]
  /** 当前需要展开的父级菜单 key */
  openKeys: string[]
}

/** 根据路由配置生成菜单树（只收集配置了 meta.title 且未隐藏的路由） */
export function buildMenuItems(routes: AppRouteConfig[]): MenuNode[] {
  const result: MenuNode[] = []
  routes.forEach((route) => {
    const title = route.meta?.title
    if (!title || route.meta?.hideInMenu || !route.path) return
    const children = route.children ? buildMenuItems(route.children) : []
    if (children.length > 0) {
      result.push({ key: route.path, label: title, icon: route.meta?.icon, children })
      return
    }
    result.push({ key: route.path, label: title, icon: route.meta?.icon })
  })
  return result
}

/** 根据当前地址计算菜单的选中项与需要展开的父级项 */
export function getMenuStateByPath(pathname: string, menuItems: MenuNode[]): MenuState {
  let selectedKeys: string[] = []
  let openKeys: string[] = []

  const walk = (items: MenuNode[], parentKeys: string[]) => {
    items.forEach((item) => {
      if (item.children?.length) {
        walk(item.children, [...parentKeys, item.key])
        return
      }
      const baseKey = item.key.replace(/\/$/, '')
      const matched = pathname === item.key || pathname.startsWith(`${baseKey}/`)
      if (matched) {
        selectedKeys = [item.key]
        openKeys = parentKeys
      }
    })
  }

  walk(menuItems, [])
  return { selectedKeys, openKeys }
}
