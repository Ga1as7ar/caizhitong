import { describe, expect, it } from 'vitest';
import type { FundRow, SummaryRow } from '@/api/types';
import { budgetPercent, budgetStatus, categoryRowSpans, fundTotals, summaryTotals } from './reportLogic';

const row = (categoryName: string, outAmount: number, returnAmount: number): SummaryRow => ({
  categoryName, itemCode: 'M1', itemName: 'x', unit: '瓶',
  outQty: 1, returnQty: 0, scrapQty: 0, netQty: 1,
  outAmount, returnAmount, netAmount: outAmount - returnAmount,
});

describe('学期汇总合计', () => {
  it('金额合计精确到分', () => {
    const t = summaryTotals([row('A', 0.1, 0), row('A', 0.2, 0.05), row('B', 100, 10)]);
    expect(t).toEqual({ outAmount: 100.3, returnAmount: 10.05, netAmount: 90.25, itemCount: 3 });
  });
  it('空数据', () => expect(summaryTotals([]).itemCount).toBe(0));
});

describe('类目合并单元格', () => {
  it('连续相同类目合并', () => {
    expect(categoryRowSpans([{ categoryName: 'A' }, { categoryName: 'A' }, { categoryName: 'B' }, { categoryName: 'A' }]))
      .toEqual([2, 0, 1, 1]);
  });
  it('空数组', () => expect(categoryRowSpans([])).toEqual([]));
});

describe('经费对应表', () => {
  const f = (p: Partial<FundRow>): FundRow => ({
    projectNo: 'P', projectName: 'n', projectType: 'TEACHING', txnCount: 1,
    outAmount: 0, returnAmount: 0, netAmount: 0, ...p,
  });
  it('合计', () => {
    const t = fundTotals([f({ txnCount: 3, outAmount: 100, netAmount: 90, budgetAmount: 1000 }), f({ txnCount: 2, outAmount: 0.1, netAmount: 0.1 })]);
    expect(t).toEqual({ projectCount: 2, txnCount: 5, outAmount: 100.1, returnAmount: 0, netAmount: 90.1, budgetAmount: 1000 });
  });
  it('预算使用率: 按净支出/预算', () => expect(budgetPercent(f({ netAmount: 850, budgetAmount: 1000 }))).toBe(85));
  it('预算缺失时用后端比例', () => expect(budgetPercent(f({ budgetUsedRate: 0.4567 }))).toBe(45.7));
  it('无预算', () => expect(budgetPercent(f({}))).toBeUndefined());
  it('进度条状态', () => {
    expect(budgetStatus(50)).toBe('normal');
    expect(budgetStatus(80)).toBe('active');
    expect(budgetStatus(120)).toBe('exception');
  });
});
