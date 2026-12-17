import { describe, expect, it, vi } from 'vitest';
import { isRetryable, mergeAfterReplay, replayTasks, type OfflineTask, type SendOutcome } from './core';

const task = (id: string): OfflineTask => ({
  id,
  kind: 'OUTBOUND',
  url: '/stock/outbound',
  body: { id },
  idempotencyKey: id,
  summary: id,
  createdAt: '2026-11-10T00:00:00Z',
  attempts: 0,
});

describe('isRetryable', () => {
  it('网络/超时/5xx/401/429 可重试', () => {
    expect(isRetryable(-1)).toBe(true);
    expect(isRetryable(-2)).toBe(true);
    expect(isRetryable(1500, 500)).toBe(true);
    expect(isRetryable(2001, 401)).toBe(true);
    expect(isRetryable(1029, 429)).toBe(true);
  });
  it('业务错误(4xxx/1001)不可重试', () => {
    expect(isRetryable(4001, 409)).toBe(false);
    expect(isRetryable(4002, 409)).toBe(false);
    expect(isRetryable(1001, 400)).toBe(false);
    expect(isRetryable(2004, 403)).toBe(false);
  });
});

describe('replayTasks', () => {
  it('全部成功: 按顺序提交并全部出队', async () => {
    const order: string[] = [];
    const r = await replayTasks([task('a'), task('b'), task('c')], async (t) => {
      order.push(t.id);
      return { ok: true, result: t.id };
    });
    expect(order).toEqual(['a', 'b', 'c']);
    expect(r.succeeded.map((s) => s.task.id)).toEqual(['a', 'b', 'c']);
    expect(r.remaining).toEqual([]);
    expect(r.interrupted).toBe(false);
  });

  it('业务失败: 出队并记录失败原因, 继续后续任务', async () => {
    const r = await replayTasks([task('a'), task('b'), task('c')], async (t): Promise<SendOutcome> =>
      t.id === 'b' ? { ok: false, retryable: false, code: 4001, message: '库存不足' } : { ok: true, result: null },
    );
    expect(r.succeeded.map((s) => s.task.id)).toEqual(['a', 'c']);
    expect(r.failed).toHaveLength(1);
    expect(r.failed[0]).toMatchObject({ id: 'b', errorCode: 4001, errorMessage: '库存不足', attempts: 1 });
    expect(r.remaining).toEqual([]);
  });

  it('网络失败: 保留该任务及其后所有任务(保持顺序), 中断本轮', async () => {
    const send = vi.fn(async (t: OfflineTask): Promise<SendOutcome> =>
      t.id === 'b' ? { ok: false, retryable: true, message: '网络不可用' } : { ok: true, result: null },
    );
    const r = await replayTasks([task('a'), task('b'), task('c')], send);
    expect(send).toHaveBeenCalledTimes(2); // c 未尝试
    expect(r.succeeded.map((s) => s.task.id)).toEqual(['a']);
    expect(r.remaining.map((t) => t.id)).toEqual(['b', 'c']);
    expect(r.remaining[0]).toMatchObject({ attempts: 1, lastError: '网络不可用' });
    expect(r.remaining[1].attempts).toBe(0);
    expect(r.interrupted).toBe(true);
  });

  it('send 抛出异常视为可重试', async () => {
    const r = await replayTasks([task('a')], async () => {
      throw new Error('boom');
    });
    expect(r.remaining.map((t) => t.id)).toEqual(['a']);
    expect(r.failed).toEqual([]);
  });

  it('幂等键在重放中保持不变', async () => {
    const keys: string[] = [];
    await replayTasks([task('k1')], async (t) => {
      keys.push(t.idempotencyKey);
      return { ok: false, retryable: true, message: 'x' };
    });
    const r2 = await replayTasks([{ ...task('k1'), attempts: 1 }], async (t) => {
      keys.push(t.idempotencyKey);
      return { ok: true, result: 1 };
    });
    expect(keys).toEqual(['k1', 'k1']);
    expect(r2.succeeded[0].task.attempts).toBe(2);
  });
});

describe('mergeAfterReplay', () => {
  it('只移除已处理任务, 保留重放期间新入队的任务, 并更新重试状态', async () => {
    const r = await replayTasks([task('a'), task('b')], async (t): Promise<SendOutcome> =>
      t.id === 'a' ? { ok: true, result: null } : { ok: false, retryable: true, message: '断网' },
    );
    const latest = [task('a'), task('b'), task('new')];
    const merged = mergeAfterReplay(latest, r);
    expect(merged.map((t) => t.id)).toEqual(['b', 'new']);
    expect(merged[0].lastError).toBe('断网');
  });
});
