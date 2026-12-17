import { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageContainer } from '@ant-design/pro-components';
import { Button, Card, Col, List, Row, Segmented, Space, Tag, Tooltip, Typography } from 'antd';
import {
  AppstoreOutlined, DatabaseOutlined, MoneyCollectOutlined, WarningOutlined, FieldTimeOutlined,
  AlertOutlined, ExportOutlined, ImportOutlined, ShoppingOutlined, AuditOutlined, ReloadOutlined,
} from '@ant-design/icons';
import dayjs from 'dayjs';
import { api } from '@/api/request';
import type { AlertVO, CategoryShare, OverviewVO, PageResult, TopItem, TrendPoint } from '@/api/types';
import { hasRole, useUser } from '@/stores/auth';
import { fmtMoney, fmtTime } from '@/utils/format';
import NoviceTip from '@/components/shared/NoviceTip';
import TrendChart from '@/components/charts/TrendChart';
import TopItemsChart from '@/components/charts/TopItemsChart';
import CategoryPieChart from '@/components/charts/CategoryPieChart';
import { fillTrend, type TrendMetric } from './dashboardLogic';
import { ALERT_TYPE_LABEL } from '@/pages/alert/alertMeta';
import KpiCard from './KpiCard';
import StudentDashboard from './StudentDashboard';

/** KPI 卡片栅格: 手机 2 列, 平板 3 列, 桌面 5 列 */
const kpiCol = { xs: 12, sm: 8, md: 8, lg: 8, xl: { flex: '20%' } } as const;

