import type { ReactNode } from 'react'
import { matchPath } from 'react-router-dom'
import {
  ApartmentOutlined,
  FundOutlined,
  ScheduleOutlined,
  StockOutlined,
  UnorderedListOutlined,
} from '@ant-design/icons'
import IndustryClassifyList from '../pages/industry/IndustryClassifyList'
import StockDetail from '../pages/stock/StockDetail'
import StockList from '../pages/stock/StockList'
import TaskList from '../pages/task/TaskList'
import type { AppRouteConfig } from './types'

/**
 * 布局内的业务路由配置（唯一数据源）
 * - 左侧菜单由带 meta.title 的路由自动生成
 * - 新增页面时只需在这里追加一项，菜单会自动出现
 */
export const appRoutes: AppRouteConfig[] = [
  // 默认首页：重定向到任务列表
  { index: true, redirect: '/task/list' },

  {
    path: '/task',
    meta: { title: '任务管理', icon: <ScheduleOutlined /> },
    children: [
      {
        path: '/task/list',
        element: <TaskList />,
        meta: { title: '任务列表', icon: <UnorderedListOutlined /> },
      },
    ],
  },

  {
    path: '/stock',
    meta: { title: '股票管理', icon: <StockOutlined /> },
    children: [
      {
        path: '/stock/list',
        element: <StockList />,
        meta: { title: '股票列表', icon: <UnorderedListOutlined /> },
      },
      {
        // 股票详情：不在左侧菜单展示，进入后高亮「股票列表」菜单
        path: '/stock/detail/:tsCode',
        element: <StockDetail />,
        meta: {
          title: '股票详情',
          icon: <FundOutlined />,
          hideInMenu: true,
          activeMenu: '/stock/list',
        },
      },
    ],
  },

  {
    path: '/industry',
    meta: { title: '行业分类', icon: <ApartmentOutlined /> },
    children: [
      {
        path: '/industry/classify',
        element: <IndustryClassifyList />,
        meta: { title: '申万行业分类', icon: <UnorderedListOutlined /> },
      },
    ],
  },

  // 未匹配到的地址统一回落到任务列表
  { path: '*', redirect: '/task/list' },
]

/** 页面级路由信息（带 element 的叶子路由，用于标签页记录与路由缓存） */
export interface PageRouteInfo {
  /** 路由路径模板，动态路由含 :param（如 /stock/detail/:tsCode） */
  path: string
  title: string
  icon?: ReactNode
  element: ReactNode
  /** 不在菜单中展示的页面高亮哪个菜单 */
  activeMenu?: string
}

function collectPageRoutes(configs: AppRouteConfig[], result: PageRouteInfo[]): PageRouteInfo[] {
  configs.forEach((route) => {
    if (route.children?.length) {
      collectPageRoutes(route.children, result)
      return
    }
    if (!route.path || route.element === undefined || route.redirect || route.index) return
    result.push({
      path: route.path,
      title: route.meta?.title ?? route.path,
      icon: route.meta?.icon,
      element: route.element,
      activeMenu: route.meta?.activeMenu,
    })
  })
  return result
}

/** 所有可缓存 / 可打标签的页面路由（叶子路由） */
export const pageRoutes: PageRouteInfo[] = collectPageRoutes(appRoutes, [])

/**
 * 按地址查找页面路由：优先精确匹配，其次匹配动态路由（:param）
 * 返回的是路由配置本身，动态参数通过 useParams 在页面内读取
 */
export function resolvePageRoute(pathname: string): PageRouteInfo | undefined {
  const exact = pageRoutes.find((route) => route.path === pathname)
  if (exact) return exact
  return pageRoutes.find((route) => route.path.includes(':') && matchPath(route.path, pathname))
}
