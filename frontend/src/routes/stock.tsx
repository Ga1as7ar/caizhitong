import { lazy } from 'react';
import {
  AuditOutlined,
  BarcodeOutlined,
  ContainerOutlined,
  DeleteOutlined,
  ExportOutlined,
  FileTextOutlined,
  HistoryOutlined,
  ImportOutlined,
  RollbackOutlined,
  ScanOutlined,
  ShoppingCartOutlined,
} from '@ant-design/icons';
import type { AppRoute } from './types';
import { startOfflineSync } from '@/utils/offline/queue';

// 应用启动即开启离线队列自动重放(启动时 / online 事件 / 每 60 秒), 幂等。
// 集成时也可改为在 main.tsx 中调用, 效果相同。
startOfflineSync();

/**
 * 库存业务路由(成员 D)
 * - 一级菜单 "扫码领用" /scan (order=10, 移动端核心入口)
 * - 菜单分组 "库存业务" (order=20)
 */
export const stockRoutes: AppRoute[] = [
  {
    path: '/scan',
    name: '扫码领用',
    icon: <ScanOutlined />,
    roles: ['STUDENT'],
    order: 10,
    component: lazy(() => import('@/pages/stock/ScanPage')),
  },
  {
    path: '/stock',
    name: '库存业务',
    icon: <ShoppingCartOutlined />,
    order: 20,
    children: [
      { path: '/stock/outbound', name: '领用', icon: <ExportOutlined />, roles: ['STUDENT'], component: lazy(() => import('@/pages/stock/OutboundPage')) },
      { path: '/stock/return', name: '归还', icon: <RollbackOutlined />, roles: ['STUDENT'], component: lazy(() => import('@/pages/stock/ReturnPage')) },
      { path: '/stock/inbound', name: '入库', icon: <ImportOutlined />, roles: ['LAB_ADMIN', 'PURCHASER'], component: lazy(() => import('@/pages/stock/InboundPage')) },
      { path: '/stock/approvals', name: '领用审批', icon: <AuditOutlined />, roles: ['TEACHER'], component: lazy(() => import('@/pages/stock/ApprovalsPage')) },
      { path: '/stock/documents', name: '单据', icon: <FileTextOutlined />, roles: ['STUDENT'], component: lazy(() => import('@/pages/stock/DocumentsPage')) },
      {
        path: '/stock/documents/:id',
        name: '单据详情',
        roles: ['STUDENT'],
        hideInMenu: true,
        component: lazy(() => import('@/pages/stock/DocumentDetailPage')),
      },
      { path: '/stock/transactions', name: '流水查询', icon: <HistoryOutlined />, roles: ['STUDENT'], component: lazy(() => import('@/pages/stock/TransactionsPage')) },
      { path: '/stock/batches', name: '库存批次', icon: <BarcodeOutlined />, component: lazy(() => import('@/pages/stock/BatchesPage')) },
      { path: '/stock/stocktakes', name: '盘点', icon: <ContainerOutlined />, roles: ['LAB_ADMIN'], component: lazy(() => import('@/pages/stock/StocktakesPage')) },
      {
        path: '/stock/stocktakes/:id',
        name: '盘点详情',
        roles: ['LAB_ADMIN'],
        hideInMenu: true,
        component: lazy(() => import('@/pages/stock/StocktakeDetailPage')),
      },
      { path: '/stock/scrap', name: '报废', icon: <DeleteOutlined />, roles: ['LAB_ADMIN'], component: lazy(() => import('@/pages/stock/ScrapPage')) },
    ],
  },
];
