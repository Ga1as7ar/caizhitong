export type LabelLayout = 'A4_3x8' | 'A4_2x5' | 'THERMAL_50x30';

export interface LayoutSpec {
  value: LabelLayout;
  title: string;
  desc: string;
  cols: number;
  rows: number;
  /** 单枚标签尺寸(mm) */
  width: number;
  height: number;
  /** 纸张尺寸(mm) */
  pageWidth: number;
  pageHeight: number;
}

export const LABEL_LAYOUTS: LayoutSpec[] = [
  {
    value: 'A4_3x8',
    title: 'A4 3×8（默认）',
    desc: '每页 24 枚，70×37mm，适合常规试剂瓶/耗材盒',
    cols: 3, rows: 8, width: 70, height: 37, pageWidth: 210, pageHeight: 297,
  },
  {
    value: 'A4_2x5',
    title: 'A4 2×5 大标签',
    desc: '每页 10 枚，105×59mm，适合大包装/气瓶/货架',
    cols: 2, rows: 5, width: 105, height: 59.4, pageWidth: 210, pageHeight: 297,
  },
  {
    value: 'THERMAL_50x30',
    title: '热敏 50×30',
    desc: '热敏标签打印机单列，每页 1 枚',
    cols: 1, rows: 1, width: 50, height: 30, pageWidth: 50, pageHeight: 30,
  },
];

export function layoutSpec(layout: LabelLayout): LayoutSpec {
  return LABEL_LAYOUTS.find((l) => l.value === layout) ?? LABEL_LAYOUTS[0];
}

/** 批次标签二维码内容(契约: CZT:B:<batchCode>) */
export const batchQrContent = (batchCode: string) => `CZT:B:${batchCode}`;

/** 按每页枚数分页 */
export function chunkPages<T>(list: T[], perPage: number): T[][] {
  if (perPage <= 0) return [list];
  const pages: T[][] = [];
  for (let i = 0; i < list.length; i += perPage) pages.push(list.slice(i, i + perPage));
  return pages;
}

/** 每批次打印份数展开(如一个批次多瓶需多张标签) */
export function expandCopies<T extends { id: number }>(list: T[], copies: Record<number, number>): T[] {
  return list.flatMap((b) => Array.from({ length: Math.max(1, copies[b.id] ?? 1) }, () => b));
}
