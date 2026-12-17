import { useEffect, useSyncExternalStore } from 'react';
import { ApiError, request } from '@/api/request';
import { isNetworkError } from '@/utils/bizError';
import { uuid } from '@/utils/uuid';
import { enqueue, getSnapshot, startOfflineSync, subscribe, type OfflineKind, type OfflineTask } from './queue';

export type SubmitResult<T> = { queued: false; data: T } | { queued: true; task: OfflineTask };

/**
 * 带幂等键的提交: 在线直接提交; 离线或网络失败时自动入离线队列(沿用同一幂等键)。
 * 业务失败(4xxx 等)照常抛出 ApiError, 由页面处理。
 */
export async function submitWithOffline<T>(opts: {
  kind: OfflineKind;
  url: string;
  body: unknown;
  summary: string;
  idempotencyKey?: string;
}): Promise<SubmitResult<T>> {
  const key = opts.idempotencyKey ?? uuid();
  const toQueue = async (): Promise<SubmitResult<T>> => ({
    queued: true,
    task: await enqueue({ kind: opts.kind, url: opts.url, body: opts.body, summary: opts.summary, idempotencyKey: key }),
  });
  if (typeof navigator !== 'undefined' && navigator.onLine === false) return toQueue();
  const send = () =>
    request<T>({
      method: 'POST',
      url: opts.url,
      data: opts.body,
      headers: { 'Idempotency-Key': key },
      silent: true,
    });
  const busy = (e: unknown) => e instanceof ApiError && e.status === 503;
  try {
    try {
      return { queued: false, data: await send() };
    } catch (e) {
      // 服务端繁忙(503): 同一幂等键稍后自动重试一次, 不会重复扣库存
      if (!busy(e)) throw e;
      await new Promise((r) => setTimeout(r, 800 + Math.random() * 700));
      return { queued: false, data: await send() };
    }
  } catch (e) {
    // 网络失败或持续繁忙: 进入离线队列, 稍后由后台按同一幂等键重放
    if (isNetworkError(e) || busy(e)) return toQueue();
    throw e;
  }
}

/** 订阅离线队列状态, 并确保自动同步已启动 */
export function useOfflineQueue() {
  useEffect(() => {
    startOfflineSync();
  }, []);
  return useSyncExternalStore(subscribe, getSnapshot, getSnapshot);
}
