import type { PurchasePlanLine, PurchaseStatus, Role } from '@/api/types';

export const PURCHASE_STATUS_LABEL: Record<
  PurchaseStatus,
  { text: string; status: 'success' | 'processing' | 'error' | 'default' | 'warning' }
> = {
  DRAFT: { text: '草稿', status: 'default' },
  SUBMITTED: { text: '待审批', status: 'processing' },
  APPROVED: { text: '已审批', status: 'warning' },
  ORDERED: { text: '已下单', status: 'processing' },
  RECEIVED: { text: '已到货', status: 'success' },
  CANCELLED: { text: '已取消', status: 'error' },
};

/** 主流程顺序(用于步骤条) */
export const PURCHASE_FLOW: PurchaseStatus[] = ['DRAFT', 'SUBMITTED', 'APPROVED', 'ORDERED', 'RECEIVED'];

export interface PurchaseTransition {
  to: PurchaseStatus;
  label: string;
  /** 可执行该操作的角色(任一, 按层级判断) */
  roles: Role[];
  primary?: boolean;
  danger?: boolean;
  confirm: string;
}

/**
 * 采购计划状态机(契约 §21):
 * DRAFT→SUBMITTED→APPROVED(TEACHER)→ORDERED→RECEIVED；未到货前均可 CANCELLED
 */
const TRANSITIONS: Record<PurchaseStatus, PurchaseTransition[]> = {
  DRAFT: [
    { to: 'SUBMITTED', label: '提交审批', roles: ['PURCHASER'], primary: true, confirm: '提交后将不能再修改明细，确认提交？' },
    { to: 'CANCELLED', label: '取消计划', roles: ['PURCHASER'], danger: true, confirm: '确认取消该采购计划？' },
  ],
  SUBMITTED: [
    { to: 'APPROVED', label: '审批通过', roles: ['TEACHER'], primary: true, confirm: '确认审批通过该采购计划？' },
    { to: 'CANCELLED', label: '驳回/取消', roles: ['TEACHER', 'PURCHASER'], danger: true, confirm: '确认驳回并取消该采购计划？' },
  ],
  APPROVED: [
    { to: 'ORDERED', label: '标记已下单', roles: ['PURCHASER'], primary: true, confirm: '确认已向供应商下单？' },
    { to: 'CANCELLED', label: '取消计划', roles: ['PURCHASER'], danger: true, confirm: '确认取消该采购计划？' },
  ],
  ORDERED: [
    { to: 'RECEIVED', label: '标记已到货', roles: ['PURCHASER'], primary: true, confirm: '确认货物已到达？到货后请到“入库”办理入库。' },
    { to: 'CANCELLED', label: '取消计划', roles: ['PURCHASER'], danger: true, confirm: '确认取消该采购计划？' },
  ],
  RECEIVED: [],
  CANCELLED: [],
};

/**
 * 当前状态下, 用户可执行的流转操作。
 * @param can 角色判断函数(通常为 r => hasRole(user, r))
 */
export function availableTransitions(status: PurchaseStatus, can: (role: Role) => boolean): PurchaseTransition[] {
  return (TRANSITIONS[status] ?? []).filter((t) => t.roles.some(can));
}

/** 仅草稿可编辑明细, 且需采购员 */
export function canEditPlan(status: PurchaseStatus | undefined, can: (role: Role) => boolean): boolean {
  return (status === undefined || status === 'DRAFT') && can('PURCHASER');
}

/** 金额保留两位小数(规避浮点误差) */
export function round2(v: number): number {
  return Math.round((v + Number.EPSILON) * 100) / 100;
}

/** 行金额 = 数量 × 预估单价 */
export function lineAmount(qty?: number | null, price?: number | null): number {
  const q = Number(qty ?? 0);
  const p = Number(price ?? 0);
  if (!Number.isFinite(q) || !Number.isFinite(p)) return 0;
  return round2(q * p);
}

/** 明细合计金额 */
export function sumPlanLines(lines: Pick<PurchasePlanLine, 'qty' | 'estPrice'>[]): number {
  return round2(lines.reduce((s, l) => s + lineAmount(l.qty, l.estPrice), 0));
}

/** 校验明细: 返回错误提示, 无错误返回 undefined */
export function validatePlanLines(lines: Partial<PurchasePlanLine>[]): string | undefined {
  if (lines.length === 0) return '请至少添加一条采购明细';
  for (let i = 0; i < lines.length; i++) {
    const l = lines[i];
    if (!l.itemId) return `第 ${i + 1} 行未选择材料`;
    if (!l.qty || l.qty <= 0) return `第 ${i + 1} 行数量必须大于 0`;
    if (l.estPrice === undefined || l.estPrice === null || l.estPrice < 0) return `第 ${i + 1} 行预估单价不能为空或负数`;
  }
  const ids = lines.map((l) => l.itemId);
  const dup = ids.find((id, i) => ids.indexOf(id) !== i);
  if (dup) return '存在重复的材料，请合并为一行';
  return undefined;
}
