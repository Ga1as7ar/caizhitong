import { useNavigate } from 'react-router-dom';
import { PageContainer, ProTable, type ProColumns } from '@ant-design/pro-components';
import { Tag, Typography } from 'antd';
import type { DocVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import { hasRole, useUser } from '@/stores/auth';
import { splitRange, toProTableRequest } from '@/utils/proTable';
import { fmtMoney, fmtQty, fmtTime, TXN_LABEL } from '@/utils/format';
import { DOC_STATUS_ENUM, TXN_ENUM } from './enums';

/** 单据列表: 学生只看到自己的(后端强制 mine=true) */
export default function DocumentsPage() {
  const navigate = useNavigate();
  const user = useUser();
  const isStudent = !hasRole(user, 'LAB_ADMIN', 'TEACHER', 'PURCHASER');

  const columns: ProColumns<DocVO>[] = [
    { title: '关键字', dataIndex: 'keyword', hideInTable: true, fieldProps: { placeholder: '单号/用途/备注' } },
    {
      title: '单号',
      dataIndex: 'docNo',
      search: false,
      render: (_, r) => <a onClick={() => navigate(`/stock/documents/${r.id}`)}>{r.docNo}</a>,
    },
    {
      title: '类型',
      dataIndex: 'docType',
      valueType: 'select',
      valueEnum: TXN_ENUM,
      render: (_, r) => <Tag color={TXN_LABEL[r.docType]?.color}>{TXN_LABEL[r.docType]?.text ?? r.docType}</Tag>,
    },
    { title: '状态', dataIndex: 'status', valueType: 'select', valueEnum: DOC_STATUS_ENUM },
    { title: '申请人', dataIndex: 'applicantName', search: false, hideInTable: isStudent },
    { title: '项目号', dataIndex: 'projectNo' },
    { title: '用途', dataIndex: 'usage', search: false, ellipsis: true },
    { title: '数量', dataIndex: 'totalQty', search: false, align: 'right', render: (_, r) => fmtQty(r.totalQty) },
    {
      title: '金额',
      dataIndex: 'totalAmount',
      search: false,
      align: 'right',
      render: (_, r) => <Typography.Text strong>{fmtMoney(r.totalAmount)}</Typography.Text>,
    },
    { title: '时间', dataIndex: 'createdAt', search: false, render: (_, r) => fmtTime(r.createdAt) },
    { title: '时间范围', dataIndex: 'range', valueType: 'dateRange', hideInTable: true },
    { title: '只看我的', dataIndex: 'mine', valueType: 'switch', hideInTable: true, hideInSearch: isStudent },
    {
      title: '操作',
      valueType: 'option',
      render: (_, r) => [<a key="d" onClick={() => navigate(`/stock/documents/${r.id}`)}>详情</a>],
    },
  ];

  return (
    <PageContainer title="我的单据">
      <NoviceTip steps={['按类型/状态/时间筛选单据', '点击单号查看明细', '在详情中下载 PDF 或撤回待审批单']} />
      <ProTable<DocVO>
        rowKey="id"
        columns={columns}
        request={toProTableRequest<DocVO>('/stock/documents', {
          transform: (q) => ({ ...splitRange(q, 'range'), mine: isStudent ? true : q.mine || undefined }),
        })}
        search={{ labelWidth: 'auto' }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        scroll={{ x: 1000 }}
      />
    </PageContainer>
  );
}
