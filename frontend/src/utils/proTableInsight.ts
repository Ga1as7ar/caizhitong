import { api } from '@/api/request';
import type { PageResult } from '@/api/types';

/** ProTable request 回调传入的参数(current/pageSize + 查询表单字段) */
export interface ProTableParams {
  current?: number;
  pageSize?: number;
  [k: string]: unknown;
}

/**
 * 把 ProTable 参数转换为后端分页查询参数:
 *  - current/pageSize → page/size
 *  - 去掉空字符串/null/undefined
 *  - 数组(如日期范围)按 rangeKeys 拆分为 from/to
 */
export function toPageQuery(
  params: ProTableParams,
  opts?: { rangeKeys?: Record<string, [string, string]>; extra?: Record<string, unknown> },
): Record<string, unknown> {
  const { current, pageSize, ...rest } = params;
  const out: Record<string, unknown> = { page: current ?? 1, size: pageSize ?? 20 };
  Object.entries({ ...rest, ...(opts?.extra ?? {}) }).forEach(([k, v]) => {
    if (v === undefined || v === null || v === '') return;
    const range = opts?.rangeKeys?.[k];
    if (range && Array.isArray(v)) {
      if (v[0]) out[range[0]] = v[0];
      if (v[1]) out[range[1]] = v[1];
      return;
    }
    out[k] = v;
  });
  return out;
}

/** 生成 ProTable request 函数: GET path → PageResult<T> → { data, total, success } */
export function pageRequest<T>(
  path: string,
  opts?: { rangeKeys?: Record<string, [string, string]>; extra?: Record<string, unknown> },
) {
  return async (params: ProTableParams) => {
    const r = await api.get<PageResult<T>>(path, toPageQuery(params, opts));
    return { data: r.records ?? [], total: r.total ?? 0, success: true };
  };
}
