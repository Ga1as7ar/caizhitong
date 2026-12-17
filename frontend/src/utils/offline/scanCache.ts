/**
 * 扫码解析离线兜底:
 *  1. 每次在线解析成功后, 把结果按 code 存入 IndexedDB(最多 300 条, LRU);
 *  2. /scan/resolve 网络失败时依次尝试: 本地解析缓存 → Workbox 运行时缓存(czt-api-readonly) → 交给页面提示手动选择。
 * 离线结果中的库存可能不是最新的, 页面需提示"离线数据, 以联网提交结果为准"。
 */
import { createStore, get, set } from 'idb-keyval';
import { api, ApiError } from '@/api/request';
import type { ApiResp } from '@/api/request';
import type { ScanResultVO } from '@/api/types';
import { isNetworkError } from '@/utils/bizError';

const store = typeof indexedDB !== 'undefined' ? createStore('czt-scan-cache', 'resolve') : undefined;
const KEY = 'map';
const MAX = 300;

type CacheMap = Record<string, { at: number; data: ScanResultVO }>;

/** 规范化扫码内容(去空白) */
export const normalizeCode = (raw: string) => raw.trim();

/** 由扫码结果推导出可能的别名 key: 原码 + CZT:I:/CZT:B: 形式, 便于离线时匹配 */
function aliasKeys(code: string, r: ScanResultVO): string[] {
  const keys = new Set<string>([code, `CZT:I:${r.item.code}`, r.item.code]);
  if (r.batch) {
    keys.add(`CZT:B:${r.batch.batchCode}`);
    keys.add(r.batch.batchCode);
    if (r.batch.barcode) keys.add(r.batch.barcode);
  }
  return [...keys];
}

async function readMap(): Promise<CacheMap> {
  if (!store) return {};
  try {
    return (await get<CacheMap>(KEY, store)) ?? {};
  } catch {
    return {};
  }
}

export async function putScanCache(code: string, r: ScanResultVO): Promise<void> {
  if (!store) return;
  try {
    const map = await readMap();
    const now = Date.now();
    aliasKeys(code, r).forEach((k) => {
      // 材料码只缓存 ITEM 形式, 避免批次扫描结果覆盖材料码的语义
      if (k.startsWith('CZT:I:') || k === r.item.code) map[k] = { at: now, data: { ...r, type: 'ITEM', batch: undefined } };
      else map[k] = { at: now, data: r };
    });
    const entries = Object.entries(map).sort((a, b) => b[1].at - a[1].at).slice(0, MAX);
    await set(KEY, Object.fromEntries(entries), store);
  } catch {
    /* 忽略缓存失败 */
  }
}

export async function getScanCache(code: string): Promise<ScanResultVO | undefined> {
  const map = await readMap();
  return map[code]?.data;
}

/** 读取 Workbox 运行时缓存(仅生产构建注册 SW 后有效) */
async function fromWorkbox(code: string): Promise<ScanResultVO | undefined> {
  if (typeof caches === 'undefined') return undefined;
  try {
    const cache = await caches.open('czt-api-readonly');
    // axios 不会对 ':' 等字符做百分号编码, 因此按解析后的 code 参数比较, 而不是比较 URL 字符串
    const keys = await cache.keys();
    const hit = keys.find((req) => {
      const u = new URL(req.url);
      return u.pathname === '/api/v1/scan/resolve' && u.searchParams.get('code') === code;
    });
    const resp = hit ? await cache.match(hit) : undefined;
    if (!resp) return undefined;
    const j = (await resp.json()) as ApiResp<ScanResultVO>;
    return j.code === 0 ? j.data : undefined;
  } catch {
    return undefined;
  }
}

export interface ResolveResult {
  data: ScanResultVO;
  /** 是否来自离线缓存 */
  offline: boolean;
}

/**
 * 解析扫码内容。业务失败(如 4006 无法识别)抛 ApiError;
 * 网络失败且无缓存时抛 ApiError(code=-1), 页面应引导手动选择材料。
 */
export async function resolveScan(raw: string): Promise<ResolveResult> {
  const code = normalizeCode(raw);
  try {
    const data = await api.get<ScanResultVO>('/scan/resolve', { code }, { silent: true });
    void putScanCache(code, data);
    return { data, offline: false };
  } catch (e) {
    if (isNetworkError(e)) {
      const cached = (await getScanCache(code)) ?? (await fromWorkbox(code));
      if (cached) return { data: cached, offline: true };
      throw new ApiError(-1, '当前离线且本机没有该材料的缓存, 请手动选择材料或联网后再扫');
    }
    throw e;
  }
}
