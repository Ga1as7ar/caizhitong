import { useRef } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageContainer, ProTable } from '@ant-design/pro-components';
import type { ActionType, ProColumns } from '@ant-design/pro-components';
import { Badge, Button, Typography } from 'antd';
import { PlusOutlined, PaperClipOutlined } from '@ant-design/icons';
import type { PurchasePlanVO, PurchaseStatus } from '@/api/types';
import { hasRole, useUser } from '@/stores/auth';
import { fmtMoney, fmtTime } from '@/utils/format';
import { pageRequest } from '@/utils/proTableInsight';
import NoviceTip from '@/components/shared/NoviceTip';
import { PURCHASE_STATUS_LABEL } from './purchaseLogic';

const statusEnum = Object.fromEntries(
  Object.entries(PURCHASE_STATUS_LABEL).map(([k, v]) => [k, { text: v.text, status: v.status }]),
);

/** 采购计划列表 */
export default function PurchaseListPage() {
  const navigate = useNavigate();
  const user = useUser();
  const actionRef = useRef<ActionType>(null);
  const canWrite = hasRole(user, 'PURCHASER');
  const isTeacher = hasRole(user, 'TEACHER');

  const columns: ProColumns<PurchasePlanVO>[] = [
    {
      title: '计划编号', dataIndex: 'planNo', search: false, width: 150,
      render: (_, r) => <Typography.Link onClick={() => navigate(`/purchase/${r.id}`)}>{r.planNo}</Typography.Link>,
    },
    { title: '标题', dataIndex: 'title', search: false, ellipsis: true },
    {
      title: '状态', dataIndex: 'status', valueType: 'select', valueEnum: statusEnum, width: 100,
      render: (_, r) => <Badge status={PURCHASE_STATUS_LABEL[r.status]?.status} text={PURCHASE_STATUS_LABEL[r.status]?.text ?? r.status} />,
    },
    { title: '供应商', dataIndex: 'supplierName', search: false, width: 160, ellipsis: true },
    { title: '预估金额', dataIndex: 'totalAmount', search: false, width: 130, align: 'right', render: (_, r) => fmtMoney(r.totalAmount) },
    { title: '创建人', dataIndex: 'creatorName', search: false, width: 90 },
    { title: '审批人', dataIndex: 'approverName', search: false, width: 90 },
    {
      title: '合同', dataIndex: 'contractFileId', search: false, width: 60, align: 'center',
      render: (_, r) => (r.contractFileId ? <PaperClipOutlined style={{ color: '#1677ff' }} /> : '-'),
    },
    { title: '更新时间', dataIndex: 'updatedAt', search: false, width: 140, render: (_, r) => fmtTime(r.updatedAt) },
    {
      title: '操作', valueType: 'option', width: 80, fixed: 'right',
      render: (_, r) => [
        <a key="view" onClick={() => navigate(`/purchase/${r.id}`)}>
          {r.status === 'DRAFT' && canWrite ? '编辑' : r.status === 'SUBMITTED' && isTeacher ? '审批' : '查看'}
        </a>,
      ],
    },
  ];

  return (
    <PageContainer title="采购计划">
      <NoviceTip
        title="采购流程"
        steps={['新建计划或从“预警中心”一键生成', '填写明细后提交审批', '教师审批通过后下单', '到货后上传合同并办理入库']}
      />
      <ProTable<PurchasePlanVO, { status?: PurchaseStatus }>
        rowKey="id"
        actionRef={actionRef}
        columns={columns}
        request={pageRequest<PurchasePlanVO>('/purchase-plans')}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        search={{ labelWidth: 'auto' }}
        scroll={{ x: 1100 }}
        toolBarRender={() => [
          canWrite && (
            <Button key="new" type="primary" icon={<PlusOutlined />} onClick={() => navigate('/purchase/new')}>新建采购计划</Button>
          ),
        ]}
      />
    </PageContainer>
  );
}
