import { useMemo } from 'react';
import type { TrendPoint } from '@/api/types';
import { buildTrendOption, type TrendMetric } from '@/pages/dashboard/dashboardLogic';
import EChart from './EChart';

/** 近 N 天出入库趋势折线(数量/金额) */
export default function TrendChart({ data, metric, loading, height = 300 }: {
  data: TrendPoint[]; metric: TrendMetric; loading?: boolean; height?: number;
}) {
  const option = useMemo(() => buildTrendOption(data, metric), [data, metric]);
  return <EChart option={option} loading={loading} height={height} empty={data.length === 0} />;
}
