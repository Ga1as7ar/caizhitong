import { useEffect, useRef, type CSSProperties } from 'react';
import ReactEChartsCore from 'echarts-for-react/esm/core';
import { Empty } from 'antd';
import { echarts } from './echarts';

interface Props {
  // echarts-for-react 的 option 类型本身即为 any, 这里放宽为对象
  option: Record<string, unknown>;
  height?: number | string;
  loading?: boolean;
  empty?: boolean;
  style?: CSSProperties;
  onEvents?: Record<string, (params: unknown) => void>;
}

/** 通用 ECharts 容器: 按需引入的 echarts/core, 自动随窗口/容器尺寸自适应 */
export default function EChart({ option, height = 300, loading, empty, style, onEvents }: Props) {
  const ref = useRef<ReactEChartsCore>(null);
  const wrap = useRef<HTMLDivElement>(null);

  // echarts-for-react 会忽略首次尺寸变化(isInitialResize), 布局稳定前初始化会导致图表宽度不对;
  // 这里用 ResizeObserver 兜底, 容器尺寸变化即 resize
  useEffect(() => {
    const el = wrap.current;
    if (!el || typeof ResizeObserver === 'undefined') return;
    let raf = 0;
    const ro = new ResizeObserver(() => {
      cancelAnimationFrame(raf);
      // 必须传 auto: echarts-for-react 以固定宽高 init, 无参 resize 会沿用初始尺寸
      raf = requestAnimationFrame(() => ref.current?.getEchartsInstance()?.resize({ width: 'auto', height: 'auto' }));
    });
    ro.observe(el);
    return () => {
      cancelAnimationFrame(raf);
      ro.disconnect();
    };
  }, [empty]);

  if (empty && !loading) {
    return (
      <div style={{ height, display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无数据" />
      </div>
    );
  }
  return (
    <div ref={wrap} style={{ width: '100%' }}>
      <ReactEChartsCore
        ref={ref}
        echarts={echarts}
        option={option}
        notMerge
        lazyUpdate
        autoResize
        showLoading={loading}
        loadingOption={{ text: '加载中…' }}
        onEvents={onEvents}
        style={{ height, width: '100%', ...style }}
      />
    </div>
  );
}
