/**
 * 离线领用/归还队列(IndexedDB 持久化, idb-keyval)。
 *
 * - enqueue(): 离线或网络失败时把请求(含固定 Idempotency-Key)入队;
 * - replayQueue(): 顺序重放, 规则见 core.ts;
 * - startOfflineSync(): 应用启动 + `online` 事件 + 定时(60s) 自动重放;
 * - subscribe()/getSnapshot(): 供 UI 显示"待同步"徽标与列表。
 */
import { createStore, get, set } from 'idb-keyval';
import { ApiError, request } from '@/api/request';
import { useAuthStore } from '@/stores/auth';
import { uuid } from '@/utils/uuid';
import {
  isRetryable,
  mergeAfterReplay,
  replayTasks,
  type FailedTask,
  type OfflineKind,
  type OfflineTask,
  type ReplayReport,
  type SendOutcome,
} from './core';

export type { OfflineTask, FailedTask, OfflineKind } from './core';

const store = typeof indexedDB !== 'undefined' ? createStore('czt-offline', 'queue') : undefined;
const KEY_PENDING = 'pending';
const KEY_FAILED = 'failed';
const MAX_FAILED = 50;

export interface QueueSnapshot {
  pending: OfflineTask[];
  failed: FailedTask[];
  syncing: boolean;
}

let snapshot: QueueSnapshot = { pending: [], failed: [], syncing: false };
const listeners = new Set<() => void>();
let loaded = false;

function emit(patch: Partial<QueueSnapshot>) {
  snapshot = { ...snapshot, ...patch };
  listeners.forEach((l) => l());
}

export function subscribe(l: () => void): () => void {
  listeners.add(l);
  return () => listeners.delete(l);
}
export function getSnapshot(): QueueSnapshot {
  return snapshot;
}

// 内存回退(浏览器禁用 IndexedDB 时, 如部分隐私模式)
const mem = new Map<string, unknown>();
async function read<T>(key: string): Promise<T | undefined> {
  if (!store) return mem.get(key) as T | undefined;
  try {
    return await get<T>(key, store);
  } catch {
    return mem.get(key) as T | undefined;
  }
}
async function write(key: string, v: unknown): Promise<void> {
  mem.set(key, v);
  if (!store) return;
  try {
    await set(key, v, store);
  } catch {
    /* 写入失败时保留内存副本 */
  }
}

/** 串行化所有读写, 避免并发入队/重放互相覆盖 */
let chain: Promise<unknown> = Promise.resolve();
function serial<T>(fn: () => Promise<T>): Promise<T> {
  const p = chain.then(fn, fn);
  chain = p.catch(() => undefined);
  return p;
}

export async function loadQueue(): Promise<QueueSnapshot> {
  return serial(async () => {
    const pending = (await read<OfflineTask[]>(KEY_PENDING)) ?? [];
    const failed = (await read<FailedTask[]>(KEY_FAILED)) ?? [];
    loaded = true;
    emit({ pending, failed });
    return snapshot;
  });
}

export interface EnqueueInput {
  kind: OfflineKind;
  url: string;
  body: unknown;
  summary: string;
  /** 已生成的幂等键(在线提交失败转离线时必须沿用同一个) */
  idempotencyKey?: string;
}

export async function enqueue(input: EnqueueInput): Promise<OfflineTask> {
  const key = input.idempotencyKey ?? uuid();
  const task: OfflineTask = {
    id: key,
    kind: input.kind,
    url: input.url,
    body: input.body,
    idempotencyKey: key,
    summary: input.summary,
    userId: useAuthStore.getState().user?.id,
    createdAt: new Date().toISOString(),
    attempts: 0,
  };
  await serial(async () => {
    const pending = (await read<OfflineTask[]>(KEY_PENDING)) ?? [];
    if (!pending.some((t) => t.id === task.id)) pending.push(task);
    await write(KEY_PENDING, pending);
    emit({ pending });
  });
  return task;
}

export async function removePending(id: string): Promise<void> {
  await serial(async () => {
    const pending = ((await read<OfflineTask[]>(KEY_PENDING)) ?? []).filter((t) => t.id !== id);
    await write(KEY_PENDING, pending);
    emit({ pending });
  });
}

