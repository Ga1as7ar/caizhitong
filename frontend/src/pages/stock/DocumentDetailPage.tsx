import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { PageContainer } from '@ant-design/pro-components';
import { App, Badge, Button, Card, Descriptions, Grid, List, Popconfirm, Result, Space, Spin, Table, Tag, Typography } from 'antd';
import { FilePdfOutlined, PaperClipOutlined, RollbackOutlined } from '@ant-design/icons';
import { api, ApiError, authUrl } from '@/api/request';
import type { DocDetailVO, TxnVO } from '@/api/types';
import { useUser } from '@/stores/auth';
import { friendlyMessage } from '@/utils/bizError';
import { DOC_STATUS_LABEL, fmtMoney, fmtQty, fmtTime, TXN_LABEL } from '@/utils/format';

/** 单据详情: 头信息 + 明细 + 下载 PDF + 待审批时撤回(移动端适配) */
export default function DocumentDetailPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const user = useUser();
  const { message } = App.useApp();
  const screens = Grid.useBreakpoint();
  const mobile = !screens.md;
  const [doc, setDoc] = useState<DocDetailVO>();
  const [loading, setLoading] = useState(true);
  const [err, setErr] = useState<string>();
  const [cancelling, setCancelling] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setDoc(await api.get<DocDetailVO>(`/stock/documents/${id}`, undefined, { silent: true }));
      setErr(undefined);
    } catch (e) {
      setErr(e instanceof ApiError ? e.message : '加载失败');
    } finally {
      setLoading(false);
    }
  }, [id]);

  useEffect(() => {
    load();
  }, [load]);

  const cancel = async () => {
    setCancelling(true);
    try {
      await api.post(`/stock/documents/${id}/cancel`, undefined, { silent: true });
      message.success('已撤回');
      load();
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setCancelling(false);
    }
  };

  if (loading && !doc) return <Spin style={{ display: 'block', padding: 80 }} />;
  if (err || !doc) {
    return <Result status="404" title="单据不存在或无权查看" subTitle={err} extra={<Button onClick={() => navigate(-1)}>返回</Button>} />;
  }

  const st = DOC_STATUS_LABEL[doc.status];
  const canCancel = doc.status === 'PENDING_APPROVAL' && doc.applicantId === user?.id;

  const actions = (
    <Space wrap style={mobile ? { width: '100%' } : undefined}>
      <Button type="primary" icon={<FilePdfOutlined />} href={authUrl(`/documents/${doc.id}/pdf`)} target="_blank" size={mobile ? 'large' : 'middle'} block={mobile}>
        下载 PDF
      </Button>
      {canCancel && (
        <Popconfirm title="确认撤回该领用申请?" onConfirm={cancel}>
          <Button danger icon={<RollbackOutlined />} loading={cancelling} size={mobile ? 'large' : 'middle'} block={mobile}>撤回申请</Button>
        </Popconfirm>
      )}
    </Space>
  );

  return (
    <PageContainer title={`单据 ${doc.docNo}`} onBack={() => navigate(-1)} extra={!mobile && actions}>
      <Card size="small" style={{ marginBottom: 12 }}>
        <Descriptions column={{ xs: 1, sm: 2, lg: 3 }} size="small">
          <Descriptions.Item label="类型"><Tag color={TXN_LABEL[doc.docType]?.color}>{TXN_LABEL[doc.docType]?.text}</Tag></Descriptions.Item>
          <Descriptions.Item label="状态"><Badge status={st?.status} text={st?.text} /></Descriptions.Item>
          <Descriptions.Item label="申请人">{doc.applicantName}</Descriptions.Item>
          {doc.projectNo && <Descriptions.Item label="项目号">{doc.projectNo}</Descriptions.Item>}
          {doc.courseCode && <Descriptions.Item label="课程">{doc.courseCode}</Descriptions.Item>}
          {doc.semesterCode && <Descriptions.Item label="学期">{doc.semesterCode}</Descriptions.Item>}
          {doc.usage && <Descriptions.Item label="用途">{doc.usage}</Descriptions.Item>}
          {doc.supplierName && <Descriptions.Item label="供应商">{doc.supplierName}</Descriptions.Item>}
          <Descriptions.Item label="数量合计">{fmtQty(doc.totalQty)}</Descriptions.Item>
          <Descriptions.Item label="金额合计"><Typography.Text strong>{fmtMoney(doc.totalAmount)}</Typography.Text></Descriptions.Item>
          <Descriptions.Item label="来源">{doc.source === 'SCAN' ? '扫码' : doc.source === 'IMPORT' ? 'Excel 导入' : '手工'}</Descriptions.Item>
          <Descriptions.Item label="时间">{fmtTime(doc.createdAt)}</Descriptions.Item>
          {doc.approverName && <Descriptions.Item label="审批人">{doc.approverName} · {fmtTime(doc.approvedAt)}</Descriptions.Item>}
          {doc.approveComment && <Descriptions.Item label="审批意见">{doc.approveComment}</Descriptions.Item>}
          {doc.remark && <Descriptions.Item label="备注">{doc.remark}</Descriptions.Item>}
        </Descriptions>
        {doc.attachments?.length > 0 && (
          <Space wrap style={{ marginTop: 8 }}>
            {doc.attachments.map((f, i) => (
              <Button key={f} size="small" icon={<PaperClipOutlined />} href={authUrl(`/files/${f}/download`, { inline: true })} target="_blank">
                附件 {i + 1}
              </Button>
            ))}
          </Space>
        )}
      </Card>

      <Card size="small" title={doc.status === 'PENDING_APPROVAL' ? '申请明细(待审批, 尚未扣库存)' : '明细'}>
        {doc.status === 'PENDING_APPROVAL' && doc.pendingLines?.length ? (
          <Table
            size="small"
            rowKey={(_, i) => String(i)}
            pagination={false}
            dataSource={doc.pendingLines}
            scroll={{ x: 500 }}
            columns={[
              { title: '材料', dataIndex: 'itemName' },
              { title: '数量', dataIndex: 'qty', render: (v: number) => fmtQty(v) },
              { title: '单价', dataIndex: 'unitPrice', render: (v: number) => fmtMoney(v) },
              { title: '金额', dataIndex: 'amount', render: (v: number) => fmtMoney(v) },
            ]}
          />
        ) : mobile ? (
          <List<TxnVO>
            dataSource={doc.lines}
            renderItem={(t) => (
              <List.Item>
                <List.Item.Meta
                  title={`${t.itemName} ×${fmtQty(t.qty, t.unit)}`}
                  description={`批次 ${t.batchCode} · ${fmtMoney(t.amount)}${t.returnedQty ? ` · 已还 ${fmtQty(t.returnedQty, t.unit)}` : ''}`}
                />
              </List.Item>
            )}
          />
        ) : (
          <Table<TxnVO>
            size="small"
            rowKey="id"
            pagination={false}
            dataSource={doc.lines}
            columns={[
              { title: '材料编码', dataIndex: 'itemCode' },
              { title: '材料', dataIndex: 'itemName' },
              { title: '批次', dataIndex: 'batchCode' },
              { title: '数量', render: (_, t) => fmtQty(t.qty, t.unit) },
              { title: '单价', dataIndex: 'unitPrice', render: (v: number) => fmtMoney(v) },
              { title: '金额', dataIndex: 'amount', render: (v: number) => fmtMoney(v) },
              { title: '结存', dataIndex: 'balanceAfter', render: (v: number, t) => fmtQty(v, t.unit) },
              ...(doc.docType === 'OUT'
                ? [{ title: '已归还', dataIndex: 'returnedQty', render: (v: number, t: TxnVO) => fmtQty(v, t.unit) }]
                : []),
              { title: '备注', dataIndex: 'remark' },
            ]}
          />
        )}
      </Card>
      {mobile && <div style={{ position: 'sticky', bottom: 0, background: '#fff', padding: 12, marginTop: 12, borderRadius: 8 }}>{actions}</div>}
    </PageContainer>
  );
}
