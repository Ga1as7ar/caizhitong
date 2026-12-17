/** 领用购物车 —— 纯函数(扫码页与 PC 领用页共用, 有单测) */
import type { BatchVO, ItemVO, OutboundReq, ScanResultVO } from '@/api/types';

export interface CartLine {
  /** 行唯一键 */
  key: string;
  item: ItemVO;
  /** 可选批次(ACTIVE, FEFO 排序) */
  batches: BatchVO[];
  /** 选中的批次; undefined = 由后端 FEFO 自动分配 */
  batchId?: number;
  qty: number;
  /** 服务端返回的问题(库存不足等), 用于高亮 */
  problem?: string;
}

let seq = 0;
const nextKey = () => `L${Date.now().toString(36)}${(seq++).toString(36)}`;

/** 数量精度: 保留 3 位小数, 避免浮点累加误差 */
export const roundQty = (n: number) => Math.round(n * 1000) / 1000;

/** 某行当前可用库存: 选中批次取批次余量, 否则取材料总库存(FEFO 自动分配) */
export function availableQty(line: Pick<CartLine, 'item' | 'batches' | 'batchId'>): number {
  if (line.batchId !== undefined) {
    const b = line.batches.find((x) => x.id === line.batchId);
    return b ? b.quantity : 0;
  }
  if (line.batches.length > 0) return roundQty(line.batches.reduce((s, b) => s + b.quantity, 0));
  return line.item.totalStock;
}

/** 某行单价: 选中批次单价优先, 否则材料单价 */
export function linePrice(line: Pick<CartLine, 'item' | 'batches' | 'batchId'>): number {
  const b = line.batchId !== undefined ? line.batches.find((x) => x.id === line.batchId) : line.batches[0];
  return b?.unitPrice ?? line.item.unitPrice ?? 0;
}

export function lineAmount(line: CartLine): number {
  return Math.round(linePrice(line) * line.qty * 100) / 100;
}

/**
 * 加入扫码结果:
 * - 扫批次码 → 选中该批次;
 * - 扫材料码 → 默认 FEFO 第一个可用批次;
 * - 同材料同批次已在车中 → 数量 +1(不超过可用库存);
 * 返回新数组与受影响的行 key(用于滚动/闪烁提示)。
 */
export function addScanResult(lines: CartLine[], r: ScanResultVO): { lines: CartLine[]; key: string; merged: boolean } {
  const batches = mergeBatches(r.availableBatches ?? [], r.batch);
  const batchId = r.batch?.id ?? batches.find((b) => b.quantity > 0)?.id;
  const idx = lines.findIndex((l) => l.item.id === r.item.id && l.batchId === batchId);
  if (idx >= 0) {
    const old = lines[idx];
    const max = availableQty(old);
    const qty = roundQty(Math.min(old.qty + 1, max > 0 ? max : old.qty + 1));
    const next = [...lines];
    next[idx] = { ...old, qty, batches, problem: undefined };
    return { lines: next, key: old.key, merged: true };
  }
  const line: CartLine = { key: nextKey(), item: r.item, batches, batchId, qty: 1 };
  return { lines: [line, ...lines], key: line.key, merged: false };
}

/** 从材料(手动搜索选择)加入, 批次未知时由后端 FEFO 分配 */
export function addItem(lines: CartLine[], item: ItemVO, batches: BatchVO[] = []): { lines: CartLine[]; key: string; merged: boolean } {
  return addScanResult(lines, { type: 'ITEM', item, availableBatches: batches });
}

function mergeBatches(list: BatchVO[], extra?: BatchVO): BatchVO[] {
  if (!extra || list.some((b) => b.id === extra.id)) return list;
  return [extra, ...list];
}

export function updateLine(lines: CartLine[], key: string, patch: Partial<Pick<CartLine, 'qty' | 'batchId'>>): CartLine[] {
  return lines.map((l) => (l.key === key ? { ...l, ...patch, problem: undefined } : l));
}

export function removeLine(lines: CartLine[], key: string): CartLine[] {
  return lines.filter((l) => l.key !== key);
}

export interface CartTotals {
  count: number;
  totalQty: number;
  totalAmount: number;
}
export function cartTotals(lines: CartLine[]): CartTotals {
  return {
    count: lines.length,
    totalQty: roundQty(lines.reduce((s, l) => s + l.qty, 0)),
    totalAmount: Math.round(lines.reduce((s, l) => s + lineAmount(l), 0) * 100) / 100,
  };
}

