/**
 * 离线提交队列 —— 纯逻辑部分(无 IndexedDB / 网络依赖, 便于单测)。
 *
 * 重放规则:
 *  1. 按入队顺序逐条提交(保证先领后还的业务顺序);
 *  2. 成功 → 出队;
 *  3. 业务失败(后端返回明确的业务错误码, 如 4001 库存不足 / 4002 超限额 / 1001 参数错误)→ 出队并移入"失败列表"供用户查看;
 *  4. 可重试失败(网络不可用/超时/5xx/401 登录过期/429 限流)→ 保留在队列中, 并**停止本轮重放**(后续任务保持顺序, 下次再试)。
 *  每个任务带固定 Idempotency-Key, 即使"请求已到达后端但响应丢失"后重放, 后端也只会生成一张单据。
 */

export type OfflineKind = 'OUTBOUND' | 'RETURN';

export interface OfflineTask {
  /** 本地唯一 id(同时作为 Idempotency-Key) */
  id: string;
  kind: OfflineKind;
  /** 相对 /api/v1 的路径, 如 /stock/outbound */
  url: string;
  body: unknown;
  idempotencyKey: string;
  /** 给用户看的摘要, 如 "无水乙醇 ×2 等 3 项 · 项目 P2026-01" */
  summary: string;
  /** 入队时的登录用户, 只用该用户的身份重放, 防止换号后替别人提交 */
  userId?: number;
  createdAt: string;
  attempts: number;
  lastError?: string;
  lastTriedAt?: string;
}

export interface FailedTask extends OfflineTask {
  failedAt: string;
  errorCode: number;
  errorMessage: string;
}

/** 发送结果: 由调用方把具体异常归类 */
export type SendOutcome<R = unknown> =
  | { ok: true; result: R }
  | { ok: false; retryable: true; message: string }
  | { ok: false; retryable: false; code: number; message: string };

export interface ReplayReport<R = unknown> {
  /** 仍在队列中的任务(含本次可重试失败的那条与未轮到的任务), 顺序保持 */
  remaining: OfflineTask[];
  succeeded: { task: OfflineTask; result: R }[];
  failed: FailedTask[];
  /** 是否因可重试错误中断 */
  interrupted: boolean;
}

/**
 * 判断错误是否可重试。
 * code: ApiError.code(-1 网络、-2 超时、-3 其他客户端错误; ≥1000 为后端业务码)
 * status: HTTP 状态码
 */
export function isRetryable(code: number, status?: number): boolean {
  if (code === -1 || code === -2) return true; // 网络/超时
  if (status === 401 || code === 2001) return true; // 登录过期: 重新登录后再提交
  if (status === 429 || code === 1029) return true; // 限流
  if (status !== undefined && status >= 500) return true; // 服务端异常
  if (code === 1500) return true;
  if (code === -3 && status === undefined) return true; // 无响应的未知错误, 保守起见保留
  return false;
}

/** 顺序重放 */
export async function replayTasks<R>(
  tasks: OfflineTask[],
  send: (t: OfflineTask) => Promise<SendOutcome<R>>,
  now: () => string = () => new Date().toISOString(),
): Promise<ReplayReport<R>> {
  const report: ReplayReport<R> = { remaining: [], succeeded: [], failed: [], interrupted: false };
  for (let i = 0; i < tasks.length; i++) {
    const t = tasks[i];
    const tried: OfflineTask = { ...t, attempts: t.attempts + 1, lastTriedAt: now() };
    let outcome: SendOutcome<R>;
    try {
      outcome = await send(tried);
    } catch (e) {
      outcome = { ok: false, retryable: true, message: e instanceof Error ? e.message : String(e) };
    }
    if (outcome.ok) {
      report.succeeded.push({ task: tried, result: outcome.result });
    } else if (outcome.retryable) {
      report.remaining.push({ ...tried, lastError: outcome.message }, ...tasks.slice(i + 1));
      report.interrupted = true;
      break;
    } else {
      report.failed.push({
        ...tried,
        lastError: outcome.message,
        failedAt: now(),
        errorCode: outcome.code,
        errorMessage: outcome.message,
      });
    }
  }
  return report;
}

/** 合并重放结果到最新队列: 重放期间可能有新任务入队, 只移除本轮处理过(成功/失败)的任务, 并更新被重试任务的状态 */
export function mergeAfterReplay(latest: OfflineTask[], report: ReplayReport): OfflineTask[] {
  const done = new Set([...report.succeeded.map((s) => s.task.id), ...report.failed.map((f) => f.id)]);
  const updated = new Map(report.remaining.map((r) => [r.id, r]));
  return latest.filter((t) => !done.has(t.id)).map((t) => updated.get(t.id) ?? t);
}
