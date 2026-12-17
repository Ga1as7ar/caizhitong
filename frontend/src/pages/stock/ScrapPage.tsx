import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageContainer } from '@ant-design/pro-components';
import { App, Button, Card, Form, Input, InputNumber, Result, Select, Space, Table, Tag } from 'antd';
import { DeleteOutlined, PlusOutlined } from '@ant-design/icons';
import { api, authUrl } from '@/api/request';
import type { BatchVO, DocDetailVO, PageResult, ScrapReq } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import ItemSelect from '@/components/shared/ItemSelect';
import FileUpload from '@/components/shared/FileUpload';
import { friendlyMessage } from '@/utils/bizError';
import { fmtMoney, fmtQty } from '@/utils/format';

interface Line {
  batch: BatchVO;
  qty: number;
  remark?: string;
}

const REASONS = ['过期失效', '变质/污染', '破损', '标签不清', '实验事故'];

/** 报废: 选材料 → 选批次 → 数量/原因/拍照 → 提交 */
export default function ScrapPage() {
  const { message } = App.useApp();
  const navigate = useNavigate();
  const [itemId, setItemId] = useState<number>();
  const [batches, setBatches] = useState<BatchVO[]>([]);
  const [batchId, setBatchId] = useState<number>();
  const [lines, setLines] = useState<Line[]>([]);
  const [form] = Form.useForm<{ reason: string; attachments?: number[] }>();
  const [submitting, setSubmitting] = useState(false);
  const [doc, setDoc] = useState<DocDetailVO>();

  useEffect(() => {
    setBatchId(undefined);
    if (!itemId) {
      setBatches([]);
      return;
    }
    api.get<PageResult<BatchVO>>('/batches', { itemId, status: 'ACTIVE', size: 100 })
      .then((r) => setBatches(r.records))
      .catch(() => setBatches([]));
  }, [itemId]);

  const addLine = () => {
    const b = batches.find((x) => x.id === batchId);
    if (!b) return;
    if (lines.some((l) => l.batch.id === b.id)) {
      message.info('该批次已在列表中');
      return;
    }
    setLines([...lines, { batch: b, qty: b.quantity }]);
    setBatchId(undefined);
  };

  const submit = async () => {
    const v = await form.validateFields();
    if (!lines.length) {
      message.warning('请先添加要报废的批次');
      return;
    }
    if (lines.some((l) => !(l.qty > 0) || l.qty > l.batch.quantity)) {
      message.error('报废数量需大于 0 且不超过批次余量');
      return;
    }
    const body: ScrapReq = {
      reason: v.reason,
      attachments: v.attachments?.length ? v.attachments : undefined,
      lines: lines.map((l) => ({ batchId: l.batch.id, qty: l.qty, remark: l.remark })),
    };
    setSubmitting(true);
    try {
      setDoc(await api.post<DocDetailVO>('/stock/scrap', body, { silent: true }));
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setSubmitting(false);
    }
  };

  if (doc) {
    return (
      <PageContainer title="报废">
        <Card>
          <Result
            status="success"
            title="报废完成"
            subTitle={`单号 ${doc.docNo} · 金额 ${fmtMoney(doc.totalAmount)}`}
            extra={[
              <Button key="pdf" type="primary" href={authUrl(`/documents/${doc.id}/pdf`)} target="_blank">下载报废单 PDF</Button>,
              <Button key="detail" onClick={() => navigate(`/stock/documents/${doc.id}`)}>查看单据</Button>,
              <Button key="again" onClick={() => { setDoc(undefined); setLines([]); form.resetFields(); }}>继续报废</Button>,
            ]}
          />
        </Card>
      </PageContainer>
    );
  }

  return (
    <PageContainer title="报废">
      <NoviceTip steps={['选择材料并添加要报废的批次', '填写报废数量', '选择原因并拍照留证', '提交报废']} />
      <Card title="报废明细" size="small" style={{ marginBottom: 16 }}>
        <Space wrap style={{ marginBottom: 12 }}>
          <ItemSelect style={{ width: 320 }} value={itemId} onChange={(id) => setItemId(id)} />
          <Select<number>
            style={{ width: 360 }}
            placeholder={itemId ? '选择在库批次' : '请先选择材料'}
            disabled={!itemId}
            value={batchId}
            onChange={setBatchId}
            notFoundContent="该材料没有在库批次"
            options={batches.map((b) => ({
              value: b.id,
              label: `${b.batchCode} · 余 ${fmtQty(b.quantity, b.unit)}${b.expireDate ? ` · 至 ${b.expireDate}` : ''}`,
            }))}
          />
          <Button type="primary" icon={<PlusOutlined />} disabled={!batchId} onClick={addLine}>添加</Button>
        </Space>
        <Table<Line>
          rowKey={(l) => l.batch.id}
          size="small"
          pagination={false}
          dataSource={lines}
          scroll={{ x: 760 }}
          columns={[
            { title: '材料', render: (_, l) => `${l.batch.itemName} (${l.batch.itemCode})` },
            { title: '批次', render: (_, l) => l.batch.batchCode },
            {
              title: '有效期',
              render: (_, l) =>
                l.batch.expireDate ? (
                  <Tag color={l.batch.expireDate < new Date().toISOString().slice(0, 10) ? 'red' : 'default'}>{l.batch.expireDate}</Tag>
                ) : '-',
            },
            { title: '余量', render: (_, l) => fmtQty(l.batch.quantity, l.batch.unit) },
            {
              title: '报废数量',
              width: 150,
              render: (_, l, i) => (
                <InputNumber min={0.001} max={l.batch.quantity} precision={3} value={l.qty} style={{ width: 130 }}
                  onChange={(v) => setLines(lines.map((x, j) => (j === i ? { ...x, qty: Number(v ?? 0) } : x)))} />
              ),
            },
            {
              title: '备注',
              render: (_, l, i) => (
                <Input value={l.remark} maxLength={100}
                  onChange={(e) => setLines(lines.map((x, j) => (j === i ? { ...x, remark: e.target.value } : x)))} />
              ),
            },
            {
              title: '',
              width: 50,
              render: (_, _l, i) => (
                <Button type="text" danger icon={<DeleteOutlined />} aria-label="删除" onClick={() => setLines(lines.filter((_x, j) => j !== i))} />
              ),
            },
          ]}
        />
      </Card>
      <Card title="报废信息" size="small">
        <Form form={form} layout="vertical" style={{ maxWidth: 600 }}>
          <Form.Item name="reason" label="报废原因" rules={[{ required: true, whitespace: true, message: '请填写报废原因' }]}>
            <Input
              placeholder="选择或输入原因"
              maxLength={200}
              addonAfter={
                <Select style={{ width: 120 }} placeholder="常用" value={null} onChange={(v: string) => form.setFieldValue('reason', v)}
                  options={REASONS.map((r) => ({ value: r, label: r }))} />
              }
            />
          </Form.Item>
          <Form.Item name="attachments" label="拍照留证">
            <FileUpload bizType="SCRAP_PHOTO" photo max={5} />
          </Form.Item>
          <Button type="primary" danger size="large" loading={submitting} onClick={submit}>提交报废</Button>
        </Form>
      </Card>
    </PageContainer>
  );
}
