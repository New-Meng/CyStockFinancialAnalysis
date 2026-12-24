import type { ThemeConfig } from 'antd'

/** 品牌紫粉色系（紫 → 粉渐变） */
export const brand = {
  primary: '#A855F7',
  primaryDeep: '#7C3AED',
  pink: '#EC4899',
  gradient: 'linear-gradient(90deg, #7C3AED 0%, #A855F7 52%, #EC4899 100%)',
}

/** AntD 全局主题配置 */
export const themeConfig: ThemeConfig = {
  token: {
    colorPrimary: brand.primary,
    colorInfo: brand.primary,
    colorLink: brand.primary,
    colorLinkHover: '#C084FC',
    borderRadius: 8,
    colorBgLayout: '#F6F4FB',
    fontFamily:
      "-apple-system, BlinkMacSystemFont, 'Segoe UI', 'PingFang SC', 'Hiragino Sans GB', 'Microsoft YaHei', sans-serif",
  },
  components: {
    Layout: {
      headerBg: 'transparent',
      headerHeight: 56,
      headerPadding: '0 24px',
      siderBg: '#FFFFFF',
      bodyBg: '#F6F4FB',
    },
    Menu: {
      itemBorderRadius: 8,
      itemMarginInline: 10,
      itemHoverBg: '#FAF5FF',
      itemSelectedBg: '#F3E8FF',
      itemSelectedColor: brand.primaryDeep,
      subMenuItemBg: 'transparent',
      activeBarBorderWidth: 0,
    },
    Card: {
      borderRadiusLG: 12,
    },
  },
}
