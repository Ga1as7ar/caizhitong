import { useMemo } from 'react';
import type { CategoryShare } from '@/api/types';
import { buildCategoryShareOption } from '@/pages/dashboard/dashboardLogic';
import EChart from './EChart';

/** 库存金额按大类占比(环形饼图) */
export default function CategoryPieChart({ data, loading, height = 320 }: {
  data: CategoryShare[]; loading?: boolean; height?: number;
}) {
  const option = useMemo(() => buildCategoryShareOption(data), [data]);
  const empty = data.every((c) => !(Number(c.stockAmount) > 0));
  return <EChart option={option} loading={loading} height={height} empty={empty} />;
}
