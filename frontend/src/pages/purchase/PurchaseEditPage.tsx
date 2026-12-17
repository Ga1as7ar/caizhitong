import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { EditableProTable, PageContainer } from '@ant-design/pro-components';
import type { EditableFormInstance, ProColumns } from '@ant-design/pro-components';
import {
  App, Badge, Button, Card, Col, Descriptions, Empty, Form, Input, Popconfirm, Result, Row, Space, Spin, Steps, Table, Typography,
} from 'antd';
import type { TableColumnsType } from 'antd';
import { SaveOutlined, FileExcelOutlined, PaperClipOutlined, DownloadOutlined } from '@ant-design/icons';
import { api, authUrl, download } from '@/api/request';
import type { FileVO, PurchasePlanDetailVO, PurchasePlanLine, Role } from '@/api/types';
import { hasRole, useUser } from '@/stores/auth';
import { fmtMoney, fmtQty, fmtTime } from '@/utils/format';
import ItemSelect from '@/components/shared/ItemSelect';
import SupplierSelect from '@/components/shared/SupplierSelect';
import FileUpload from '@/components/shared/FileUpload';
import NoviceTip from '@/components/shared/NoviceTip';
import {
  PURCHASE_FLOW, PURCHASE_STATUS_LABEL, availableTransitions, canEditPlan, lineAmount, sumPlanLines, validatePlanLines,
  type PurchaseTransition,
} from './purchaseLogic';

type EditLine = PurchasePlanLine & { key: string };

interface HeaderForm {
  title: string;
  supplierId?: number;
  remark?: string;
}

let keySeq = 0;
const newKey = () => `new-${Date.now()}-${keySeq++}`;
const toEditLines = (lines: PurchasePlanLine[]): EditLine[] =>
  lines.map((l) => ({ ...l, key: l.id ? `id-${l.id}` : newKey() }));

