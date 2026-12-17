import type { FundRow, SummaryRow } from '@/api/types';
import { round2 } from '@/pages/purchase/purchaseLogic';

export interface SummaryTotals {
  outAmount: number;
  returnAmount: number;
  netAmount: number;
  itemCount: number;
}

/** 学期耗材汇总合计(金额跨单位可加; 数量单位不同不做合计) */
export function summaryTotals(rows: SummaryRow[]): SummaryTotals {
  return rows.reduce<SummaryTotals>(
    (acc, r) => ({
      outAmount: round2(acc.outAmount + Number(r.outAmount ?? 0)),
      returnAmount: round2(acc.returnAmount + Number(r.returnAmount ?? 0)),
      netAmount: round2(acc.netAmount + Number(r.netAmount ?? 0)),
      itemCount: acc.itemCount + 1,
    }),
    { outAmount: 0, returnAmount: 0, netAmount: 0, itemCount: 0 },
  );
}

/**
 * 类目列合并单元格: 连续相同 categoryName 的行合并。
 * 返回与 rows 等长的 rowSpan 数组(被合并的行为 0)。
 */
export function categoryRowSpans(rows: Pick<SummaryRow, 'categoryName'>[]): number[] {
  const spans = new Array<number>(rows.length).fill(0);
  let start = 0;
  for (let i = 1; i <= rows.length; i++) {
    if (i === rows.length || rows[i].categoryName !== rows[start].categoryName) {
      spans[start] = i - start;
      start = i;
    }
  }
  return spans;
}

export interface FundTotals {
  projectCount: number;
  txnCount: number;
  outAmount: number;
  returnAmount: number;
  netAmount: number;
  budgetAmount: number;
}

export function fundTotals(rows: FundRow[]): FundTotals {
  return rows.reduce<FundTotals>(
    (acc, r) => ({
      projectCount: acc.projectCount + 1,
      txnCount: acc.txnCount + Number(r.txnCount ?? 0),
      outAmount: round2(acc.outAmount + Number(r.outAmount ?? 0)),
      returnAmount: round2(acc.returnAmount + Number(r.returnAmount ?? 0)),
      netAmount: round2(acc.netAmount + Number(r.netAmount ?? 0)),
      budgetAmount: round2(acc.budgetAmount + Number(r.budgetAmount ?? 0)),
    }),
    { projectCount: 0, txnCount: 0, outAmount: 0, returnAmount: 0, netAmount: 0, budgetAmount: 0 },
  );
}

/**
 * 预算使用率(百分比, 保留 1 位小数); 无预算返回 undefined。
 * 优先按 净领用金额 / 预算 计算; 预算缺失时退回后端 budgetUsedRate(0~1 小数)。
 */
export function budgetPercent(row: Pick<FundRow, 'netAmount' | 'budgetAmount' | 'budgetUsedRate'>): number | undefined {
  if (row.budgetAmount && row.budgetAmount > 0) {
    return Math.round((Number(row.netAmount ?? 0) / row.budgetAmount) * 1000) / 10;
  }
  if (row.budgetUsedRate !== undefined && row.budgetUsedRate !== null) {
    return Math.round(Number(row.budgetUsedRate) * 1000) / 10;
  }
  return undefined;
}

/** 预算使用率对应的进度条状态: ≥100% 超支红色, ≥80% 预警橙色 */
export function budgetStatus(percent: number): 'exception' | 'normal' | 'active' {
  if (percent >= 100) return 'exception';
  if (percent >= 80) return 'active';
  return 'normal';
}
