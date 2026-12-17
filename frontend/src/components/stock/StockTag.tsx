import { Tag } from 'antd';
import dayjs from 'dayjs';
import type { ItemVO } from '@/api/types';
import { fmtQty } from '@/utils/format';

/** 临期预警天数(与后端 stock.expire.warn.days 默认值一致) */
export const EXPIRE_WARN_DAYS = 30;

export function expireInfo(expireDate?: string): { days?: number; color?: string; text: string } {
  if (!expireDate) return { text: '-' };
  const days = dayjs(expireDate).diff(dayjs().startOf('day'), 'day');
  if (days < 0) return { days, color: 'red', text: `已过期 ${-days} 天` };
  if (days <= EXPIRE_WARN_DAYS) return { days, color: 'orange', text: `${days} 天后到期` };
  return { days, text: expireDate };
}

/** 有效期标签: 过期红色、临期橙色、正常显示日期 */
export function ExpireTag({ date }: { date?: string }) {
  const e = expireInfo(date);
  return e.color ? <Tag color={e.color}>{e.text}</Tag> : <>{e.text}</>;
}

/** 库存数颜色: 0=红, 低于安全库存=橙, 正常=绿 */
export default function StockTag({ item }: { item: Pick<ItemVO, 'totalStock' | 'lowStock' | 'unit'> }) {
  const color = item.totalStock <= 0 ? 'red' : item.lowStock ? 'orange' : 'green';
  return <Tag color={color}>{fmtQty(item.totalStock, item.unit)}</Tag>;
}
