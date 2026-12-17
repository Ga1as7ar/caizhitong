import { lazy } from 'react';
import {
  ApartmentOutlined,
  CalendarOutlined,
  DatabaseOutlined,
  ExperimentOutlined,
  FileSearchOutlined,
  ProjectOutlined,
  SettingOutlined,
  ShopOutlined,
  TeamOutlined,
  ToolOutlined,
} from '@ant-design/icons';
import type { AppRoute } from './types';

/**
 * 基础资料 / 系统管理 / 个人中心 路由(成员 D)
 * - 菜单分组 "基础资料" (order=30)
 * - 菜单分组 "系统管理" (order=90)
 * - 个人中心 /profile (隐藏菜单, 所有非游客)
 */
export const baseRoutes: AppRoute[] = [
  {
    path: '/base',
    name: '基础资料',
    icon: <DatabaseOutlined />,
    order: 30,
    children: [
      { path: '/materials', name: '材料目录', icon: <ExperimentOutlined />, component: lazy(() => import('@/pages/base/MaterialsPage')) },
      {
        path: '/materials/:id',
        name: '材料详情',
        hideInMenu: true,
        component: lazy(() => import('@/pages/base/MaterialDetailPage')),
      },
      { path: '/categories', name: '类目管理', icon: <ApartmentOutlined />, roles: ['LAB_ADMIN'], component: lazy(() => import('@/pages/base/CategoriesPage')) },
      { path: '/projects', name: '项目/课程', icon: <ProjectOutlined />, roles: ['STUDENT'], component: lazy(() => import('@/pages/base/ProjectsPage')) },
      { path: '/suppliers', name: '供应商', icon: <ShopOutlined />, roles: ['PURCHASER'], component: lazy(() => import('@/pages/base/SuppliersPage')) },
    ],
  },
  {
    path: '/system',
    name: '系统管理',
    icon: <SettingOutlined />,
    order: 90,
    children: [
      { path: '/system/users', name: '用户管理', icon: <TeamOutlined />, roles: ['ADMIN'], component: lazy(() => import('@/pages/base/system/UsersPage')) },
      { path: '/system/semesters', name: '学期管理', icon: <CalendarOutlined />, roles: ['ADMIN'], component: lazy(() => import('@/pages/base/system/SemestersPage')) },
      { path: '/system/audit-logs', name: '审计日志', icon: <FileSearchOutlined />, roles: ['ADMIN'], component: lazy(() => import('@/pages/base/system/AuditLogsPage')) },
      { path: '/system/configs', name: '系统参数', icon: <ToolOutlined />, roles: ['ADMIN'], component: lazy(() => import('@/pages/base/system/ConfigsPage')) },
    ],
  },
  {
    path: '/profile',
    name: '个人中心',
    roles: ['STUDENT'],
    hideInMenu: true,
    order: 99,
    component: lazy(() => import('@/pages/base/ProfilePage')),
  },
];
