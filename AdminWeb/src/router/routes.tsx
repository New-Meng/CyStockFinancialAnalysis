import { ScheduleOutlined, UnorderedListOutlined } from '@ant-design/icons'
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

  // 未匹配到的地址统一回落到任务列表
  { path: '*', redirect: '/task/list' },
]
