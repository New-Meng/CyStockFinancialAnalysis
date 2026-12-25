import {
  forwardRef,
  useEffect,
  useImperativeHandle,
  useRef,
  type CSSProperties,
} from 'react'
import * as echarts from 'echarts/core'
import { BarChart, LineChart } from 'echarts/charts'
import {
  DataZoomComponent,
  GridComponent,
  LegendComponent,
  TitleComponent,
  TooltipComponent,
} from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import type { EChartsCoreOption, EChartsType } from 'echarts/core'

// 按需注册：只打包项目用到的图表与组件，避免全量引入
echarts.use([
  LineChart,
  BarChart,
  GridComponent,
  TooltipComponent,
  DataZoomComponent,
  LegendComponent,
  TitleComponent,
  CanvasRenderer,
])

/** 事件回调签名（与 echarts 的 on 参数保持一致，弱化为 any 方便业务侧使用） */
// eslint-disable-next-line @typescript-eslint/no-explicit-any
export type EChartEventHandler = (params: any, instance: EChartsType) => void

export interface EChartProps {
  /** ECharts option；传 null / undefined 时清空图表 */
  option: EChartsCoreOption | null | undefined
  /** 是否展示加载遮罩 */
  loading?: boolean
  /** 容器高度，默认撑满父容器（100%） */
  height?: number | string
  className?: string
  style?: CSSProperties
  /** 合并模式：默认 true，每次用新 option 完全替换，避免系列/坐标轴残留 */
  notMerge?: boolean
  /** 是否开启按需重绘（默认 false，配置变更立即重绘） */
  lazyUpdate?: boolean
  /** 初始化主题 */
  theme?: string | object
  /** 事件监听：{ click: (params, instance) => void } */
  onEvents?: Record<string, EChartEventHandler>
  /** 实例初始化完成回调 */
  onReady?: (instance: EChartsType) => void
  /** 空态内容：option 为空时由外部决定是否展示空态，这里仅透传 className */
  ariaLabel?: string
}

export interface EChartRef {
  /** 获取 echarts 实例 */
  getInstance: () => EChartsType | null
  /** 手动触发 resize */
  resize: () => void
}

const LOADING_CONFIG = {
  text: '加载中...',
  color: '#a855f7',
  textColor: '#6d5b9c',
  maskColor: 'rgba(255, 255, 255, 0.72)',
  fontSize: 13,
}

/**
 * 公共 ECharts 组件
 *
 * - 负责实例的创建 / 销毁、option 更新、loading 遮罩与容器尺寸自适应（ResizeObserver）
 * - 页面只需传入 option；业务图表配置由各自页面组织
 * - 标签页隐藏（display: none）时容器尺寸为 0，重新显示后 ResizeObserver 会自动 resize
 */
const EChart = forwardRef<EChartRef, EChartProps>(function EChart(
  {
    option,
    loading = false,
    height = '100%',
    className,
    style,
    notMerge = true,
    lazyUpdate = false,
    theme,
    onEvents,
    onReady,
    ariaLabel,
  },
  ref,
) {
  const containerRef = useRef<HTMLDivElement | null>(null)
  const instanceRef = useRef<EChartsType | null>(null)
  const onReadyRef = useRef(onReady)
  onReadyRef.current = onReady

  // 初始化实例 + 监听容器尺寸变化
  useEffect(() => {
    const container = containerRef.current
    if (!container) return

    const instance = echarts.init(container, theme, { renderer: 'canvas' })
    instanceRef.current = instance
    onReadyRef.current?.(instance)

    let frame = 0
    const observer = new ResizeObserver(() => {
      cancelAnimationFrame(frame)
      frame = requestAnimationFrame(() => {
        if (!instance.isDisposed()) instance.resize()
      })
    })
    observer.observe(container)

    return () => {
      cancelAnimationFrame(frame)
      observer.disconnect()
      instance.dispose()
      instanceRef.current = null
    }
    // theme 仅在初始化时生效，后续变更不重建实例
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  // 更新 option
  useEffect(() => {
    const instance = instanceRef.current
    if (!instance || instance.isDisposed()) return
    if (!option) {
      instance.clear()
      return
    }
    instance.setOption(option, { notMerge, lazyUpdate })
  }, [option, notMerge, lazyUpdate])

  // loading 遮罩
  useEffect(() => {
    const instance = instanceRef.current
    if (!instance || instance.isDisposed()) return
    if (loading) {
      instance.showLoading('default', LOADING_CONFIG)
    } else {
      instance.hideLoading()
    }
  }, [loading])

  // 事件绑定
  useEffect(() => {
    const instance = instanceRef.current
    if (!instance || instance.isDisposed() || !onEvents) return
    const entries = Object.entries(onEvents)
    const bound = entries.map(([eventName, handler]) => {
      const listener = (params: unknown) => handler(params, instance)
      instance.on(eventName, listener)
      return [eventName, listener] as const
    })
    return () => {
      if (instance.isDisposed()) return
      bound.forEach(([eventName, listener]) => instance.off(eventName, listener))
    }
  }, [onEvents])

  useImperativeHandle(ref, () => ({
    getInstance: () => instanceRef.current,
    resize: () => {
      const instance = instanceRef.current
      if (instance && !instance.isDisposed()) instance.resize()
    },
  }))

  return (
    <div
      ref={containerRef}
      className={`echart${className ? ` ${className}` : ''}`}
      style={{ width: '100%', height, ...style }}
      role="img"
      aria-label={ariaLabel}
    />
  )
})

export default EChart
