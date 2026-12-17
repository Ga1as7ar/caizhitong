import { useRef, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { PageContainer, ProTable } from '@ant-design/pro-components';
import type { ActionType, ProColumns } from '@ant-design/pro-components';
import { App, Button, Input, Modal, Popconfirm, Space, Tag, Tooltip, Typography } from 'antd';
import { ScanOutlined, ShoppingCartOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { api } from '@/api/request';
import type { AlertStatus, AlertType, AlertVO, PurchasePlanDetailVO } from '@/api/types';
import { hasRole, useUser } from '@/stores/auth';
import { fmtQty, fmtTime } from '@/utils/format';
import { pageRequest } from '@/utils/proTableInsight';
import NoviceTip from '@/components/shared/NoviceTip';
import { ALERT_STATUS_LABEL, ALERT_TYPE_LABEL } from './alertMeta';

const typeEnum = Object.fromEntries(Object.entries(ALERT_TYPE_LABEL).map(([k, v]) => [k, { text: v.text }]));
const statusEnum = Object.fromEntries(Object.entries(ALERT_STATUS_LABEL).map(([k, v]) => [k, { text: v.text, status: v.status }]));

/** 预警中心: 低库存/临期/过期预警处理, 批量生成采购计划 */
export default function AlertCenterPage() {
  const { message } = App.useApp();
  const navigate = useNavigate();
  const user = useUser();
  const [sp] = useSearchParams();
  const actionRef = useRef<ActionType>(null);
  const [selected, setSelected] = useState<AlertVO[]>([]);
  const [scanning, setScanning] = useState(false);
  const [planOpen, setPlanOpen] = useState(false);
  const [planTitle, setPlanTitle] = useState('');
  const [creating, setCreating] = useState(false);

  const canHandle = hasRole(user, 'LAB_ADMIN', 'PURCHASER');
  const canPurchase = hasRole(user, 'PURCHASER');
  const canScan = hasRole(user, 'LAB_ADMIN');

  const handle = async (a: AlertVO, op: 'ack' | 'resolve') => {
    await api.post(`/alerts/${a.id}/${op}`);
    message.success(op === 'ack' ? '已确认' : '已关闭');
    actionRef.current?.reload();
  };

  const scanNow = async () => {
    setScanning(true);
    try {
      await api.post('/alerts/scan', undefined, { timeout: 120000 });
      message.success('扫描完成，预警已刷新');
      actionRef.current?.reload();
    } finally {
      setScanning(false);
    }
  };

  const openPlan = () => {
    setPlanTitle(`补货采购计划 ${dayjs().format('YYYY-MM-DD')}`);
    setPlanOpen(true);
  };

  const createPlan = async () => {
    setCreating(true);
    try {
      const plan = await api.post<PurchasePlanDetailVO>('/purchase-plans/from-alerts', {
        alertIds: selected.map((a) => a.id),
        title: planTitle.trim() || undefined,
      });
      message.success('采购计划草稿已生成');
      setPlanOpen(false);
      navigate(`/purchase/${plan.id}`);
    } finally {
      setCreating(false);
    }
  };

  const columns: ProColumns<AlertVO>[] = [
    {
      title: '类型', dataIndex: 'alertType', valueType: 'select', valueEnum: typeEnum, width: 90,
      initialValue: sp.get('alertType') ?? undefined,
      render: (_, r) => <Tag color={ALERT_TYPE_LABEL[r.alertType]?.color}>{ALERT_TYPE_LABEL[r.alertType]?.text ?? r.alertType}</Tag>,
    },
    {
      title: '状态', dataIndex: 'status', valueType: 'select', valueEnum: statusEnum, width: 90,
      initialValue: sp.get('status') ?? 'OPEN',
    },
    {
      title: '材料', dataIndex: 'itemName', search: false, width: 200,
      render: (_, r) => (
        <Space direction="vertical" size={0}>
          <Typography.Link onClick={() => navigate(`/materials/${r.itemId}`)}>{r.itemName}</Typography.Link>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>{r.itemCode}{r.batchCode ? ` · 批次 ${r.batchCode}` : ''}</Typography.Text>
        </Space>
      ),
    },
    {
      title: '当前库存 / 阈值', key: 'qty', search: false, width: 160,
      render: (_, r) => {
        const isStock = r.alertType === 'LOW_STOCK';
        return (
          <span>
            <Typography.Text type={isStock && r.currentQty < r.threshold ? 'danger' : undefined} strong>{fmtQty(r.currentQty, r.unit)}</Typography.Text>
            <Typography.Text type="secondary"> / {isStock ? fmtQty(r.threshold, r.unit) : `${r.threshold} 天`}</Typography.Text>
          </span>
        );
      },
    },
    { title: '说明', dataIndex: 'message', search: false, ellipsis: true, width: 240 },
    {
      title: '通知', dataIndex: 'notifyChannels', search: false, width: 120,
      render: (_, r) => r.notifyChannels ? <Tooltip title={`通知于 ${fmtTime(r.notifiedAt)}`}>{r.notifyChannels}</Tooltip> : '-',
    },
    { title: '产生时间', dataIndex: 'createdAt', search: false, width: 140, render: (_, r) => fmtTime(r.createdAt) },
    { title: '处理人', dataIndex: 'handledByName', search: false, width: 90 },
    {
      title: '操作', valueType: 'option', width: 130, fixed: 'right', hideInTable: !canHandle,
      render: (_, r) => r.status === 'RESOLVED' ? [<Typography.Text key="done" type="secondary">已关闭</Typography.Text>] : [
        r.status === 'OPEN' && (
          <a key="ack" onClick={() => handle(r, 'ack')}>确认</a>
        ),
        <Popconfirm key="resolve" title="确认手动关闭该预警？" description="补货后系统也会自动关闭低库存预警" onConfirm={() => handle(r, 'resolve')}>
          <a>关闭</a>
        </Popconfirm>,
      ].filter(Boolean),
    },
  ];

  return (
    <PageContainer title="预警中心" subTitle="低库存 · 临期 · 过期 实时预警">
      <NoviceTip
        title="预警处理指引"
        steps={['按类型/状态筛选预警', '点击“确认”表示已知悉', canPurchase ? '勾选低库存预警 → 生成采购计划' : '补货后预警自动关闭', '无需处理时可手动“关闭”']}
      />
      <ProTable<AlertVO, { alertType?: AlertType; status?: AlertStatus }>
        rowKey="id"
        actionRef={actionRef}
        columns={columns}
        request={pageRequest<AlertVO>('/alerts')}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        search={{ labelWidth: 'auto', defaultCollapsed: false }}
        scroll={{ x: 1300 }}
        rowSelection={canPurchase ? {
          selectedRowKeys: selected.map((s) => s.id),
          onChange: (_k, rows) => setSelected(rows),
          getCheckboxProps: (r) => ({ disabled: r.status === 'RESOLVED' }),
          preserveSelectedRowKeys: true,
        } : undefined}
        tableAlertRender={canPurchase ? ({ selectedRowKeys, onCleanSelected }) => (
          <Space>
            已选 {selectedRowKeys.length} 条预警
            <a onClick={onCleanSelected}>取消选择</a>
          </Space>
        ) : false}
        tableAlertOptionRender={canPurchase ? () => (
          <Button type="primary" size="small" icon={<ShoppingCartOutlined />} onClick={openPlan}>生成采购计划</Button>
        ) : false}
        toolBarRender={() => [
          canPurchase && (
            <Button key="plan" icon={<ShoppingCartOutlined />} disabled={selected.length === 0} onClick={openPlan}>
              生成采购计划{selected.length ? `（${selected.length}）` : ''}
            </Button>
          ),
          canScan && (
            <Popconfirm key="scan" title="立即全量扫描低库存、临期、过期？" onConfirm={scanNow}>
              <Button type="primary" icon={<ScanOutlined />} loading={scanning}>立即扫描</Button>
            </Popconfirm>
          ),
        ]}
      />
      <Modal
        title="由预警生成采购计划"
        open={planOpen}
        onCancel={() => setPlanOpen(false)}
        onOk={createPlan}
        confirmLoading={creating}
        okText="生成草稿"
      >
        <Typography.Paragraph>
          将根据 <b>{selected.length}</b> 条预警，按「安全库存 × 2 − 当前库存」自动计算建议采购量，生成采购计划草稿，可在详情页继续调整。
        </Typography.Paragraph>
        <Input value={planTitle} onChange={(e) => setPlanTitle(e.target.value)} placeholder="计划标题" maxLength={100} />
      </Modal>
    </PageContainer>
  );
}
