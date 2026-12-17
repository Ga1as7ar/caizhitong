import dayjs from 'dayjs';
import type { CategoryShare, TopItem, TrendPoint } from '@/api/types';

export type TrendMetric = 'qty' | 'amount';

/**
 * 补齐近 N 天的趋势数据: 后端可能省略无发生额的日期, 这里按天补 0 并按日期升序排列。
 * @param end 截止日期(含), 默认今天
 */
export function fillTrend(points: TrendPoint[], days = 30, end: string | Date = new Date()): TrendPoint[] {
  const map = new Map<string, TrendPoint>();
  points.forEach((p) => map.set(dayjs(p.date).format('YYYY-MM-DD'), p));
  const last = dayjs(end).startOf('day');
  const out: TrendPoint[] = [];
  for (let i = days - 1; i >= 0; i--) {
    const d = last.subtract(i, 'day').format('YYYY-MM-DD');
    const p = map.get(d);
    out.push({
      date: d,
      inQty: Number(p?.inQty ?? 0),
      outQty: Number(p?.outQty ?? 0),
      inAmount: Number(p?.inAmount ?? 0),
      outAmount: Number(p?.outAmount ?? 0),
    });
  }
  return out;
}

/** 趋势数据 → 折线图所需的 x 轴与两条序列(入库/出库) */
export function toTrendSeries(points: TrendPoint[], metric: TrendMetric) {
  return {
    dates: points.map((p) => dayjs(p.date).format('MM-DD')),
    inData: points.map((p) => (metric === 'qty' ? p.inQty : p.inAmount)),
    outData: points.map((p) => (metric === 'qty' ? p.outQty : p.outAmount)),
  };
}

/** 出入库趋势折线 option */
export function buildTrendOption(points: TrendPoint[], metric: TrendMetric) {
  const { dates, inData, outData } = toTrendSeries(points, metric);
  const unit = metric === 'amount' ? '金额(元)' : '数量';
  return {
    tooltip: { trigger: 'axis' },
    legend: { data: ['入库', '出库'], top: 0 },
    grid: { left: 8, right: 16, top: 36, bottom: 8, containLabel: true },
    xAxis: { type: 'category', boundaryGap: false, data: dates },
    yAxis: { type: 'value', name: unit, nameTextStyle: { align: 'left' } },
    series: [
      { name: '入库', type: 'line', smooth: 0.3, smoothMonotone: 'x', showSymbol: false, areaStyle: { opacity: 0.12 }, data: inData, itemStyle: { color: '#52c41a' } },
      { name: '出库', type: 'line', smooth: 0.3, smoothMonotone: 'x', showSymbol: false, areaStyle: { opacity: 0.12 }, data: outData, itemStyle: { color: '#1677ff' } },
    ],
  };
}

/** 领用 Top10 横向柱状 option(数量最大者在最上方) */
export function buildTopItemsOption(items: TopItem[], metric: TrendMetric) {
  const sorted = [...items].sort((a, b) => (metric === 'qty' ? a.qty - b.qty : a.amount - b.amount));
  return {
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
    },
    grid: { left: 8, right: 56, top: 8, bottom: 8, containLabel: true },
    xAxis: { type: 'value', splitNumber: 3, axisLabel: { hideOverlap: true } },
    yAxis: {
      type: 'category',
      data: sorted.map((i) => i.itemName),
      axisLabel: { width: 90, overflow: 'truncate' },
    },
    series: [
      {
        name: metric === 'qty' ? '领用数量' : '领用金额',
        type: 'bar',
        barMaxWidth: 18,
        data: sorted.map((i) => (metric === 'qty' ? i.qty : i.amount)),
        itemStyle: { color: '#1677ff', borderRadius: [0, 4, 4, 0] },
        label: { show: true, position: 'right' },
      },
    ],
  };
}

/** 库存金额按大类饼图 option */
export function buildCategoryShareOption(list: CategoryShare[]) {
  return {
    tooltip: { trigger: 'item', formatter: '{b}<br/>¥{c} ({d}%)' },
    legend: { type: 'scroll', bottom: 0 },
    series: [
      {
        name: '库存金额',
        type: 'pie',
        radius: ['38%', '62%'],
        center: ['50%', '45%'],
        avoidLabelOverlap: true,
        itemStyle: { borderColor: '#fff', borderWidth: 2 },
        label: { formatter: '{b}\n{d}%', overflow: 'break', width: 72 },
        labelLayout: { hideOverlap: true },
        data: list.filter((c) => Number(c.stockAmount) > 0).map((c) => ({ name: c.categoryName, value: Number(c.stockAmount) })),
      },
    ],
  };
}

/** 月度限额使用百分比(0~100, 无限额时返回 0) */
export function quotaPercent(used: number | undefined, quota: number | undefined): number {
  if (!quota || quota <= 0) return 0;
  return Math.min(100, Math.round(((used ?? 0) / quota) * 1000) / 10);
}