/** 本地校验, 返回 key → 问题 */
export function validateCart(lines: CartLine[]): Record<string, string> {
  const errs: Record<string, string> = {};
  // 同一批次多行时合并校验
  const perBatch = new Map<number, number>();
  lines.forEach((l) => {
    if (l.batchId !== undefined) perBatch.set(l.batchId, roundQty((perBatch.get(l.batchId) ?? 0) + l.qty));
  });
  lines.forEach((l) => {
    if (!(l.qty > 0)) errs[l.key] = '数量必须大于 0';
    else {
      const avail = availableQty(l);
      const used = l.batchId !== undefined ? perBatch.get(l.batchId) ?? l.qty : l.qty;
      if (used > avail) errs[l.key] = `库存不足, 可用 ${avail} ${l.item.unit}`;
    }
  });
  return errs;
}

/** 把服务端 problems(按 itemId) 标到行上 */
export function applyProblems(lines: CartLine[], problems: { itemId: number; message: string }[]): CartLine[] {
  const m = new Map<number, string>();
  problems.forEach((p) => m.set(p.itemId, m.has(p.itemId) ? `${m.get(p.itemId)}; ${p.message}` : p.message));
  return lines.map((l) => ({ ...l, problem: m.get(l.item.id) }));
}

/** 从 4001 等错误消息中推测出问题材料(后端 message 一般包含材料名), 返回被标记的新数组 */
export function markByMessage(lines: CartLine[], msg: string, fallback: string): CartLine[] {
  const hit = lines.filter((l) => msg.includes(l.item.name) || msg.includes(l.item.code));
  if (hit.length === 0) return lines.map((l) => ({ ...l, problem: availableQty(l) < l.qty ? fallback : l.problem }));
  const keys = new Set(hit.map((h) => h.key));
  return lines.map((l) => (keys.has(l.key) ? { ...l, problem: fallback } : l));
}

export function toOutboundReq(
  lines: CartLine[],
  form: { projectNo: string; usage: string; courseCode?: string; remark?: string; source: 'MANUAL' | 'SCAN' },
): OutboundReq {
  return {
    projectNo: form.projectNo,
    usage: form.usage,
    courseCode: form.courseCode || undefined,
    remark: form.remark || undefined,
    source: form.source,
    lines: lines.map((l) => ({ itemId: l.item.id, batchId: l.batchId, qty: l.qty })),
  };
}

/** 离线队列摘要, 如 "无水乙醇 ×2 等 3 项 · P2026-01" */
export function cartSummary(lines: CartLine[], projectNo?: string): string {
  if (lines.length === 0) return '';
  const first = `${lines[0].item.name} ×${lines[0].qty}${lines[0].item.unit}`;
  const more = lines.length > 1 ? ` 等 ${lines.length} 项` : '';
  return `${first}${more}${projectNo ? ` · ${projectNo}` : ''}`;
}

// ---- 记住上次选择 ----
const LAST_PROJECT = 'czt-last-project';
const RECENT_USAGE = 'czt-recent-usage';
export const DEFAULT_USAGES = ['课程实验', '科研实验', '毕业设计', '仪器维护', '样品制备'];

export function loadLastProject(): string | undefined {
  try {
    return localStorage.getItem(LAST_PROJECT) ?? undefined;
  } catch {
    return undefined;
  }
}
export function saveLastProject(p?: string) {
  try {
    if (p) localStorage.setItem(LAST_PROJECT, p);
  } catch {
    /* ignore */
  }
}
export function loadUsages(): string[] {
  try {
    const recent = JSON.parse(localStorage.getItem(RECENT_USAGE) ?? '[]') as string[];
    return [...new Set([...recent, ...DEFAULT_USAGES])].slice(0, 8);
  } catch {
    return DEFAULT_USAGES;
  }
}
/** 上次使用的用途(提交页自动预填, 连续领用免重复输入) */
export function loadLastUsage(): string | undefined {
  try {
    return (JSON.parse(localStorage.getItem(RECENT_USAGE) ?? '[]') as string[])[0];
  } catch {
    return undefined;
  }
}
export function saveUsage(u: string) {
  try {
    const recent = JSON.parse(localStorage.getItem(RECENT_USAGE) ?? '[]') as string[];
    localStorage.setItem(RECENT_USAGE, JSON.stringify([u, ...recent.filter((x) => x !== u)].slice(0, 5)));
  } catch {
    /* ignore */
  }
}
