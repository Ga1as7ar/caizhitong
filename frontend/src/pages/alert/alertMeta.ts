import type { AlertStatus, AlertType } from '@/api/types';

export const ALERT_TYPE_LABEL: Record<AlertType, { text: string; color: string }> = {
  LOW_STOCK: { text: '低库存', color: 'orange' },
  EXPIRING: { text: '临期', color: 'gold' },
  EXPIRED: { text: '已过期', color: 'red' },
};

export const ALERT_STATUS_LABEL: Record<AlertStatus, { text: string; status: 'error' | 'warning' | 'success' }> = {
  OPEN: { text: '未处理', status: 'error' },
  ACKED: { text: '已确认', status: 'warning' },
  RESOLVED: { text: '已关闭', status: 'success' },
};
