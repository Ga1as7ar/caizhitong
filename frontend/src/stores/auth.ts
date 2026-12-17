import { create } from 'zustand';
import { persist } from 'zustand/middleware';
import type { Role, TokenVO, UserVO } from '@/api/types';

interface AuthState {
  accessToken?: string;
  refreshToken?: string;
  user?: UserVO;
  setSession: (t: TokenVO) => void;
  setUser: (u: UserVO) => void;
  logout: () => void;
}

export const useAuthStore = create<AuthState>()(
  persist(
    (set) => ({
      setSession: (t) => set({ accessToken: t.accessToken, refreshToken: t.refreshToken, user: t.user }),
      setUser: (u) => set({ user: u }),
      logout: () => set({ accessToken: undefined, refreshToken: undefined, user: undefined }),
    }),
    { name: 'czt-auth' },
  ),
);

/** 角色层级(与后端 RoleHierarchy 一致) */
const ROLE_IMPLIES: Record<Role, Role[]> = {
  ADMIN: ['ADMIN', 'LAB_ADMIN', 'TEACHER', 'PURCHASER', 'STUDENT', 'GUEST'],
  LAB_ADMIN: ['LAB_ADMIN', 'STUDENT', 'GUEST'],
  TEACHER: ['TEACHER', 'STUDENT', 'GUEST'],
  PURCHASER: ['PURCHASER', 'STUDENT', 'GUEST'],
  STUDENT: ['STUDENT', 'GUEST'],
  GUEST: ['GUEST'],
};

/** 当前用户是否具备任一角色(考虑层级) */
export function hasRole(user: UserVO | undefined, ...roles: Role[]): boolean {
  if (!user) return false;
  const owned = ROLE_IMPLIES[user.role] ?? [];
  return roles.some((r) => owned.includes(r));
}

/** 当前用户是否具备权限点(后端 /auth/me 返回 permissions) */
export function hasPerm(user: UserVO | undefined, perm: string): boolean {
  return !!user?.permissions?.includes(perm);
}

export function useUser() {
  return useAuthStore((s) => s.user);
}
