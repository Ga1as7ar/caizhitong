import type { ReactNode } from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import { Result, Button } from 'antd';
import type { Role } from '@/api/types';
import { hasRole, useAuthStore } from '@/stores/auth';

export default function RequireAuth({ roles, children }: { roles?: Role[]; children: ReactNode }) {
  const token = useAuthStore((s) => s.accessToken);
  const user = useAuthStore((s) => s.user);
  const loc = useLocation();
  if (!token) return <Navigate to={`/login?redirect=${encodeURIComponent(loc.pathname + loc.search)}`} replace />;
  if (roles && !hasRole(user, ...roles)) {
    return (
      <Result status="403" title="无权访问" subTitle="当前角色无权访问该页面"
        extra={<Button type="primary" href="/">返回首页</Button>} />
    );
  }
  return <>{children}</>;
}
