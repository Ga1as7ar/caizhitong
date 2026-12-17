import { describe, expect, it } from 'vitest';
import type { Role } from '@/api/types';
import { availableTransitions, canEditPlan, lineAmount, sumPlanLines, validatePlanLines } from './purchaseLogic';

/** 模拟角色层级: ADMIN 拥有全部 */
const asRole = (role: Role) => (r: Role) => role === 'ADMIN' || r === role || r === 'STUDENT' || r === 'GUEST';

describe('采购计划状态机按钮可用性', () => {
  it('草稿: 采购员可提交/取消, 教师无操作', () => {
    expect(availableTransitions('DRAFT', asRole('PURCHASER')).map((t) => t.to)).toEqual(['SUBMITTED', 'CANCELLED']);
    expect(availableTransitions('DRAFT', asRole('TEACHER'))).toEqual([]);
  });
  it('待审批: 教师可审批通过/驳回, 采购员只能取消', () => {
    expect(availableTransitions('SUBMITTED', asRole('TEACHER')).map((t) => t.to)).toEqual(['APPROVED', 'CANCELLED']);
    expect(availableTransitions('SUBMITTED', asRole('PURCHASER')).map((t) => t.to)).toEqual(['CANCELLED']);
  });
  it('已审批 → 已下单 → 已到货', () => {
    expect(availableTransitions('APPROVED', asRole('PURCHASER'))[0].to).toBe('ORDERED');
    expect(availableTransitions('ORDERED', asRole('PURCHASER'))[0].to).toBe('RECEIVED');
  });
  it('终态无操作', () => {
    expect(availableTransitions('RECEIVED', asRole('ADMIN'))).toEqual([]);
    expect(availableTransitions('CANCELLED', asRole('ADMIN'))).toEqual([]);
  });
  it('学生无任何操作', () => {
    (['DRAFT', 'SUBMITTED', 'APPROVED', 'ORDERED'] as const).forEach((s) =>
      expect(availableTransitions(s, asRole('STUDENT'))).toEqual([]),
    );
  });
  it('仅草稿且采购员可编辑', () => {
    expect(canEditPlan('DRAFT', asRole('PURCHASER'))).toBe(true);
    expect(canEditPlan(undefined, asRole('PURCHASER'))).toBe(true);
    expect(canEditPlan('SUBMITTED', asRole('PURCHASER'))).toBe(false);
    expect(canEditPlan('DRAFT', asRole('TEACHER'))).toBe(false);
  });
});

describe('明细金额计算', () => {
  it('行金额规避浮点误差', () => {
    expect(lineAmount(3, 0.1)).toBe(0.3);
    expect(lineAmount(1.005, 100)).toBe(100.5);
    expect(lineAmount(undefined, 5)).toBe(0);
  });
  it('合计', () => {
    expect(sumPlanLines([{ qty: 2, estPrice: 12.5 }, { qty: 3, estPrice: 0.1 }])).toBe(25.3);
    expect(sumPlanLines([])).toBe(0);
  });
});

describe('validatePlanLines', () => {
  it('空明细', () => expect(validatePlanLines([])).toMatch('至少'));
  it('未选材料', () => expect(validatePlanLines([{ itemId: 0, qty: 1, estPrice: 1 }])).toMatch('第 1 行未选择材料'));
  it('数量非法', () => expect(validatePlanLines([{ itemId: 1, qty: 0, estPrice: 1 }])).toMatch('数量'));
  it('单价为负', () => expect(validatePlanLines([{ itemId: 1, qty: 1, estPrice: -1 }])).toMatch('单价'));
  it('重复材料', () =>
    expect(validatePlanLines([{ itemId: 1, qty: 1, estPrice: 1 }, { itemId: 1, qty: 2, estPrice: 1 }])).toMatch('重复'));
  it('合法', () => expect(validatePlanLines([{ itemId: 1, qty: 1, estPrice: 0 }])).toBeUndefined());
});
