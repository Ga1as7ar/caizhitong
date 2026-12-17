import { useMemo } from 'react';
import type { TopItem } from '@/api/types';
import { buildTopItemsOption, type TrendMetric } from '@/pages/dashboard/dashboardLogic';
import EChart from './EChart';

/** 领用 Top N 横向柱状 */
export default function TopItemsChart({ data, metric = 'amount', loading, height = 320 }: {
  data: TopItem[]; metric?: TrendMetric; loading?: boolean; height?: number;
}) {
  const option = useMemo(() => buildTopItemsOption(data, metric), [data, metric]);
  return <EChart option={option} loading={loading} height={height} empty={data.length === 0} />;
}
