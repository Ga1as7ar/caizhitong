import { useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { PageContainer } from '@ant-design/pro-components';
import { Button, Card, Descriptions, Result, Space, Spin, Table, Tag, Typography } from 'antd';
import { FileTextOutlined, HistoryOutlined, QrcodeOutlined } from '@ant-design/icons';
import { api, ApiError, authUrl } from '@/api/request';
import type { BatchVO, ItemDetailVO, PageResult, TxnVO } from '@/api/types';
import QrImageModal from '@/components/stock/QrImageModal';
import { hasRole, useUser } from '@/stores/auth';
import { BATCH_STATUS_LABEL, fmtMoney, fmtQty, fmtTime, TXN_LABEL } from '@/utils/format';
import StockTag, { expireInfo } from '@/components/stock/StockTag';

/** 材料详情: 基本信息 + 批次列表 + 最近流水 */
export default function MaterialDetailPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const user = useUser();
  const canSeeTxn = hasRole(user, 'STUDENT');
  const [item, setItem] = useState<ItemDetailVO>();
  const [txns, setTxns] = useState<TxnVO[]>([]);
  const [loading, setLoading] = useState(true);
  const [err, setErr] = useState<string>();
  const [qr, setQr] = useState<{ title: string; src: string; lines: string[] }>();

  useEffect(() => {
    setLoading(true);
    api.get<ItemDetailVO>(`/items/${id}`, undefined, { silent: true })
      .then((d) => { setItem(d); setErr(undefined); })
      .catch((e) => setErr(e instanceof ApiError ? e.message : '加载失败'))
      .finally(() => setLoading(false));
    if (canSeeTxn) {
      api.get<PageResult<TxnVO>>('/stock/transactions', { itemId: id, page: 1, size: 10 }, { silent: true })
        .then((r) => setTxns(r.records))
        .catch(() => setTxns([]));
    }
  }, [id, canSeeTxn]);

  if (loading) return <Spin style={{ display: 'block', padding: 80 }} />;
  if (err || !item) return <Result status="404" title="材料不存在" subTitle={err} extra={<Button onClick={() => navigate('/materials')}>返回目录</Button>} />;

  return (
    <PageContainer
      title={item.name}
      subTitle={item.code}
      onBack={() => navigate(-1)}
      tags={[
        ...(item.hazardous ? [<Tag key="h" color="volcano">危化品</Tag>] : []),
        ...(!item.enabled ? [<Tag key="e">已停用</Tag>] : []),
      ]}
      extra={
        <Space wrap>
          <Button icon={<QrcodeOutlined />} onClick={() => setQr({ title: item.name, src: authUrl(`/items/${item.id}/qrcode`, { size: 300 }), lines: [`编码 ${item.code}`] })}>
            材料二维码
          </Button>
          {item.manualFileId && (
            <Button icon={<FileTextOutlined />} href={authUrl(`/files/${item.manualFileId}/download`, { inline: true })} target="_blank">说明书</Button>
          )}
          {canSeeTxn && <Button icon={<HistoryOutlined />} onClick={() => navigate(`/stock/transactions?itemId=${item.id}`)}>全部流水</Button>}
        </Space>
      }
    >
      <Card size="small" style={{ marginBottom: 12 }}>
        <Descriptions column={{ xs: 1, sm: 2, lg: 3 }} size="small">
          <Descriptions.Item label="类目">{item.categoryPath}</Descriptions.Item>
          <Descriptions.Item label="品牌">{item.brand ?? '-'}</Descriptions.Item>
          <Descriptions.Item label="型号">{item.model ?? '-'}</Descriptions.Item>
          <Descriptions.Item label="规格">{item.spec ?? '-'}</Descriptions.Item>
          <Descriptions.Item label="单位">{item.unit}</Descriptions.Item>
          <Descriptions.Item label="单价">{fmtMoney(item.unitPrice)}</Descriptions.Item>
          <Descriptions.Item label="总库存"><StockTag item={item} /></Descriptions.Item>
          <Descriptions.Item label="安全库存">{fmtQty(item.safeStock, item.unit)}</Descriptions.Item>
          <Descriptions.Item label="货位">{item.location ?? '-'}</Descriptions.Item>
          <Descriptions.Item label="默认供应商">{item.supplierName ?? '-'}</Descriptions.Item>
          <Descriptions.Item label="更新时间">{fmtTime(item.updatedAt)}</Descriptions.Item>
          {item.ext && Object.entries(item.ext).map(([k, v]) => (
            <Descriptions.Item key={k} label={k}>{typeof v === 'object' ? JSON.stringify(v) : String(v)}</Descriptions.Item>
          ))}
        </Descriptions>
        {item.imageFileId && (
          <img src={authUrl(`/files/${item.imageFileId}/download`, { inline: true })} alt={item.name} style={{ maxWidth: 200, maxHeight: 160, marginTop: 8, borderRadius: 8 }} />
        )}
      </Card>

      <Card size="small" title={`批次 (${item.batches?.length ?? 0})`} style={{ marginBottom: 12 }}>
        <Table<BatchVO>
          size="small"
          rowKey="id"
          dataSource={item.batches}
          pagination={(item.batches?.length ?? 0) > 10 ? { pageSize: 10 } : false}
          scroll={{ x: 800 }}
          columns={[
            { title: '批次号', dataIndex: 'batchCode' },
            { title: '余量', render: (_, b) => `${fmtQty(b.quantity)} / ${fmtQty(b.initialQuantity, b.unit)}` },
            { title: '单价', dataIndex: 'unitPrice', render: (v: number) => fmtMoney(v) },
            {
              title: '有效期',
              dataIndex: 'expireDate',
              render: (v?: string) => {
                const e = expireInfo(v);
                return e.color ? <Tag color={e.color}>{e.text}</Tag> : e.text;
              },
            },
            { title: '货位', dataIndex: 'location' },
            { title: '供应商', dataIndex: 'supplierName' },
            { title: '状态', dataIndex: 'status', render: (v: string) => <Tag>{BATCH_STATUS_LABEL[v]?.text ?? v}</Tag> },
            {
              title: '',
              render: (_, b) => (
                <a onClick={() => setQr({ title: item.name, src: authUrl(`/labels/batch/${b.id}.png`, { size: 300 }), lines: [`批次 ${b.batchCode}`, ...(b.expireDate ? [`有效期至 ${b.expireDate}`] : [])] })}>
                  <QrcodeOutlined />
                </a>
              ),
            },
          ]}
        />
      </Card>

      {canSeeTxn && (
        <Card size="small" title="最近流水">
          <Table<TxnVO>
            size="small"
            rowKey="id"
            dataSource={txns}
            pagination={false}
            scroll={{ x: 800 }}
            columns={[
              { title: '时间', dataIndex: 'createTime', render: (v: string) => fmtTime(v) },
              { title: '类型', dataIndex: 'txnType', render: (v: string) => <Tag color={TXN_LABEL[v]?.color}>{TXN_LABEL[v]?.text}</Tag> },
              { title: '人员', dataIndex: 'userName' },
              { title: '数量', render: (_, t) => fmtQty(t.qty, t.unit) },
              { title: '项目', dataIndex: 'projectNo' },
              { title: '用途', dataIndex: 'usage', ellipsis: true },
              { title: '单号', render: (_, t) => <a onClick={() => navigate(`/stock/documents/${t.docId}`)}>{t.docNo}</a> },
            ]}
          />
          {txns.length === 0 && <Typography.Text type="secondary">暂无流水</Typography.Text>}
        </Card>
      )}
      <QrImageModal open={!!qr} onClose={() => setQr(undefined)} title={qr?.title ?? ''} src={qr?.src} lines={qr?.lines} />
    </PageContainer>
  );
}
