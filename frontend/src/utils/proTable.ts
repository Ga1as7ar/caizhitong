import dayjs from 'dayjs';
import { api } from '@/api/request';
import type { PageResult } from '@/api/types';

/** ProTable request 返回结构 */
export interface ProTableResult<T> {
  data: T[];
  total: number;
  success: boolean;
}

type Params = Record<string, unknown> & { current?: number; pageSize?: number; keyword?: string };

/** 去掉 undefined / null / 空字符串 / 空数组 的查询参数 */
export function cleanParams(p: Record<string, unknown>): Record<string, unknown> {
  const out: Record<string, unknown> = {};
  Object.entries(p).forEach(([k, v]) => {
    if (v === undefined || v === null || v === '') return;
    if (Array.isArray(v) && v.length === 0) return;
    out[k] = v;
  });
  return out;
}

export interface ToProTableOpts {
  /** 对查询参数做二次转换(如时间范围拆分为 from/to) */
  transform?: (params: Record<string, unknown>) => Record<string, unknown>;
  /** 固定附加参数 */
  extra?: Record<string, unknown>;
  /** 失败时不 toast */
  silent?: boolean;
}

/**
 * 通用 ProTable 服务端分页适配器: ProTable 的 current/pageSize → 后端 page/size,
 * 后端 PageResult{records,total} → {data,total,success}。
 *
 * 用法: <ProTable request={toProTableRequest<ItemVO>('/items')} />
 */
export function toProTableRequest<T>(url: string, opts: ToProTableOpts = {}) {
  return async (params: Params): Promise<ProTableResult<T>> => {
    const { current, pageSize, ...rest } = params;
    let q: Record<string, unknown> = { ...rest, ...opts.extra };
    if (opts.transform) q = opts.transform(q);
    try {
      const r = await api.get<PageResult<T>>(url, cleanParams({ ...q, page: current ?? 1, size: pageSize ?? 20 }), {
        silent: opts.silent,
      });
      return { data: r.records ?? [], total: r.total ?? 0, success: true };
    } catch {
      return { data: [], total: 0, success: false };
    }
  };
}

/** 非分页数组接口的 ProTable 适配(如 /semesters) */
export function toProTableListRequest<T>(url: string, params?: Record<string, unknown>) {
  return async (): Promise<ProTableResult<T>> => {
    try {
      const list = await api.get<T[]>(url, params);
      return { data: list ?? [], total: list?.length ?? 0, success: true };
    } catch {
      return { data: [], total: 0, success: false };
    }
  };
}

const DATE_ONLY = /^\d{4}-\d{2}-\d{2}$/;

/**
 * 把 ProTable dateRange/dateTimeRange 字段拆成 from/to, 输出 ISO-8601 带时区(契约要求);
 * 纯日期时 from 取当天 00:00, to 取当天 23:59:59。
 */
export function splitRange(
  q: Record<string, unknown>,
  field: string,
  fromKey = 'from',
  toKey = 'to',
): Record<string, unknown> {
  const v = q[field];
  const { [field]: _omit, ...rest } = q;
  void _omit;
  if (Array.isArray(v) && v.length === 2 && v[0] && v[1]) {
    const f = String(v[0]);
    const t = String(v[1]);
    const from = DATE_ONLY.test(f) ? dayjs(f).startOf('day') : dayjs(f);
    const to = DATE_ONLY.test(t) ? dayjs(t).endOf('day') : dayjs(t);
    return { ...rest, [fromKey]: from.format(), [toKey]: to.format() };
  }
  return rest;
}
