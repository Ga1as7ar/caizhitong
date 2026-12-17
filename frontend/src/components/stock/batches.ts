import { api } from '@/api/request';
import type { BatchVO, ItemDetailVO, ScanResultVO } from '@/api/types';

/** FEFO 排序: 有效期早的在前, 无有效期的排最后, 同有效期按入库时间 */
export function sortFefo(list: BatchVO[]): BatchVO[] {
  return [...list].sort((a, b) => {
    const ea = a.expireDate ?? '9999-12-31';
    const eb = b.expireDate ?? '9999-12-31';
    if (ea !== eb) return ea < eb ? -1 : 1;
    return a.createdAt < b.createdAt ? -1 : a.createdAt > b.createdAt ? 1 : 0;
  });
}

/** 手动选择材料时, 拉取材料详情并构造与扫码一致的结果(只保留 ACTIVE 且有余量的批次) */
export async function itemToScanResult(itemId: number): Promise<ScanResultVO> {
  const d = await api.get<ItemDetailVO>(`/items/${itemId}`);
  const { batches, ...item } = d;
  return {
    type: 'ITEM',
    item,
    availableBatches: sortFefo((batches ?? []).filter((b) => b.status === 'ACTIVE' && b.quantity > 0)),
  };
}
