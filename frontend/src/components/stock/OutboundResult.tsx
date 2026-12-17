import { Button, Descriptions, Result, Space, Table } from 'antd';
import { FilePdfOutlined, ScanOutlined, UnorderedListOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { authUrl } from '@/api/request';
import { fmtMoney, fmtQty, fmtTime } from '@/utils/format';
import type { OutboundOutcome } from './OutboundCheckout';

/** 领用结果页: 已出库 / 待审批 / 离线暂存 */
export default function OutboundResult({ outcome, onContinue, continueText = '继续扫码领用' }: {
  outcome: OutboundOutcome;
  onContinue: () => void;
  continueText?: string;
}) {
  const navigate = useNavigate();
  if (outcome.queued) {
    return (
      <Result
        status="info"
        title="已暂存, 联网后自动提交"
        subTitle={`${outcome.task.summary} · 暂存于 ${fmtTime(outcome.task.createdAt)}。可在"待同步"中查看进度。`}
        extra={<Button type="primary" size="large" icon={<ScanOutlined />} onClick={onContinue}>{continueText}</Button>}
      />
    );
  }
  const d = outcome.doc;
  const pending = d.status === 'PENDING_APPROVAL';
  const rows = pending
    ? (d.pendingLines ?? []).map((p, i) => ({ key: i, name: p.itemName, qty: fmtQty(p.qty), amount: p.amount }))
    : d.lines.map((t) => ({ key: t.id, name: `${t.itemName} (${t.batchCode})`, qty: fmtQty(t.qty, t.unit), amount: t.amount }));
  return (
    <Result
      style={{ padding: '24px 0' }}
      status={pending ? 'warning' : 'success'}
      title={pending ? '已提交, 等待老师审批' : '领用成功, 已出库'}
      subTitle={`单号 ${d.docNo}`}
      extra={
        <Space direction="vertical" style={{ width: '100%', maxWidth: 420 }}>
          <Button
            type="primary"
            size="large"
            block
            icon={<FilePdfOutlined />}
            href={authUrl(`/documents/${d.id}/pdf`)}
            target="_blank"
          >
            下载领用单 PDF
          </Button>
          <Space style={{ width: '100%' }} styles={{ item: { flex: 1 } }}>
            <Button size="large" block icon={<ScanOutlined />} onClick={onContinue}>{continueText}</Button>
            <Button size="large" block icon={<UnorderedListOutlined />} onClick={() => navigate(`/stock/documents/${d.id}`)}>查看单据</Button>
          </Space>
        </Space>
      }
    >
      <Descriptions size="small" column={1} bordered>
        <Descriptions.Item label="项目号">{d.projectNo ?? '-'}</Descriptions.Item>
        <Descriptions.Item label="用途">{d.usage ?? '-'}</Descriptions.Item>
        <Descriptions.Item label="金额">{fmtMoney(d.totalAmount)}</Descriptions.Item>
      </Descriptions>
      <Table
        size="small"
        style={{ marginTop: 12 }}
        pagination={false}
        dataSource={rows}
        columns={[
          { title: '材料', dataIndex: 'name' },
          { title: '数量', dataIndex: 'qty', width: 76, onHeaderCell: () => ({ style: { whiteSpace: 'nowrap' } }) },
          { title: '金额', dataIndex: 'amount', width: 90, align: 'right', render: (v: number) => fmtMoney(v) },
        ]}
      />
    </Result>
  );
}
