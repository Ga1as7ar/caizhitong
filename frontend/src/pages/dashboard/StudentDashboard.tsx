import { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageContainer } from '@ant-design/pro-components';
import { Button, Card, Col, Dropdown, List, Progress, Row, Space, Statistic, Tag, Typography } from 'antd';
import { ScanOutlined, RollbackOutlined, DownloadOutlined, ReloadOutlined, FileSearchOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { api, download } from '@/api/request';
import type { MyDashboard } from '@/api/types';
import { useUser } from '@/stores/auth';
import { fmtMoney, fmtQty, fmtTime, TXN_LABEL } from '@/utils/format';
import NoviceTip from '@/components/shared/NoviceTip';
import { quotaPercent } from './dashboardLogic';

/** 学生视角仪表盘: 本月限额、待归还、最近领用、扫码领用入口 */
export default function StudentDashboard() {
  const navigate = useNavigate();
  const user = useUser();
  const [data, setData] = useState<MyDashboard>();
  const [loading, setLoading] = useState(true);
  const [exporting, setExporting] = useState(false);

  const load = useCallback(() => {
    setLoading(true);
    api.get<MyDashboard>('/dashboard/my', undefined, { silent: true })
      .then(setData)
      .catch(() => undefined)
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const percent = quotaPercent(data?.monthUsedAmount, data?.monthlyQuota);
  const remain = Math.max(0, (data?.monthlyQuota ?? 0) - (data?.monthUsedAmount ?? 0));

  const exportMine = async (range: 'month' | 'semester' | 'all', format: 'xlsx' | 'pdf' = 'xlsx') => {
    const params: Record<string, string> = { format };
    if (range === 'month') {
      params.from = dayjs().startOf('month').format('YYYY-MM-DD');
      params.to = dayjs().format('YYYY-MM-DD');
    } else if (range === 'semester') {
      params.from = dayjs().subtract(6, 'month').format('YYYY-MM-DD');
      params.to = dayjs().format('YYYY-MM-DD');
    }
    setExporting(true);
    try {
      await download('/reports/personal', params, `我的领用明细.${format}`);
    } finally {
      setExporting(false);
    }
  };

  return (
    <PageContainer
      title="我的工作台"
      subTitle={`你好，${user?.name ?? ''}`}
      extra={<Button icon={<ReloadOutlined />} onClick={load} loading={loading}>刷新</Button>}
    >
      <NoviceTip
        title="领用三步走"
        steps={['点击“扫码领用”扫描标签', '确认数量与项目号并提交', '用完后在“待归还”办理归还']}
      />
      <Row gutter={[12, 12]}>
        <Col xs={24}>
          <Button
            type="primary"
            size="large"
            block
            icon={<ScanOutlined />}
            style={{ height: 64, fontSize: 20, borderRadius: 12 }}
            onClick={() => navigate('/scan')}
          >
            扫码领用
          </Button>
        </Col>
        <Col xs={24} md={12}>
          <Card title="本月领用额度" size="small" loading={loading && !data} style={{ height: '100%' }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 24, flexWrap: 'wrap', justifyContent: 'center' }}>
              <Progress
                type="circle"
                percent={percent}
                size={140}
                status={percent >= 100 ? 'exception' : 'normal'}
                strokeColor={percent >= 80 ? (percent >= 100 ? '#ff4d4f' : '#fa8c16') : '#1677ff'}
                format={(p) => (data?.monthlyQuota ? `${p}%` : '不限')}
              />
              <Space direction="vertical" size={4}>
                <Statistic title="本月已领用" value={data?.monthUsedAmount ?? 0} formatter={(v) => fmtMoney(Number(v))} />
                <Typography.Text type="secondary">
                  月度限额 {data?.monthlyQuota ? fmtMoney(data.monthlyQuota) : '不限'}
                  {data?.monthlyQuota ? `，剩余 ${fmtMoney(remain)}` : ''}
                </Typography.Text>
              </Space>
            </div>
          </Card>
        </Col>
        <Col xs={24} md={12}>
          <Card title="待归还" size="small" loading={loading && !data} style={{ height: '100%' }}>
            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 16, flexWrap: 'wrap', minHeight: 140 }}>
              <Statistic
                title="可归还的领用记录"
                value={data?.pendingReturnCount ?? 0}
                suffix="条"
                valueStyle={{ fontSize: 40, color: (data?.pendingReturnCount ?? 0) > 0 ? '#fa8c16' : undefined }}
              />
              <Space direction="vertical">
                <Button size="large" icon={<RollbackOutlined />} onClick={() => navigate('/stock/return')}>去归还</Button>
                <Dropdown
                  menu={{
                    items: [
                      { key: 'month', label: '本月（Excel）' },
                      { key: 'semester', label: '近半年（Excel）' },
                      { key: 'all', label: '全部（Excel）' },
                      { key: 'month-pdf', label: '本月（PDF）' },
                    ],
                    onClick: ({ key }) =>
                      key === 'month-pdf' ? exportMine('month', 'pdf') : exportMine(key as 'month' | 'semester' | 'all'),
                  }}
                >
                  <Button size="large" icon={<DownloadOutlined />} loading={exporting}>导出我的领用明细</Button>
                </Dropdown>
              </Space>
            </div>
          </Card>
        </Col>
        <Col xs={24}>
          <Card
            title="最近领用记录"
            size="small"
            extra={<Typography.Link onClick={() => navigate('/stock/transactions?mine=true')}><FileSearchOutlined /> 查看全部</Typography.Link>}
          >
            <List
              loading={loading}
              dataSource={(data?.recent ?? []).slice(0, 5)}
              locale={{ emptyText: '还没有领用记录，点击上方“扫码领用”开始吧' }}
              renderItem={(t) => (
                <List.Item
                  extra={
                    <Space direction="vertical" size={0} style={{ textAlign: 'right' }}>
                      <Typography.Text strong>{fmtQty(t.qty, t.unit)}</Typography.Text>
                      <Typography.Text type="secondary">{fmtMoney(t.amount)}</Typography.Text>
                    </Space>
                  }
                >
                  <List.Item.Meta
                    title={
                      <Space size={4} wrap>
                        <Tag color={TXN_LABEL[t.txnType]?.color}>{TXN_LABEL[t.txnType]?.text ?? t.txnType}</Tag>
                        <span>{t.itemName}</span>
                      </Space>
                    }
                    description={`${fmtTime(t.createTime)}${t.projectNo ? ` · ${t.projectNo}` : ''}${t.usage ? ` · ${t.usage}` : ''}`}
                  />
                </List.Item>
              )}
            />
          </Card>
        </Col>
      </Row>
    </PageContainer>
  );
}
