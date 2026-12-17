import { describe, expect, it } from 'vitest';
import { buildTopItemsOption, fillTrend, quotaPercent, toTrendSeries } from './dashboardLogic';

describe('fillTrend 趋势数据补齐', () => {
  it('缺失日期补 0 并按日期升序', () => {
    const r = fillTrend(
      [
        { date: '2026-11-10', inQty: 5, outQty: 2, inAmount: 50, outAmount: 20 },
        { date: '2026-11-08', inQty: 1, outQty: 0, inAmount: 10, outAmount: 0 },
      ],
      4,
      '2026-11-10',
    );
    expect(r.map((p) => p.date)).toEqual(['2026-11-07', '2026-11-08', '2026-11-09', '2026-11-10']);
    expect(r[0]).toEqual({ date: '2026-11-07', inQty: 0, outQty: 0, inAmount: 0, outAmount: 0 });
    expect(r[1].inQty).toBe(1);
    expect(r[3].outAmount).toBe(20);
  });

  it('空数组返回 N 天全 0', () => {
    const r = fillTrend([], 30, '2026-11-10');
    expect(r).toHaveLength(30);
    expect(r.every((p) => p.inQty === 0 && p.outAmount === 0)).toBe(true);
    expect(r[29].date).toBe('2026-11-10');
  });

  it('忽略窗口外的数据', () => {
    const r = fillTrend([{ date: '2026-10-01', inQty: 9, outQty: 9, inAmount: 9, outAmount: 9 }], 3, '2026-11-10');
    expect(r.every((p) => p.inQty === 0)).toBe(true);
  });
});

describe('toTrendSeries 数量/金额切换', () => {
  const pts = [{ date: '2026-11-09', inQty: 3, outQty: 1, inAmount: 30.5, outAmount: 10 }];
  it('数量', () => {
    expect(toTrendSeries(pts, 'qty')).toEqual({ dates: ['11-09'], inData: [3], outData: [1] });
  });
  it('金额', () => {
    expect(toTrendSeries(pts, 'amount')).toEqual({ dates: ['11-09'], inData: [30.5], outData: [10] });
  });
});

describe('buildTopItemsOption', () => {
  it('横向柱状按升序排列, 使最大值显示在顶部', () => {
    const opt = buildTopItemsOption(
      [
        { itemId: 1, itemName: 'A', unit: '瓶', qty: 10, amount: 5 },
        { itemId: 2, itemName: 'B', unit: '瓶', qty: 2, amount: 50 },
      ],
      'amount',
    );
    expect(opt.yAxis.data).toEqual(['A', 'B']);
    expect(opt.series[0].data).toEqual([5, 50]);
  });
});

describe('quotaPercent', () => {
  it('正常比例保留一位小数', () => expect(quotaPercent(123, 1000)).toBe(12.3));
  it('超额封顶 100', () => expect(quotaPercent(1500, 1000)).toBe(100));
  it('无限额返回 0', () => expect(quotaPercent(100, 0)).toBe(0));
});
