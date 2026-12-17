import { describe, expect, it } from 'vitest';
import { batchQrContent, chunkPages, expandCopies, layoutSpec } from './labelLogic';
import { fmtSize } from '@/pages/backup/backupLogic';
import { toPageQuery } from '@/utils/proTableInsight';

describe('标签', () => {
  it('二维码内容符合契约', () => expect(batchQrContent('B261110-00001')).toBe('CZT:B:B261110-00001'));
  it('A4_3x8 每页 24 枚', () => {
    const s = layoutSpec('A4_3x8');
    expect(s.cols * s.rows).toBe(24);
  });
  it('分页', () => {
    expect(chunkPages([1, 2, 3, 4, 5], 2)).toEqual([[1, 2], [3, 4], [5]]);
    expect(chunkPages([], 24)).toEqual([]);
  });
  it('按份数展开', () => {
    const r = expandCopies([{ id: 1 }, { id: 2 }], { 1: 3 });
    expect(r.map((b) => b.id)).toEqual([1, 1, 1, 2]);
  });
});

describe('工具函数', () => {
  it('fmtSize', () => {
    expect(fmtSize(undefined)).toBe('-');
    expect(fmtSize(512)).toBe('512 B');
    expect(fmtSize(1536)).toBe('1.5 KB');
    expect(fmtSize(5 * 1024 * 1024)).toBe('5.0 MB');
  });
  it('toPageQuery 转换分页并清理空值/拆分范围', () => {
    expect(
      toPageQuery(
        { current: 2, pageSize: 50, status: 'OPEN', keyword: '', x: null, range: ['2026-11-01', '2026-11-10'] },
        { rangeKeys: { range: ['from', 'to'] }, extra: { status2: 'ACTIVE' } },
      ),
    ).toEqual({ page: 2, size: 50, status: 'OPEN', from: '2026-11-01', to: '2026-11-10', status2: 'ACTIVE' });
  });
});
