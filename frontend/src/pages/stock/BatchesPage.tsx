import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageContainer, ProTable, type ProColumns } from '@ant-design/pro-components';
import { Button, Tag, Typography } from 'antd';
import { PrinterOutlined, QrcodeOutlined } from '@ant-design/icons';
import { authUrl } from '@/api/request';
import type { BatchVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import ItemSelect from '@/components/shared/ItemSelect';
import QrImageModal from '@/components/stock/QrImageModal';
import { EXPIRE_WARN_DAYS, expireInfo } from '@/components/stock/StockTag';
import { hasRole, useUser } from '@/stores/auth';
import { toProTableRequest } from '@/utils/proTable';
import { fmtMoney, fmtQty, fmtTime } from '@/utils/format';
import { BATCH_STATUS_ENUM } from './enums';

/** 批次列表: 有效期临近高亮, 查看/打印批次二维码 */
export default function BatchesPage() {
  const navigate = useNavigate();
  const user = useUser();
  const canPrint = hasRole(user, 'LAB_ADMIN');
  const [qr, setQr] = useState<BatchVO>();
  const [selected, setSelected] = useState<number[]>([]);

  const columns: ProColumns<BatchVO>[] = [
    { title: '关键字', dataIndex: 'keyword', hideInTable: true, fieldProps: { placeholder: '批次号/条码/材料' } },
    { title: '批次号', dataIndex: 'batchCode', search: false, copyable: true },
    {
      title: '材料',
      dataIndex: 'itemId',
      render: (_, r) => <a onClick={() => navigate(`/materials/${r.itemId}`)}>{r.itemName}</a>,
      renderFormItem: () => <ItemSelect />,
    },
    { title: '编码', dataIndex: 'itemCode', search: false },
    {
      title: '余量',
      dataIndex: 'quantity',
      search: false,
      align: 'right',
      render: (_, r) => (
        <span>
          <Typography.Text strong>{fmtQty(r.quantity)}</Typography.Text>
          <Typography.Text type="secondary"> / {fmtQty(r.initialQuantity, r.unit)}</Typography.Text>
        </span>
      ),
    },
    { title: '单价', dataIndex: 'unitPrice', search: false, align: 'right', render: (_, r) => fmtMoney(r.unitPrice) },
    { title: '生产日期', dataIndex: 'productionDate', search: false },
    {
      title: '有效期',
      dataIndex: 'expireDate',
      search: false,
      sorter: false,
      render: (_, r) => {
        const e = expireInfo(r.expireDate);
        return e.color ? <Tag color={e.color}>{e.text}</Tag> : e.text;
      },
    },
    { title: '到期早于', dataIndex: 'expireBefore', valueType: 'date', hideInTable: true },
    { title: '货位', dataIndex: 'location', search: false },
    { title: '供应商', dataIndex: 'supplierName', search: false, ellipsis: true },
    { title: '状态', dataIndex: 'status', valueType: 'select', valueEnum: BATCH_STATUS_ENUM, initialValue: 'ACTIVE' },
    { title: '入库时间', dataIndex: 'createdAt', search: false, render: (_, r) => fmtTime(r.createdAt) },
    {
      title: '操作',
      valueType: 'option',
      fixed: 'right',
      width: 80,
      render: (_, r) => [<a key="qr" onClick={() => setQr(r)}><QrcodeOutlined /> 二维码</a>],
    },
  ];

  return (
    <PageContainer title="库存批次">
      <NoviceTip steps={['按材料/状态/到期日筛选', '橙色=30 天内到期, 红色=已过期', '点击“二维码”查看或打印批次标签']} />
      <ProTable<BatchVO>
        rowKey="id"
        columns={columns}
        request={toProTableRequest<BatchVO>('/batches')}
        rowClassName={(r) => {
          const d = expireInfo(r.expireDate).days;
          return d !== undefined && d <= EXPIRE_WARN_DAYS && r.status === 'ACTIVE' ? 'czt-row-warn' : '';
        }}
        rowSelection={canPrint ? { selectedRowKeys: selected, onChange: (k) => setSelected(k as number[]) } : undefined}
        toolBarRender={() =>
          canPrint
            ? [
                <Button
                  key="print"
                  icon={<PrinterOutlined />}
                  disabled={!selected.length}
                  href={selected.length ? authUrl('/labels/batches.pdf', { ids: selected.join(','), layout: 'A4_3x8' }) : undefined}
                  target="_blank"
                >
                  打印选中标签 ({selected.length})
                </Button>,
              ]
            : []
        }
        search={{ labelWidth: 'auto' }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        scroll={{ x: 1400 }}
      />
      <style>{'.czt-row-warn > td { background: #fff7e6 !important; }'}</style>
      <QrImageModal
        open={!!qr}
        onClose={() => setQr(undefined)}
        title={qr ? `${qr.itemName}` : ''}
        src={qr ? authUrl(`/labels/batch/${qr.id}.png`, { size: 300 }) : undefined}
        lines={qr ? [`批次 ${qr.batchCode}`, ...(qr.expireDate ? [`有效期至 ${qr.expireDate}`] : []), ...(qr.location ? [`货位 ${qr.location}`] : [])] : []}
      />
    </PageContainer>
  );
}
