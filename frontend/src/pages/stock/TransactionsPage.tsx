import { useNavigate, useSearchParams } from 'react-router-dom';
import { PageContainer, ProTable, type ProColumns } from '@ant-design/pro-components';
import { Tag, Typography } from 'antd';
import type { TxnVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import ItemSelect from '@/components/shared/ItemSelect';
import ProjectSelect from '@/components/shared/ProjectSelect';
import UserSelect from '@/components/shared/UserSelect';
import { hasRole, useUser } from '@/stores/auth';
import { splitRange, toProTableRequest } from '@/utils/proTable';
import { fmtMoney, fmtQty, fmtTime, TXN_LABEL } from '@/utils/format';
import { TXN_ENUM } from './enums';

/** 流水查询: "谁 / 何时 / 领多少 / 用于什么" 一页可查 */
export default function TransactionsPage() {
  const navigate = useNavigate();
  const user = useUser();
  const [sp] = useSearchParams();
  const isStudent = !hasRole(user, 'LAB_ADMIN', 'TEACHER', 'PURCHASER');
  const initItem = sp.get('itemId') ? Number(sp.get('itemId')) : undefined;

  const columns: ProColumns<TxnVO>[] = [
    { title: '时间', dataIndex: 'createTime', search: false, width: 150, render: (_, r) => fmtTime(r.createTime) },
    { title: '时间范围', dataIndex: 'range', valueType: 'dateRange', hideInTable: true },
    {
      title: '谁',
      dataIndex: 'userId',
      hideInSearch: isStudent,
      render: (_, r) => r.userName,
      renderFormItem: () => <UserSelect />,
    },
    {
      title: '类型',
      dataIndex: 'txnType',
      valueType: 'select',
      valueEnum: TXN_ENUM,
      width: 90,
      render: (_, r) => <Tag color={TXN_LABEL[r.txnType]?.color}>{TXN_LABEL[r.txnType]?.text ?? r.txnType}</Tag>,
    },
    {
      title: '材料',
      dataIndex: 'itemId',
      initialValue: initItem,
      render: (_, r) => (
        <a onClick={() => navigate(`/materials/${r.itemId}`)}>
          {r.itemName} <Typography.Text type="secondary" style={{ fontSize: 12 }}>{r.itemCode}</Typography.Text>
        </a>
      ),
      renderFormItem: () => <ItemSelect />,
    },
    { title: '批次', dataIndex: 'batchCode', search: false },
    {
      title: '数量',
      dataIndex: 'qty',
      search: false,
      align: 'right',
      render: (_, r) => (
        <Typography.Text strong type={r.txnType === 'OUT' || r.txnType === 'SCRAP' ? 'danger' : 'success'}>
          {r.txnType === 'OUT' || r.txnType === 'SCRAP' ? '-' : r.txnType === 'ADJUST' ? '' : '+'}
          {fmtQty(r.qty, r.unit)}
        </Typography.Text>
      ),
    },
    { title: '金额', dataIndex: 'amount', search: false, align: 'right', render: (_, r) => fmtMoney(r.amount) },
    {
      title: '项目号',
      dataIndex: 'projectNo',
      renderFormItem: () => <ProjectSelect />,
    },
    { title: '用途', dataIndex: 'usage', search: false, ellipsis: true },
    { title: '学期', dataIndex: 'semesterCode', hideInTable: true },
    { title: '结存', dataIndex: 'balanceAfter', search: false, align: 'right', render: (_, r) => fmtQty(r.balanceAfter, r.unit) },
    {
      title: '单号',
      dataIndex: 'docNo',
      search: false,
      render: (_, r) => <a onClick={() => navigate(`/stock/documents/${r.docId}`)}>{r.docNo}</a>,
    },
  ];

  return (
    <PageContainer title="流水查询">
      <NoviceTip steps={['选择人员/材料/项目/时间等条件', '点击查询', '点击单号查看完整单据']} />
      <ProTable<TxnVO>
        rowKey="id"
        columns={columns}
        request={toProTableRequest<TxnVO>('/stock/transactions', {
          transform: (q) => ({ ...splitRange(q, 'range'), mine: isStudent ? true : undefined }),
        })}
        search={{ labelWidth: 'auto', defaultCollapsed: false }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        scroll={{ x: 1300 }}
      />
    </PageContainer>
  );
}
