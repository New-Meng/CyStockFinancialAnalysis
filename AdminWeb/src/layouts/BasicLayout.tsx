import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { Avatar, Layout, Menu, type MenuProps } from 'antd'
import { LineChartOutlined, UserOutlined } from '@ant-design/icons'
import {
  NavigationType,
  Outlet,
  UNSAFE_LocationContext,
  useLocation,
  useNavigate,
  useOutlet,
  type Location,
} from 'react-router-dom'
import TagTop, { type TagTopItem } from '../components/tag-top'
import { buildMenuItems, getMenuStateByPath, type MenuNode } from '../router/menu'
import { appRoutes, resolvePageRoute, type PageRouteInfo } from '../router/routes'

const { Header, Sider, Content } = Layout

const APP_NAME = '数据管理平台'
/** 关闭全部标签后的兜底页面 */
const HOME_PATH = '/task/list'

/** 将路由生成的菜单树转换为 AntD Menu 需要的结构 */
function toAntdMenuItems(nodes: MenuNode[]): NonNullable<MenuProps['items']> {
  return nodes.map((node) => ({
    key: node.key,
    label: node.label,
    icon: node.icon,
    ...(node.children?.length ? { children: toAntdMenuItems(node.children) } : {}),
  }))
}

const menuNodes = buildMenuItems(appRoutes)
const menuItems = toAntdMenuItems(menuNodes)

interface TabEntry extends TagTopItem {
  /** 标签对应的路由地址快照（用于失活页面的 location 上下文） */
  location: Location
}

function createTab(page: PageRouteInfo, location: Location): TabEntry {
  // 标签 key 使用完整地址（动态路由按具体参数区分标签，如不同股票的详情页）
  const state = location.state as { tabTitle?: string } | null
  return {
    key: location.pathname,
    label: state?.tabTitle || page.title,
    icon: page.icon,
    location,
  }
}

