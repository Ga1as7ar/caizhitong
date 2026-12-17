import type { AppRoute } from './types';
import { baseRoutes } from './base';
import { stockRoutes } from './stock';
import { reportRoutes } from './report';

/**
 * 路由聚合:
 *  - base.tsx   基础资料/系统管理(材料、类目、用户、项目、学期、供应商、审计、配置)
 *  - stock.tsx  库存业务(扫码、入库、领用、归还、报废、盘点、审批、单据流水)
 *  - report.tsx 仪表盘/报表/预警/采购/标签/通知/备份
 *
 * 菜单分组合并规则: 顶层路由若 path 以某个分组(带 children、无 component 的路由)的 path 为前缀,
 * 则并入该分组(例如 report.tsx 中的 /system/backups 自动并入 base.tsx 的“系统管理”)。
 * 各成员的路由文件因此可以独立维护而不互相修改。
 */
function mergeGroups(routes: AppRoute[]): AppRoute[] {
  const groups = routes
    .filter((r) => r.children && !r.component)
    .map((g) => ({ ...g, children: [...(g.children ?? [])] }));
  const result: AppRoute[] = [];
  for (const r of routes) {
    if (r.children && !r.component) continue;
    const g = groups.find((x) => r.path.startsWith(`${x.path}/`));
    if (g) g.children.push(r);
    else result.push(r);
  }
  for (const g of groups) g.children.sort((a, b) => (a.order ?? 100) - (b.order ?? 100));
  return [...result, ...groups].sort((a, b) => (a.order ?? 100) - (b.order ?? 100));
}

export const appRoutes: AppRoute[] = mergeGroups([...reportRoutes, ...stockRoutes, ...baseRoutes]);

export function flattenRoutes(routes: AppRoute[]): AppRoute[] {
  return routes.flatMap((r) => [...(r.component ? [r] : []), ...flattenRoutes(r.children ?? [])]);
}
