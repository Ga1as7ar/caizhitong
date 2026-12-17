import type { ReactNode, LazyExoticComponent, ComponentType } from 'react';
import type { Role } from '@/api/types';

/**
 * 应用路由/菜单定义。每个功能域在 routes/*.tsx 中导出一个 AppRoute[],
 * 由 routes/index.ts 聚合, 布局据此生成侧边菜单并做角色过滤。
 */
export interface AppRoute {
  path: string;
  name: string;
  icon?: ReactNode;
  /** 允许访问的最低角色(按层级判断), 不填 = 所有登录用户(含游客) */
  roles?: Role[];
  component?: LazyExoticComponent<ComponentType>;
  /** 不在菜单中显示(详情页等) */
  hideInMenu?: boolean;
  /** 菜单分组(一级菜单) */
  children?: AppRoute[];
  /** 菜单排序, 小的在前 */
  order?: number;
}