export default function BasicLayout() {
  const location = useLocation()
  const navigate = useNavigate()
  const outlet = useOutlet()

  // 当前地址匹配到的页面（默认首页 / 未知地址为 undefined，交给 Outlet 重定向）
  const activePage = resolvePageRoute(location.pathname)

  // 菜单高亮：不在菜单中的页面（如股票详情）按 activeMenu 高亮所属菜单
  const { selectedKeys, openKeys: requiredOpenKeys } = useMemo(
    () => getMenuStateByPath(activePage?.activeMenu ?? location.pathname, menuNodes),
    [activePage, location.pathname],
  )

  // openKeys 由用户交互控制，同时路由变化时自动展开对应分组
  const [openKeys, setOpenKeys] = useState<string[]>(requiredOpenKeys)

  useEffect(() => {
    setOpenKeys((prev) => Array.from(new Set([...prev, ...requiredOpenKeys])))
  }, [requiredOpenKeys])

  const handleMenuClick: MenuProps['onClick'] = ({ key }) => {
    if (key.startsWith('/') && key !== location.pathname) {
      navigate(key)
    }
  }

  // ===== 多标签 + 路由缓存 =====
  // 已打开的标签页
  const [tabs, setTabs] = useState<TabEntry[]>(() =>
    activePage ? [createTab(activePage, location)] : [],
  )

  // 每个页面首次渲染得到的路由元素：缓存在这里，切走时只是隐藏，切回时状态仍在
  const outletCacheRef = useRef<Map<string, ReactNode>>(new Map())
  // 缓存版本：关闭标签时递增，重新打开同一页面时用新的 key 强制重新挂载
  const cacheVersionRef = useRef<Map<string, number>>(new Map())
  const getCacheVersion = (key: string) => cacheVersionRef.current.get(key) ?? 0
  // 刷新当前标签页时的短暂 loading 态（只影响刷新按钮转圈）
  const [refreshing, setRefreshing] = useState(false)
  const refreshTimerRef = useRef<number | null>(null)

  useEffect(
    () => () => {
      if (refreshTimerRef.current !== null) window.clearTimeout(refreshTimerRef.current)
    },
    [],
  )
  if (activePage && outlet && !outletCacheRef.current.has(location.pathname)) {
    outletCacheRef.current.set(location.pathname, outlet)
  }

  // 监听路由变化：新页面加入标签，已打开的页面只更新 location 快照
  useEffect(() => {
    const page = resolvePageRoute(location.pathname)
    if (!page) return
    const key = location.pathname
    const state = location.state as { tabTitle?: string } | null
    setTabs((prev) => {
      const index = prev.findIndex((tab) => tab.key === key)
      if (index === -1) return [...prev, createTab(page, location)]
      const next = prev.slice()
      next[index] = {
        ...prev[index],
        location,
        ...(state?.tabTitle ? { label: state.tabTitle } : {}),
      }
      return next
    })
  }, [location])

  // 渲染用列表：当前页面可能还没进入 tabs（首次访问的首帧），先行补齐避免闪烁
  const entries = useMemo<TabEntry[]>(() => {
    const list = tabs.map((tab) =>
      activePage && tab.key === location.pathname ? { ...tab, location } : tab,
    )
    if (activePage && !list.some((tab) => tab.key === location.pathname)) {
      list.push(createTab(activePage, location))
    }
    return list
  }, [tabs, activePage, location])

  const tagItems = useMemo<TagTopItem[]>(
    () => entries.map(({ key, label, icon }) => ({ key, label, icon })),
    [entries],
  )

  // 切换标签：按地址导航即可，页面已有缓存不会重新挂载；带上目标标签 state 避免标题丢失
  const handleTabChange = (key: string) => {
    if (key === location.pathname) return
    const target = entries.find((entry) => entry.key === key)
    navigate(key, { state: target?.location.state ?? null })
  }

  // 关闭标签：销毁该页面缓存，若关闭的是当前页则优先切到右侧相邻标签，否则左侧；
  // 最后一个标签被关闭时回到首页并重新打开首页标签
  const handleTabClose = (key: string) => {
    const index = tabs.findIndex((tab) => tab.key === key)
    if (index === -1) return
    const remaining = tabs.filter((tab) => tab.key !== key)
    outletCacheRef.current.delete(key)
    cacheVersionRef.current.set(key, getCacheVersion(key) + 1)

    if (remaining.length === 0) {
      if (location.pathname === HOME_PATH) {
        // 已在首页：重建首页标签，缓存版本已递增，会重新挂载
        const home = resolvePageRoute(HOME_PATH)
        setTabs(home ? [createTab(home, location)] : [])
        return
      }
      // 切回首页，由路由监听自动补上首页标签
      setTabs([])
      navigate(HOME_PATH)
      return
    }

    setTabs(remaining)
    if (key === location.pathname) {
      const neighbor = remaining[Math.min(index, remaining.length - 1)]
      navigate(neighbor.key)
    }
  }

  // 刷新标签对应的子路由：清掉该页缓存并递增缓存版本，pane 的 key 变化会重新挂载页面实例，
  // 页面内的 useEffect 重新执行（重新拉取数据），其它标签的缓存状态不受影响
  const handleTabRefresh = (key: string) => {
    if (!outletCacheRef.current.has(key) && key !== location.pathname) return
    outletCacheRef.current.delete(key)
    cacheVersionRef.current.set(key, getCacheVersion(key) + 1)
    setRefreshing(true)
    if (refreshTimerRef.current !== null) window.clearTimeout(refreshTimerRef.current)
    refreshTimerRef.current = window.setTimeout(() => {
      setRefreshing(false)
      refreshTimerRef.current = null
    }, 600)
  }

  return (
    <Layout className="app-shell">
      <Header className="app-header">
        <div className="app-header__brand">
          <span className="app-header__logo">
            <LineChartOutlined />
          </span>
          <span className="app-header__title">{APP_NAME}</span>
        </div>
        <Avatar className="app-header__avatar" size={34} icon={<UserOutlined />} />
      </Header>

      <Layout className="app-body">
        <Sider width={220} theme="light" className="app-sider">
          <Menu
            className="app-menu"
            mode="inline"
            items={menuItems}
            selectedKeys={selectedKeys}
            openKeys={openKeys}
            onOpenChange={(keys) => setOpenKeys(keys)}
            onClick={handleMenuClick}
          />
        </Sider>

        <Content className="app-content">
          <TagTop
            items={tagItems}
            activeKey={location.pathname}
            onChange={handleTabChange}
            onClose={handleTabClose}
            onRefresh={handleTabRefresh}
            refreshing={refreshing}
          />

          <div className="route-view">
            {entries.map((entry) => {
              const isActive = entry.key === location.pathname
              const element =
                outletCacheRef.current.get(entry.key) ?? (isActive ? outlet : null)
              return (
                <div
                  key={`${entry.key}#${getCacheVersion(entry.key)}`}
                  className="route-view__pane"
                  style={{ display: isActive ? undefined : 'none' }}
                >
                  {element ? (
                    <UNSAFE_LocationContext.Provider
                      value={{ location: entry.location, navigationType: NavigationType.Pop }}
                    >
                      {element}
                    </UNSAFE_LocationContext.Provider>
                  ) : null}
                </div>
              )
            })}

            {/* 非页面地址（默认首页重定向 / 未匹配地址回落）仍走 Outlet */}
            {activePage ? null : <Outlet />}
          </div>
        </Content>
      </Layout>
    </Layout>
  )
}
