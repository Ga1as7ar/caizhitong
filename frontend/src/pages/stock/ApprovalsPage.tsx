import { useRef, useState } from 'react';
import { PageContainer, ProTable, type ActionType, type ProColumns } from '@ant-design/pro-components';
import { App, Badge, Button, Descriptions, Drawer, Form, Input, Modal, Space, Spin, Table, Typography } from 'antd';
import { CheckOutlined, CloseOutlined } from '@ant-design/icons';
import { api } from '@/api/request';
import type { DocDetailVO, DocVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import { toProTableRequest } from '@/utils/proTable';
import { friendlyMessage } from '@/utils/bizError';
import { DOC_STATUS_LABEL, fmtMoney, fmtQty, fmtTime } from '@/utils/format';

/** 审批(教师/PI): 待审批列表 → 详情抽屉 → 通过/驳回(驳回必填意见) */
export default function ApprovalsPage() {
  const { message } = App.useApp();
  const ref = useRef<ActionType>(null);
  const [detail, setDetail] = useState<DocDetailVO>();
  const [loading, setLoading] = useState(false);
  const [acting, setActing] = useState<'approve' | 'reject'>();
  const [comment, setComment] = useState<string>();
  const [rejectOpen, setRejectOpen] = useState(false);
  const [rejectForm] = Form.useForm<{ comment: string }>();

  const open = async (id: number) => {
    setLoading(true);
    setComment(undefined);
    try {
      setDetail(await api.get<DocDetailVO>(`/stock/documents/${id}`));
    } finally {
      setLoading(false);
    }
  };

  const approve = async (doc: DocVO, c?: string) => {
    setActing('approve');
    try {
      await api.post(`/stock/approvals/${doc.id}/approve`, { comment: c || undefined }, { silent: true });
      message.success(`已通过 ${doc.docNo}, 库存已扣减`);
      setDetail(undefined);
      ref.current?.reload();
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setActing(undefined);
    }
  };

  const reject = async () => {
    if (!detail) return;
    const { comment: c } = await rejectForm.validateFields();
    setActing('reject');
    try {
      await api.post(`/stock/approvals/${detail.id}/reject`, { comment: c }, { silent: true });
      message.success(`已驳回 ${detail.docNo}`);
      setRejectOpen(false);
      setDetail(undefined);
      rejectForm.resetFields();
      ref.current?.reload();
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setActing(undefined);
    }
  };

  const columns: ProColumns<DocVO>[] = [
    { title: '单号', dataIndex: 'docNo', render: (_, r) => <a onClick={() => open(r.id)}>{r.docNo}</a> },
    { title: '申请人', dataIndex: 'applicantName' },
    { title: '项目号', dataIndex: 'projectNo' },
    { title: '用途', dataIndex: 'usage', ellipsis: true },
    { title: '金额', dataIndex: 'totalAmount', align: 'right', render: (_, r) => <Typography.Text strong>{fmtMoney(r.totalAmount)}</Typography.Text> },
    { title: '申请时间', dataIndex: 'createdAt', render: (_, r) => fmtTime(r.createdAt) },
    {
      title: '状态',
      dataIndex: 'status',
      valueType: 'select',
      initialValue: 'PENDING_APPROVAL',
      valueEnum: Object.fromEntries(Object.entries(DOC_STATUS_LABEL).map(([k, v]) => [k, { text: v.text, status: v.status }])),
    },
    {
      title: '操作',
      valueType: 'option',
      render: (_, r) =>
        r.status === 'PENDING_APPROVAL'
          ? [
              <a key="v" onClick={() => open(r.id)}>审批</a>,
              <a key="ok" onClick={() => Modal.confirm({ title: `通过 ${r.docNo}?`, content: `金额 ${fmtMoney(r.totalAmount)}`, onOk: () => approve(r) })}>直接通过</a>,
            ]
          : [<a key="v" onClick={() => open(r.id)}>查看</a>],
    },
  ];

  return (
    <PageContainer title="领用审批">
      <NoviceTip steps={['点击单号查看申请明细', '核对申请人、项目与金额', '通过(自动扣库存)或填写意见驳回']} />
      <ProTable<DocVO>
        rowKey="id"
        actionRef={ref}
        columns={columns}
        request={toProTableRequest<DocVO>('/stock/approvals')}
        search={{ labelWidth: 'auto' }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        scroll={{ x: 900 }}
      />
      <Drawer
        width={Math.min(640, window.innerWidth)}
        open={!!detail || loading}
        title={detail ? `审批 ${detail.docNo}` : '加载中'}
        onClose={() => setDetail(undefined)}
        footer={
          detail?.status === 'PENDING_APPROVAL' && (
            <Space direction="vertical" style={{ width: '100%' }}>
              <Input.TextArea rows={2} placeholder="审批意见(通过时可选)" value={comment} onChange={(e) => setComment(e.target.value)} maxLength={200} />
              <Space style={{ width: '100%', justifyContent: 'flex-end' }}>
                <Button danger icon={<CloseOutlined />} loading={acting === 'reject'} onClick={() => {
                  rejectForm.setFieldValue('comment', comment);
                  setRejectOpen(true);
                }}>驳回</Button>
                <Button type="primary" icon={<CheckOutlined />} loading={acting === 'approve'} onClick={() => approve(detail, comment)}>通过</Button>
              </Space>
            </Space>
          )
        }
      >
        <Spin spinning={loading}>
          {detail && (
            <>
              <Descriptions column={{ xs: 1, sm: 2 }} size="small" bordered>
                <Descriptions.Item label="申请人">{detail.applicantName}</Descriptions.Item>
                <Descriptions.Item label="状态"><Badge status={DOC_STATUS_LABEL[detail.status]?.status} text={DOC_STATUS_LABEL[detail.status]?.text} /></Descriptions.Item>
                <Descriptions.Item label="项目号">{detail.projectNo ?? '-'}</Descriptions.Item>
                <Descriptions.Item label="课程">{detail.courseCode ?? '-'}</Descriptions.Item>
                <Descriptions.Item label="用途" span={2}>{detail.usage ?? '-'}</Descriptions.Item>
                <Descriptions.Item label="金额"><Typography.Text strong type="danger">{fmtMoney(detail.totalAmount)}</Typography.Text></Descriptions.Item>
                <Descriptions.Item label="申请时间">{fmtTime(detail.createdAt)}</Descriptions.Item>
                {detail.remark && <Descriptions.Item label="备注" span={2}>{detail.remark}</Descriptions.Item>}
                {detail.approverName && <Descriptions.Item label="审批人">{detail.approverName}</Descriptions.Item>}
                {detail.approveComment && <Descriptions.Item label="审批意见">{detail.approveComment}</Descriptions.Item>}
              </Descriptions>
              <Typography.Title level={5} style={{ marginTop: 16 }}>申请明细</Typography.Title>
              {detail.pendingLines?.length ? (
                <Table
                  size="small"
                  rowKey={(_, i) => String(i)}
                  pagination={false}
                  dataSource={detail.pendingLines}
                  columns={[
                    { title: '材料', dataIndex: 'itemName' },
                    { title: '批次', dataIndex: 'batchId', render: (v?: number) => (v ? `#${v}` : '自动') },
                    { title: '数量', dataIndex: 'qty', render: (v: number) => fmtQty(v) },
                    { title: '单价', dataIndex: 'unitPrice', render: (v: number) => fmtMoney(v) },
                    { title: '金额', dataIndex: 'amount', render: (v: number) => fmtMoney(v) },
                  ]}
                />
              ) : (
                <Table
                  size="small"
                  rowKey="id"
                  pagination={false}
                  dataSource={detail.lines}
                  columns={[
                    { title: '材料', dataIndex: 'itemName' },
                    { title: '批次', dataIndex: 'batchCode' },
                    { title: '数量', render: (_, t) => fmtQty(t.qty, t.unit) },
                    { title: '金额', dataIndex: 'amount', render: (v: number) => fmtMoney(v) },
                  ]}
                />
              )}
            </>
          )}
        </Spin>
      </Drawer>
      <Modal title="驳回申请" open={rejectOpen} onCancel={() => setRejectOpen(false)} onOk={reject} okButtonProps={{ danger: true, loading: acting === 'reject' }} okText="确认驳回">
        <Form form={rejectForm} layout="vertical">
          <Form.Item name="comment" label="驳回意见" rules={[{ required: true, whitespace: true, message: '驳回时必须填写意见' }]}>
            <Input.TextArea rows={3} maxLength={200} placeholder="请说明驳回原因, 申请人会收到通知" />
          </Form.Item>
        </Form>
      </Modal>
    </PageContainer>
  );
}
