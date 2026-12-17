import dayjs from 'dayjs';

export const fmtTime = (v?: string) => (v ? dayjs(v).format('YYYY-MM-DD HH:mm') : '-');
export const fmtDate = (v?: string) => (v ? dayjs(v).format('YYYY-MM-DD') : '-');
export const fmtMoney = (v?: number | null) =>
  v === undefined || v === null ? '-' : `¥${Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
export const fmtQty = (v?: number | null, unit?: string) =>
  v === undefined || v === null ? '-' : `${Number(v).toLocaleString('zh-CN', { maximumFractionDigits: 3 })}${unit ? ` ${unit}` : ''}`;

export const ROLE_LABEL: Record<string, string> = {
  GUEST: '游客', STUDENT: '学生', LAB_ADMIN: '实验员', TEACHER: '教师/PI', PURCHASER: '采购员', ADMIN: '系统管理员',
};
export const TXN_LABEL: Record<string, { text: string; color: string }> = {
  IN: { text: '入库', color: 'green' },
  OUT: { text: '领用', color: 'blue' },
  RETURN: { text: '归还', color: 'cyan' },
  SCRAP: { text: '报废', color: 'red' },
  ADJUST: { text: '盘点调整', color: 'orange' },
};
export const DOC_STATUS_LABEL: Record<string, { text: string; status: 'success' | 'processing' | 'error' | 'default' | 'warning' }> = {
  PENDING_APPROVAL: { text: '待审批', status: 'processing' },
  COMPLETED: { text: '已完成', status: 'success' },
  REJECTED: { text: '已驳回', status: 'error' },
  CANCELLED: { text: '已撤回', status: 'default' },
};
export const BATCH_STATUS_LABEL: Record<string, { text: string; status: 'success' | 'processing' | 'error' | 'default' | 'warning' }> = {
  ACTIVE: { text: '在库', status: 'success' },
  DEPLETED: { text: '已耗尽', status: 'default' },
  EXPIRED: { text: '已过期', status: 'warning' },
  SCRAPPED: { text: '已报废', status: 'error' },
};
