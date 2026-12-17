import { BATCH_STATUS_LABEL, DOC_STATUS_LABEL, TXN_LABEL } from '@/utils/format';

/** ProTable valueEnum 形式的枚举 */
export const TXN_ENUM = Object.fromEntries(Object.entries(TXN_LABEL).map(([k, v]) => [k, { text: v.text }]));
export const DOC_STATUS_ENUM = Object.fromEntries(
  Object.entries(DOC_STATUS_LABEL).map(([k, v]) => [k, { text: v.text, status: v.status === 'warning' ? 'Warning' : cap(v.status) }]),
);
export const BATCH_STATUS_ENUM = Object.fromEntries(
  Object.entries(BATCH_STATUS_LABEL).map(([k, v]) => [k, { text: v.text, status: cap(v.status) }]),
);
export const PROJECT_TYPE_ENUM = {
  TEACHING: { text: '教学课程' },
  RESEARCH: { text: '科研项目' },
  OTHER: { text: '其他' },
};
export const STOCKTAKE_STATUS_ENUM = {
  IN_PROGRESS: { text: '进行中', status: 'Processing' },
  COMPLETED: { text: '已完成', status: 'Success' },
  CANCELLED: { text: '已作废', status: 'Default' },
};

function cap(s: string) {
  return s.charAt(0).toUpperCase() + s.slice(1);
}
