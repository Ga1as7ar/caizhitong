import { lazy } from 'react';
import {
  DashboardOutlined, BarChartOutlined, AlertOutlined, ShoppingCartOutlined, BellOutlined, QrcodeOutlined, CloudServerOutlined,
} from '@ant-design/icons';
import type { AppRoute } from './types';

const PurchaseEditPage = lazy(() => import('@/pages/purchase/PurchaseEditPage'));

/**
 * 成员 E: 仪表盘 / 报表中心 / 预警 / 采购 / 标签打印 / 通知 / 备份
 * 注意: 数据备份暂作为独立菜单(order=91), 集成时可合并进 baseRoutes 的“系统管理”分组。
 */
export const reportRoutes: AppRoute[] = [
  {
    path: '/dashboard',
    name: '仪表盘',
    icon: <DashboardOutlined />,
    roles: ['STUDENT'],
    order: 1,
    component: lazy(() => import('@/pages/dashboard/DashboardPage')),
  },
  {
    path: '/alerts',
    name: '预警中心',
    icon: <AlertOutlined />,
    roles: ['LAB_ADMIN', 'PURCHASER', 'TEACHER'],
    order: 25,
    component: lazy(() => import('@/pages/alert/AlertCenterPage')),
  },
  {
    path: '/labels',
    name: '标签打印',
    icon: <QrcodeOutlined />,
    roles: ['LAB_ADMIN'],
    order: 35,
    component: lazy(() => import('@/pages/label/LabelPrintPage')),
  },
  {
    path: '/reports',
    name: '报表中心',
    icon: <BarChartOutlined />,
    roles: ['STUDENT'],
    order: 40,
    component: lazy(() => import('@/pages/report/ReportCenterPage')),
  },
  {
    path: '/purchase',
    name: '采购计划',
    icon: <ShoppingCartOutlined />,
    roles: ['PURCHASER', 'TEACHER'],
    order: 50,
    component: lazy(() => import('@/pages/purchase/PurchaseListPage')),
  },
  {
    path: '/purchase/new',
    name: '新建采购计划',
    roles: ['PURCHASER'],
    hideInMenu: true,
    order: 50,
    component: PurchaseEditPage,
  },
  {
    path: '/purchase/:id',
    name: '采购计划详情',
    roles: ['PURCHASER', 'TEACHER'],
    hideInMenu: true,
    order: 50,
    component: PurchaseEditPage,
  },
  {
    path: '/notifications',
    name: '通知中心',
    icon: <BellOutlined />,
    roles: ['STUDENT'],
    hideInMenu: true,
    order: 90,
    component: lazy(() => import('@/pages/notification/NotificationPage')),
  },
  {
    path: '/system/backups',
    name: '数据备份',
    icon: <CloudServerOutlined />,
    roles: ['ADMIN'],
    order: 91,
    component: lazy(() => import('@/pages/backup/BackupPage')),
  },
];
