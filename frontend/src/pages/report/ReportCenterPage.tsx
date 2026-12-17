import { lazy, Suspense, useMemo } from 'react';
import { useSearchParams } from 'react-router-dom';
import { PageContainer } from '@ant-design/pro-components';
import { Spin, Tabs } from 'antd';
import type { Role } from '@/api/types';
import { hasRole, useUser } from '@/stores/auth';

const SemesterSummaryTab = lazy(() => import('./SemesterSummaryTab'));
const FundMappingTab = lazy(() => import('./FundMappingTab'));
const PersonalTab = lazy(() => import('./PersonalTab'));
const InventoryTab = lazy(() => import('./InventoryTab'));

interface TabDef {
  key: string;
  label: string;
  roles: Role[];
  node: React.ReactNode;
}

const TABS: TabDef[] = [
  { key: 'fund', label: '经费对应表', roles: ['TEACHER'], node: <FundMappingTab /> },
  { key: 'semester', label: '学期耗材汇总', roles: ['TEACHER'], node: <SemesterSummaryTab /> },
  { key: 'personal', label: '个人领用明细', roles: ['STUDENT'], node: <PersonalTab /> },
  { key: 'inventory', label: '库存台账', roles: ['LAB_ADMIN'], node: <InventoryTab /> },
];

/** 报表中心: 按角色显示可用报表 Tab, 当前 Tab 记录在 URL ?tab= */
export default function ReportCenterPage() {
  const user = useUser();
  const [sp, setSp] = useSearchParams();
  const tabs = useMemo(() => TABS.filter((t) => hasRole(user, ...t.roles)), [user]);
  const active = tabs.some((t) => t.key === sp.get('tab')) ? sp.get('tab')! : tabs[0]?.key;

  return (
    <PageContainer title="报表中心" subTitle="选择条件 → 生成预览 → 导出 Excel / PDF">
      <Tabs
        activeKey={active}
        onChange={(k) => setSp({ tab: k }, { replace: true })}
        items={tabs.map((t) => ({
          key: t.key,
          label: t.label,
          children: <Suspense fallback={<div style={{ padding: 48, textAlign: 'center' }}><Spin /></div>}>{t.node}</Suspense>,
        }))}
      />
    </PageContainer>
  );
}
