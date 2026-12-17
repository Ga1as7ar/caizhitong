import { describe, expect, it } from 'vitest';
import type { BatchVO, ItemVO, ScanResultVO } from '@/api/types';
import {
  addScanResult,
  applyProblems,
  availableQty,
  cartSummary,
  cartTotals,
  markByMessage,
  toOutboundReq,
  updateLine,
  validateCart,
} from './cart';

const item = (id = 1, extra: Partial<ItemVO> = {}): ItemVO => ({
  id,
  categoryId: 1,
  categoryName: '试剂',
  categoryPath: '化学试剂/有机溶剂',
  code: `M00000${id}`,
  name: `材料${id}`,
  unit: '瓶',
  unitPrice: 10,
  totalStock: 8,
  lowStock: false,
  hazardous: false,
  enabled: true,
  createdAt: '',
  updatedAt: '',
  ...extra,
});
const batch = (id: number, qty: number, price = 12, itemId = 1): BatchVO => ({
  id,
  itemId,
  itemCode: 'M000001',
  itemName: '材料1',
  unit: '瓶',
  batchCode: `B${id}`,
  barcode: '',
  quantity: qty,
  initialQuantity: qty,
  unitPrice: price,
  status: 'ACTIVE',
  createdAt: '',
});
const scanItem = (batches: BatchVO[], it = item()): ScanResultVO => ({ type: 'ITEM', item: it, availableBatches: batches });

describe('addScanResult', () => {
  it('扫材料码默认选中 FEFO 第一个有余量的批次', () => {
    const { lines, merged } = addScanResult([], scanItem([batch(1, 0), batch(2, 5), batch(3, 3)]));
    expect(merged).toBe(false);
    expect(lines).toHaveLength(1);
    expect(lines[0].batchId).toBe(2);
    expect(lines[0].qty).toBe(1);
  });

  it('扫批次码选中该批次', () => {
    const b = batch(3, 3);
    const { lines } = addScanResult([], { type: 'BATCH', item: item(), batch: b, availableBatches: [batch(2, 5), b] });
    expect(lines[0].batchId).toBe(3);
  });

  it('同材料同批次重复扫码: 数量 +1 且不超过可用库存', () => {
    let r = addScanResult([], scanItem([batch(1, 2)]));
    r = addScanResult(r.lines, scanItem([batch(1, 2)]));
    expect(r.merged).toBe(true);
    expect(r.lines).toHaveLength(1);
    expect(r.lines[0].qty).toBe(2);
    r = addScanResult(r.lines, scanItem([batch(1, 2)]));
    expect(r.lines[0].qty).toBe(2); // 达到上限
  });

  it('不同材料新增一行并置顶', () => {
    let r = addScanResult([], scanItem([batch(1, 2)]));
    r = addScanResult(r.lines, scanItem([batch(9, 4, 5, 2)], item(2)));
    expect(r.lines.map((l) => l.item.id)).toEqual([2, 1]);
  });
});

describe('计算', () => {
  it('availableQty: 选中批次取批次余量; 自动分配取所有批次之和; 无批次取总库存', () => {
    const { lines } = addScanResult([], scanItem([batch(1, 2), batch(2, 3)]));
    expect(availableQty(lines[0])).toBe(2);
    expect(availableQty({ ...lines[0], batchId: undefined })).toBe(5);
    expect(availableQty({ ...lines[0], batches: [], batchId: undefined })).toBe(8);
  });

  it('cartTotals 使用批次单价, 金额保留两位小数', () => {
    let r = addScanResult([], scanItem([batch(1, 10, 1.1)]));
    const l = updateLine(r.lines, r.lines[0].key, { qty: 3 });
    r = addScanResult(l, scanItem([], item(2, { unitPrice: 0.335 })));
    const t = cartTotals(r.lines);
    expect(t.count).toBe(2);
    expect(t.totalQty).toBe(4);
    expect(t.totalAmount).toBe(3.64); // 3.3 + 0.34
  });

  it('validateCart: 数量≤0 或超过库存报错, 同批次多行合并校验', () => {
    const r = addScanResult([], scanItem([batch(1, 2)]));
    expect(validateCart(r.lines)).toEqual({});
    const over = updateLine(r.lines, r.lines[0].key, { qty: 3 });
    expect(validateCart(over)[r.lines[0].key]).toContain('库存不足');
    const zero = updateLine(r.lines, r.lines[0].key, { qty: 0 });
    expect(validateCart(zero)[r.lines[0].key]).toContain('大于 0');
  });

  it('applyProblems / markByMessage 高亮问题行', () => {
    let r = addScanResult([], scanItem([batch(1, 2)]));
    r = addScanResult(r.lines, scanItem([], item(2)));
    const p = applyProblems(r.lines, [{ itemId: 2, message: '库存不足' }]);
    expect(p.find((l) => l.item.id === 2)?.problem).toBe('库存不足');
    expect(p.find((l) => l.item.id === 1)?.problem).toBeUndefined();
    const m = markByMessage(r.lines, '材料1 库存不足', 'X');
    expect(m.find((l) => l.item.id === 1)?.problem).toBe('X');
    expect(m.find((l) => l.item.id === 2)?.problem).toBeUndefined();
  });

  it('toOutboundReq / cartSummary', () => {
    let r = addScanResult([], scanItem([batch(1, 2)]));
    r = addScanResult(r.lines, scanItem([], item(2)));
    const req = toOutboundReq(r.lines, { projectNo: 'P1', usage: '课程实验', courseCode: '', source: 'SCAN' });
    expect(req).toEqual({
      projectNo: 'P1',
      usage: '课程实验',
      courseCode: undefined,
      remark: undefined,
      source: 'SCAN',
      lines: [
        { itemId: 2, batchId: undefined, qty: 1 },
        { itemId: 1, batchId: 1, qty: 1 },
      ],
    });
    expect(cartSummary(r.lines, 'P1')).toBe('材料2 ×1瓶 等 2 项 · P1');
  });
});