function ManagerDashboard() {
  const navigate = useNavigate();
  const user = useUser();
  const [overview, setOverview] = useState<OverviewVO>();
  const [trend, setTrend] = useState<TrendPoint[]>([]);
  const [top, setTop] = useState<TopItem[]>([]);
  const [share, setShare] = useState<CategoryShare[]>([]);
  const [alerts, setAlerts] = useState<AlertVO[]>([]);
  const [loading, setLoading] = useState(true);
  const [metric, setMetric] = useState<TrendMetric>('qty');
  const [topMetric, setTopMetric] = useState<TrendMetric>('amount');

  const load = useCallback(async () => {
    setLoading(true);
    const opt = { silent: true };
    const [o, t, tp, cs, al] = await Promise.allSettled([
      api.get<OverviewVO>('/dashboard/overview', undefined, opt),
      api.get<TrendPoint[]>('/dashboard/trend', { days: 30 }, opt),
      api.get<TopItem[]>('/dashboard/top-items', { days: 30, limit: 10 }, opt),
      api.get<CategoryShare[]>('/dashboard/category-share', undefined, opt),
      api.get<PageResult<AlertVO>>('/alerts', { status: 'OPEN', page: 1, size: 6 }, opt),
    ]);
    if (o.status === 'fulfilled') setOverview(o.value);
    setTrend(fillTrend(t.status === 'fulfilled' ? t.value ?? [] : [], 30));
    if (tp.status === 'fulfilled') setTop(tp.value ?? []);
    if (cs.status === 'fulfilled') setShare(cs.value ?? []);
    if (al.status === 'fulfilled') setAlerts(al.value?.records ?? []);
    setLoading(false);
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const isTeacher = hasRole(user, 'TEACHER');

  return (
    <PageContainer
      title="仪表盘"
      subTitle={`欢迎，${user?.name ?? ''}`}
      extra={<Button icon={<ReloadOutlined />} onClick={load} loading={loading}>刷新</Button>}
    >
      <NoviceTip
        title="仪表盘使用指引"
        steps={['查看顶部关键指标', '点击红色卡片直达处理页面', '切换数量/金额查看趋势', '在“报表中心”一键导出']}
      />
      <Row gutter={[12, 12]}>
        <Col {...kpiCol}><KpiCard title="材料种类" value={overview?.itemCount} icon={<AppstoreOutlined />} to="/materials" loading={loading && !overview} /></Col>
        <Col {...kpiCol}><KpiCard title="在库批次" value={overview?.batchCount} icon={<DatabaseOutlined />} color="#13c2c2" loading={loading && !overview} /></Col>
        <Col {...kpiCol}><KpiCard title="库存总金额" value={overview?.totalStockAmount} formatter={fmtMoney} icon={<MoneyCollectOutlined />} color="#722ed1" loading={loading && !overview} /></Col>
        <Col {...kpiCol}><KpiCard title="低库存材料" value={overview?.lowStockCount} icon={<WarningOutlined />} color="#fa8c16" to="/materials?lowStock=true" warnWhenPositive loading={loading && !overview} /></Col>
        <Col {...kpiCol}><KpiCard title="临期批次" value={overview?.expiringCount} icon={<FieldTimeOutlined />} color="#faad14" to="/alerts?alertType=EXPIRING" warnWhenPositive loading={loading && !overview} /></Col>
        <Col {...kpiCol}><KpiCard title="未处理预警" value={overview?.openAlertCount} icon={<AlertOutlined />} color="#f5222d" to="/alerts" warnWhenPositive loading={loading && !overview} /></Col>
        <Col {...kpiCol}><KpiCard title="今日出库单" value={overview?.todayOutCount} icon={<ExportOutlined />} to="/stock/documents?docType=OUT" loading={loading && !overview} /></Col>
        <Col {...kpiCol}><KpiCard title="今日入库单" value={overview?.todayInCount} icon={<ImportOutlined />} color="#52c41a" to="/stock/documents?docType=IN" loading={loading && !overview} /></Col>
        <Col {...kpiCol}><KpiCard title="本月领用金额" value={overview?.monthOutAmount} formatter={fmtMoney} icon={<ShoppingOutlined />} color="#2f54eb" to="/reports" loading={loading && !overview} /></Col>
        <Col {...kpiCol}>
          <KpiCard
            title="待审批领用"
            value={overview?.pendingApprovalCount}
            icon={<AuditOutlined />}
            color="#eb2f96"
            to={isTeacher ? '/stock/approvals' : undefined}
            warnWhenPositive={isTeacher}
            loading={loading && !overview}
          />
        </Col>
      </Row>

      <Row gutter={[12, 12]} style={{ marginTop: 12 }}>
        <Col xs={24} xl={16}>
          <Card
            title="近 30 天出入库趋势"
            size="small"
            extra={
              <Segmented<TrendMetric>
                size="small"
                value={metric}
                onChange={setMetric}
                options={[{ label: '数量', value: 'qty' }, { label: '金额', value: 'amount' }]}
              />
            }
          >
            <TrendChart data={trend} metric={metric} loading={loading} />
          </Card>
        </Col>
        <Col xs={24} xl={8}>
          <Card
            title="最新未处理预警"
            size="small"
            extra={<Typography.Link onClick={() => navigate('/alerts')}>全部</Typography.Link>}
            style={{ height: '100%' }}
            styles={{ body: { padding: '0 12px', maxHeight: 316, overflow: 'auto' } }}
          >
            <List<AlertVO>
              loading={loading}
              dataSource={alerts}
              locale={{ emptyText: '暂无未处理预警，库存状态良好 👍' }}
              renderItem={(a) => (
                <List.Item style={{ cursor: 'pointer' }} onClick={() => navigate('/alerts')}>
                  <List.Item.Meta
                    title={
                      <Space size={4} wrap>
                        <Tag color={ALERT_TYPE_LABEL[a.alertType]?.color}>{ALERT_TYPE_LABEL[a.alertType]?.text ?? a.alertType}</Tag>
                        <span>{a.itemName}</span>
                      </Space>
                    }
                    description={
                      <Tooltip title={a.message}>
                        <Typography.Text type="secondary" style={{ fontSize: 12 }} ellipsis>
                          {fmtTime(a.createdAt)} · {a.message}
                        </Typography.Text>
                      </Tooltip>
                    }
                  />
                </List.Item>
              )}
            />
          </Card>
        </Col>
        <Col xs={24} lg={12}>
          <Card
            title="近 30 天领用 Top10"
            size="small"
            extra={
              <Segmented<TrendMetric>
                size="small"
                value={topMetric}
                onChange={setTopMetric}
                options={[{ label: '金额', value: 'amount' }, { label: '数量', value: 'qty' }]}
              />
            }
          >
            <TopItemsChart data={top} metric={topMetric} loading={loading} />
          </Card>
        </Col>
        <Col xs={24} lg={12}>
          <Card title="库存金额按大类占比" size="small" extra={<Typography.Text type="secondary" style={{ fontSize: 12 }}>截至 {dayjs().format('MM-DD HH:mm')}</Typography.Text>}>
            <CategoryPieChart data={share} loading={loading} />
          </Card>
        </Col>
      </Row>
    </PageContainer>
  );
}

/** 仪表盘: 管理角色看全局, 学生看个人 */
export default function DashboardPage() {
  const user = useUser();
  const manager = hasRole(user, 'LAB_ADMIN', 'TEACHER', 'PURCHASER');
  return manager ? <ManagerDashboard /> : <StudentDashboard />;
}