/** 采购计划 新建/详情/编辑 */
export default function PurchaseEditPage() {
  const { id } = useParams<{ id: string }>();
  const isNew = !id;
  const navigate = useNavigate();
  const { message } = App.useApp();
  const user = useUser();
  const can = useCallback((r: Role) => hasRole(user, r), [user]);

  const [form] = Form.useForm<HeaderForm>();
  const editableFormRef = useRef<EditableFormInstance<EditLine>>(undefined);
  const [plan, setPlan] = useState<PurchasePlanDetailVO>();
  const [lines, setLines] = useState<EditLine[]>([]);
  const [loading, setLoading] = useState(!isNew);
  const [notFound, setNotFound] = useState(false);
  const [saving, setSaving] = useState(false);
  const [acting, setActing] = useState<string>();
  const [contract, setContract] = useState<FileVO>();
  const [uploadKey, setUploadKey] = useState(0);

  const editable = canEditPlan(plan?.status, can);

  const load = useCallback(async () => {
    if (isNew) return;
    setLoading(true);
    try {
      const p = await api.get<PurchasePlanDetailVO>(`/purchase-plans/${id}`);
      setPlan(p);
      setLines(toEditLines(p.lines ?? []));
      form.setFieldsValue({ title: p.title, supplierId: p.supplierId, remark: p.remark });
      if (p.contractFileId) {
        api.get<FileVO>(`/files/${p.contractFileId}`, undefined, { silent: true }).then(setContract).catch(() => setContract(undefined));
      } else {
        setContract(undefined);
      }
    } catch {
      setNotFound(true);
    } finally {
      setLoading(false);
    }
  }, [id, isNew, form]);

  useEffect(() => {
    load();
  }, [load]);

  const total = useMemo(() => sumPlanLines(lines), [lines]);

  /** 保存明细(新建 POST / 草稿 PUT), 返回计划 id */
  const save = async (silentSuccess = false): Promise<number | undefined> => {
    const header = await form.validateFields();
    await editableFormRef.current?.validateFields?.();
    const err = validatePlanLines(lines);
    if (err) {
      message.warning(err);
      return undefined;
    }
    const body = {
      title: header.title,
      supplierId: header.supplierId,
      remark: header.remark,
      lines: lines.map((l) => ({ itemId: l.itemId, qty: Number(l.qty), estPrice: Number(l.estPrice), remark: l.remark })),
    };
    setSaving(true);
    try {
      if (isNew) {
        const created = await api.post<PurchasePlanDetailVO>('/purchase-plans', body);
        message.success('采购计划已创建');
        navigate(`/purchase/${created.id}`, { replace: true });
        return created.id;
      }
      await api.put(`/purchase-plans/${id}`, body);
      if (!silentSuccess) message.success('已保存');
      await load();
      return Number(id);
    } finally {
      setSaving(false);
    }
  };

  const transit = async (t: PurchaseTransition) => {
    setActing(t.to);
    try {
      // 草稿提交前先保存当前修改
      if (plan?.status === 'DRAFT' && t.to === 'SUBMITTED' && editable) {
        const ok = await save(true);
        if (!ok) return;
      }
      await api.post(`/purchase-plans/${id}/status`, { status: t.to });
      message.success(`操作成功：${t.label}`);
      await load();
    } finally {
      setActing(undefined);
    }
  };

  const bindContract = async (ids: number[]) => {
    if (!ids[0]) return;
    await api.post(`/purchase-plans/${id}/contract`, { fileId: ids[0] });
    message.success('合同已关联');
    setUploadKey((k) => k + 1);
    await load();
  };

  const editColumns: ProColumns<EditLine>[] = [
    {
      title: '材料', dataIndex: 'itemId', width: 300,
      formItemProps: { rules: [{ required: true, message: '请选择材料' }] },
      renderFormItem: (_schema, { record }) => (
        <ItemSelect
          style={{ width: '100%' }}
          onChange={(_v, item) => {
            if (item && record) {
              editableFormRef.current?.setRowData?.(record.key, {
                itemName: item.name, itemCode: item.code, unit: item.unit,
                currentStock: item.totalStock, safeStock: item.safeStock,
                estPrice: record.estPrice ? record.estPrice : item.unitPrice,
              });
            }
          }}
        />
      ),
    },
    {
      title: '当前库存/安全库存', key: 'stock', editable: false, width: 150,
      render: (_, r) => (r.currentStock !== undefined ? `${fmtQty(r.currentStock, r.unit)} / ${fmtQty(r.safeStock)}` : '-'),
    },
    {
      title: '数量', dataIndex: 'qty', valueType: 'digit', width: 120,
      fieldProps: { min: 0.001, precision: 3, style: { width: '100%' } },
      formItemProps: { rules: [{ required: true, message: '必填' }] },
    },
    {
      title: '预估单价(元)', dataIndex: 'estPrice', valueType: 'digit', width: 130,
      fieldProps: { min: 0, precision: 2, style: { width: '100%' } },
      formItemProps: { rules: [{ required: true, message: '必填' }] },
    },
    {
      title: '金额', key: 'amount', editable: false, width: 120, align: 'right',
      render: (_, r) => fmtMoney(lineAmount(r.qty, r.estPrice)),
    },
    { title: '备注', dataIndex: 'remark', width: 160 },
    { title: '操作', valueType: 'option', width: 70 },
  ];

  const viewColumns: TableColumnsType<EditLine> = [
    { title: '序号', key: 'idx', width: 60, render: (_v, _r, i) => i + 1 },
    { title: '材料编码', dataIndex: 'itemCode', width: 110 },
    { title: '材料名称', dataIndex: 'itemName', ellipsis: true },
    {
      title: '当前库存/安全库存', key: 'stock', width: 160,
      render: (_, r) => (r.currentStock !== undefined ? `${fmtQty(r.currentStock, r.unit)} / ${fmtQty(r.safeStock)}` : '-'),
    },
    { title: '数量', dataIndex: 'qty', width: 110, align: 'right', render: (v: number, r) => fmtQty(v, r.unit) },
    { title: '预估单价', dataIndex: 'estPrice', width: 120, align: 'right', render: fmtMoney },
    { title: '金额', key: 'amount', width: 130, align: 'right', render: (_, r) => fmtMoney(r.amount ?? lineAmount(r.qty, r.estPrice)) },
    { title: '备注', dataIndex: 'remark', width: 160, render: (v?: string) => v ?? '-' },
  ];

  if (notFound) {
    return <Result status="404" title="采购计划不存在" extra={<Button onClick={() => navigate('/purchase')}>返回列表</Button>} />;
  }
  if (loading && !plan) {
    return <div style={{ padding: 80, textAlign: 'center' }}><Spin size="large" /></div>;
  }

  const transitions = plan ? availableTransitions(plan.status, can) : [];
  const flowIndex = plan ? PURCHASE_FLOW.indexOf(plan.status) : 0;
  const canEditHeader = isNew || editable;
  const canUploadContract = !!plan && plan.status !== 'CANCELLED' && can('PURCHASER');

  return (
    <PageContainer
      title={isNew ? '新建采购计划' : plan?.planNo}
      subTitle={plan && <Badge status={PURCHASE_STATUS_LABEL[plan.status].status} text={PURCHASE_STATUS_LABEL[plan.status].text} />}
      onBack={() => navigate('/purchase')}
      extra={
        <Space wrap>
          {!isNew && (
            <Button icon={<FileExcelOutlined />} onClick={() => download(`/purchase-plans/${id}/export`, undefined, `采购计划_${plan?.planNo ?? id}.xlsx`)}>
              导出 Excel
            </Button>
          )}
          {canEditHeader && (
            <Button icon={<SaveOutlined />} loading={saving} onClick={() => save()} type={isNew ? 'primary' : 'default'}>
              {isNew ? '创建计划' : '保存'}
            </Button>
          )}
          {transitions.map((t) => (
            <Popconfirm key={t.to} title={t.confirm} onConfirm={() => transit(t)}>
              <Button type={t.primary ? 'primary' : 'default'} danger={t.danger} loading={acting === t.to}>{t.label}</Button>
            </Popconfirm>
          ))}
        </Space>
      }
    >
      <NoviceTip
        title="采购计划编辑"
        steps={['填写标题与供应商', '添加材料明细（单价自动带出）', '保存后“提交审批”', '下单后上传合同']}
      />
      {plan && (
        <Card size="small" style={{ marginBottom: 12 }}>
          {plan.status === 'CANCELLED' ? (
            <Typography.Text type="danger">该采购计划已取消</Typography.Text>
          ) : (
            <Steps
              size="small"
              current={flowIndex}
              status={plan.status === 'RECEIVED' ? 'finish' : 'process'}
              items={PURCHASE_FLOW.map((s) => ({ title: PURCHASE_STATUS_LABEL[s].text }))}
            />
          )}
        </Card>
      )}

      <Row gutter={12}>
        <Col xs={24} lg={plan ? 16 : 24}>
          <Card size="small" title="基本信息" style={{ marginBottom: 12 }}>
            <Form form={form} layout="vertical" disabled={!canEditHeader}>
              <Row gutter={12}>
                <Col xs={24} md={12}>
                  <Form.Item name="title" label="计划标题" rules={[{ required: true, message: '请填写计划标题' }]}>
                    <Input maxLength={100} placeholder="如：2026 秋季学期有机化学实验耗材补货" />
                  </Form.Item>
                </Col>
                <Col xs={24} md={12}>
                  <Form.Item name="supplierId" label="供应商">
                    <SupplierSelect />
                  </Form.Item>
                </Col>
                <Col xs={24}>
                  <Form.Item name="remark" label="备注" style={{ marginBottom: 0 }}>
                    <Input.TextArea rows={2} maxLength={500} />
                  </Form.Item>
                </Col>
              </Row>
            </Form>
          </Card>
        </Col>
        {plan && (
          <Col xs={24} lg={8}>
            <Card size="small" title="流转信息" style={{ marginBottom: 12 }}>
              <Descriptions column={1} size="small">
                <Descriptions.Item label="创建人">{plan.creatorName}</Descriptions.Item>
                <Descriptions.Item label="创建时间">{fmtTime(plan.createdAt)}</Descriptions.Item>
                <Descriptions.Item label="审批人">{plan.approverName ?? '-'}</Descriptions.Item>
                <Descriptions.Item label="更新时间">{fmtTime(plan.updatedAt)}</Descriptions.Item>
                <Descriptions.Item label="合同">
                  {contract || plan.contractFileId ? (
                    <Typography.Link href={authUrl(`/files/${plan.contractFileId}/download`)} target="_blank">
                      <PaperClipOutlined /> {contract?.originalName ?? '下载合同'} <DownloadOutlined />
                    </Typography.Link>
                  ) : (
                    <Typography.Text type="secondary">未上传</Typography.Text>
                  )}
                </Descriptions.Item>
              </Descriptions>
              {canUploadContract && (
                <div style={{ marginTop: 8 }}>
                  <FileUpload key={uploadKey} bizType="CONTRACT" max={1} accept=".pdf,.doc,.docx,.jpg,.jpeg,.png" onChange={bindContract} />
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    {plan.contractFileId ? '重新上传将替换现有合同' : '支持 PDF / Word / 图片，≤20MB'}
                  </Typography.Text>
                </div>
              )}
            </Card>
          </Col>
        )}
      </Row>

      <Card
        size="small"
        title="采购明细"
        extra={<Typography.Text>合计：<Typography.Text strong type="danger" style={{ fontSize: 16 }}>{fmtMoney(total)}</Typography.Text></Typography.Text>}
      >
        {canEditHeader ? (
          <EditableProTable<EditLine>
            rowKey="key"
            editableFormRef={editableFormRef}
            columns={editColumns}
            value={lines}
            onChange={(v) => setLines([...v])}
            scroll={{ x: 1000 }}
            recordCreatorProps={{
              newRecordType: 'dataSource',
              creatorButtonText: '添加明细',
              record: () => ({ key: newKey(), itemId: 0, qty: 1, estPrice: 0 }),
            }}
            editable={{
              type: 'multiple',
              editableKeys: lines.map((l) => l.key),
              onValuesChange: (_r, list) => setLines(list),
              actionRender: (row) => [
                <a key="del" onClick={() => setLines((ls) => ls.filter((l) => l.key !== row.key))}>删除</a>,
              ],
            }}
          />
        ) : lines.length ? (
          <Table<EditLine>
            size="small"
            rowKey="key"
            columns={viewColumns}
            dataSource={lines}
            pagination={false}
            scroll={{ x: 900 }}
            summary={() => (
              <Table.Summary.Row style={{ fontWeight: 600, background: '#fafafa' }}>
                <Table.Summary.Cell index={0} colSpan={6}>合计（{lines.length} 项）</Table.Summary.Cell>
                <Table.Summary.Cell index={6} align="right">{fmtMoney(plan?.totalAmount ?? total)}</Table.Summary.Cell>
                <Table.Summary.Cell index={7} />
              </Table.Summary.Row>
            )}
          />
        ) : (
          <Empty description="暂无明细" />
        )}
      </Card>
    </PageContainer>
  );
}
