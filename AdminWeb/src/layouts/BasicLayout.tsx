import { useEffect, useMemo, useState } from 'react'
import { Avatar, Layout, Menu, type MenuProps } from 'antd'
import { LineChartOutlined, UserOutlined } from '@ant-design/icons'
import { Outlet, useLocation, useNavigate } from 'react-router-dom'
import { buildMenuItems, getMenuStateByPath, type MenuNode } from '../router/menu'
import { appRoutes } from '../router/routes'

const { Header, Sider, Content } = Layout

const APP_NAME = '股票数据管理平台'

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

export default function BasicLayout() {
  const location = useLocation()
  const navigate = useNavigate()

  const { selectedKeys, openKeys: requiredOpenKeys } = useMemo(
    () => getMenuStateByPath(location.pathname, menuNodes),
    [location.pathname],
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
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  )
}
