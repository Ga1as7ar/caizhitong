import { useEffect, useState } from 'react';
import { api } from '@/api/request';
import { useAuthStore } from '@/stores/auth';

/** 每 60 秒轮询一次未读通知数 */
export function useUnreadCount(): number {
  const [count, setCount] = useState(0);
  const user = useAuthStore((s) => s.user);
  useEffect(() => {
    if (!user || user.role === 'GUEST') return;
    let alive = true;
    const load = () =>
      api.get<{ count: number }>('/notifications/unread-count', undefined, { silent: true })
        .then((r) => alive && setCount(r.count))
        .catch(() => undefined);
    load();
    const t = setInterval(load, 60000);
    return () => {
      alive = false;
      clearInterval(t);
    };
  }, [user]);
  return count;
}