export async function clearFailed(id?: string): Promise<void> {
  await serial(async () => {
    const failed = id ? ((await read<FailedTask[]>(KEY_FAILED)) ?? []).filter((t) => t.id !== id) : [];
    await write(KEY_FAILED, failed);
    emit({ failed });
  });
}

/** 把失败任务重新放回队列(例如用户确认库存已补充后重试) */
export async function retryFailed(id: string): Promise<void> {
  await serial(async () => {
    const failed = (await read<FailedTask[]>(KEY_FAILED)) ?? [];
    const f = failed.find((t) => t.id === id);
    if (!f) return;
    const { failedAt: _a, errorCode: _b, errorMessage: _c, ...task } = f;
    void _a;
    void _b;
    void _c;
    // 业务失败的单据后端未落库, 用新的幂等键重新提交
    const key = uuid();
    const pending = (await read<OfflineTask[]>(KEY_PENDING)) ?? [];
    pending.push({ ...task, id: key, idempotencyKey: key, attempts: 0, lastError: undefined });
    const rest = failed.filter((t) => t.id !== id);
    await write(KEY_PENDING, pending);
    await write(KEY_FAILED, rest);
    emit({ pending, failed: rest });
  });
}

/** 实际发送一条任务, 并把异常归类为 成功 / 可重试 / 业务失败 */
export async function sendTask<R = unknown>(t: OfflineTask): Promise<SendOutcome<R>> {
  try {
    const result = await request<R>({
      method: 'POST',
      url: t.url,
      data: t.body,
      headers: { 'Idempotency-Key': t.idempotencyKey },
      silent: true,
    });
    return { ok: true, result };
  } catch (e) {
    if (e instanceof ApiError) {
      if (isRetryable(e.code, e.status)) return { ok: false, retryable: true, message: e.message };
      return { ok: false, retryable: false, code: e.code, message: e.message };
    }
    return { ok: false, retryable: true, message: String(e) };
  }
}

let replaying: Promise<ReplayReport> | null = null;
const replayListeners = new Set<(r: ReplayReport) => void>();

/** 订阅每次重放的结果(用于弹出"已自动提交 N 条"提示) */
export function onReplayed(l: (r: ReplayReport) => void): () => void {
  replayListeners.add(l);
  return () => replayListeners.delete(l);
}

/** 顺序重放当前用户的待提交任务; 同一时刻只有一个重放在进行 */
export function replayQueue(): Promise<ReplayReport> {
  replaying ??= (async () => {
    const empty: ReplayReport = { remaining: [], succeeded: [], failed: [], interrupted: false };
    const { accessToken, user } = useAuthStore.getState();
    if (!accessToken || !user || user.role === 'GUEST') return empty;
    if (typeof navigator !== 'undefined' && navigator.onLine === false) return empty;
    if (!loaded) await loadQueue();
    const mine = snapshot.pending.filter((t) => t.userId === undefined || t.userId === user.id);
    if (mine.length === 0) return empty;
    emit({ syncing: true });
    try {
      const report = await replayTasks(mine, (t) => sendTask(t));
      await serial(async () => {
        const latest = (await read<OfflineTask[]>(KEY_PENDING)) ?? [];
        const pending = mergeAfterReplay(latest, report);
        const failed = [...report.failed, ...((await read<FailedTask[]>(KEY_FAILED)) ?? [])].slice(0, MAX_FAILED);
        await write(KEY_PENDING, pending);
        await write(KEY_FAILED, failed);
        emit({ pending, failed });
      });
      replayListeners.forEach((l) => l(report));
      return report;
    } finally {
      emit({ syncing: false });
    }
  })().finally(() => {
    replaying = null;
  });
  return replaying;
}

let started = false;
/** 启动自动同步(幂等): 启动时、恢复联网时、每 60 秒尝试一次 */
export function startOfflineSync(): void {
  if (started || typeof window === 'undefined') return;
  started = true;
  const kick = () => {
    replayQueue().catch(() => undefined);
  };
  loadQueue()
    .then(kick)
    .catch(() => undefined);
  window.addEventListener('online', kick);
  setInterval(() => {
    if (snapshot.pending.length > 0) kick();
  }, 60000);
  // 登录后立即尝试一次
  useAuthStore.subscribe((s, prev) => {
    if (s.accessToken && !prev.accessToken) kick();
  });
}
