import { ApiError } from '@/api/request';

/** 业务错误码 → 面向用户的友好提示(补充后端 message) */
export const BIZ_HINT: Record<number, string> = {
  3001: '该类目下还有子类目或材料, 请先移走后再删除',
  3002: '该材料仍有库存或业务记录, 不能删除(可改为停用)',
  4001: '库存不足: 请减少数量或切换批次, 标红的行需要调整',
  4002: '超出本月个人领用限额: 请减少数量, 或联系老师调整限额',
  4003: '所选批次已不可用(已耗尽/过期/报废), 请切换其他批次',
  4004: '归还数量超过可归还数量, 请核对',
  4005: '单据状态已变化, 请刷新后再操作',
  4006: '无法识别该二维码/条码, 可手动输入编码或搜索材料',
  4007: '盘点单状态不允许该操作(可能已完成或作废)',
};

/** 后端 ErrorCode 默认文案: 与之相同时不再重复附加 */
const DEFAULT_MSG: Record<number, string> = {
  3001: '该类目下存在子类目或材料, 无法删除',
  3002: '该材料仍有库存或业务记录, 无法删除',
  4001: '库存不足',
  4002: '超出个人月度领用限额',
  4003: '批次不可用(已耗尽/过期/报废)',
  4004: '归还数量超过可归还数量',
  4005: '单据状态不允许该操作',
  4006: '无法识别的二维码/条码',
  4007: '盘点单状态不允许该操作',
};

/** 是否为网络层失败(离线、超时), 可以暂存重试 */
export function isNetworkError(e: unknown): boolean {
  return e instanceof ApiError && (e.code === -1 || e.code === -2);
}

/** 组合友好提示: 优先使用错误码对应的提示, 附带后端原始信息 */
export function friendlyMessage(e: unknown): string {
  if (e instanceof ApiError) {
    const hint = BIZ_HINT[e.code];
    // 后端给出了更具体的信息(如具体材料名/可用数量)时附在提示后
    if (hint) return e.message && e.message !== DEFAULT_MSG[e.code] && !hint.includes(e.message) ? `${hint}（${e.message}）` : hint;
    return e.message;
  }
  return e instanceof Error ? e.message : '操作失败';
}
