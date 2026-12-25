import { createBrowserRouter, Navigate, type RouteObject } from 'react-router-dom'
import BasicLayout from '../layouts/BasicLayout'
import { buildMenuItems, getMenuStateByPath } from './menu'
import { appRoutes, resolvePageRoute } from './routes'
import type { AppRouteConfig } from './types'

/** 将自定义路由配置转换为 React Router 的 RouteObject */
function toRouteObjects(configs: AppRouteConfig[]): RouteObject[] {
  return configs.map((config): RouteObject => {
    let element: RouteObject['element']
    if (config.redirect) {
      element = <Navigate to={config.redirect} replace />
    } else if (config.element !== undefined) {
      element = config.element
    }

    if (config.index) {
      return element !== undefined ? { index: true, element } : { index: true }
    }

    return {
      ...(config.path !== undefined ? { path: config.path } : {}),
      ...(element !== undefined ? { element } : {}),
      ...(config.children ? { children: toRouteObjects(config.children) } : {}),
    }
  })
}

/** 左侧菜单数据（由路由配置自动生成） */
export const menuItems = buildMenuItems(appRoutes)

/** 根据当前地址获取菜单选中/展开状态（隐藏页面按其 activeMenu 高亮） */
export function getMenuState(pathname: string) {
  const page = resolvePageRoute(pathname)
  return getMenuStateByPath(page?.activeMenu ?? pathname, menuItems)
}

export const router = createBrowserRouter([
  {
    path: '/',
    element: <BasicLayout />,
    children: toRouteObjects(appRoutes),
  },
])

export type { AppRouteConfig, RouteMeta } from './types'
export type { MenuNode, MenuState } from './menu'
