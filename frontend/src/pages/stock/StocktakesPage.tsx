import { useRef } from 'react';
import { useNavigate } from 'react-router-dom';
import { ModalForm, PageContainer, ProFormText, ProFormTextArea, ProTable, type ActionType, type ProColumns } from '@ant-design/pro-components';
import { App, Button, Form, Progress } from 'antd';
import { PlusOutlined } from '@ant-design/icons';
import { api } from '@/api/request';
import type { StocktakeDetailVO, StocktakeVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import CategoryTreeSelect from '@/components/shared/CategoryTreeSelect';
import { toProTableRequest } from '@/utils/proTable';
import { fmtTime } from '@/utils/format';
import { STOCKTAKE_STATUS_ENUM } from './enums';

/** 盘点单列表 + 新建(按类目范围快照在库批次) */
export default function StocktakesPage() {
  const navigate = useNavigate();
  const { message } = App.useApp();
  const ref = useRef<ActionType>(null);

  const columns: ProColumns<StocktakeVO>[] = [
    { title: '盘点单号', dataIndex: 'stocktakeNo', search: false, render: (_, r) => <a onClick={() => navigate(`/stock/stocktakes/${r.id}`)}>{r.stocktakeNo}</a> },
    { title: '标题', dataIndex: 'title', search: false },
    { title: '范围', dataIndex: 'categoryName', search: false, render: (_, r) => r.categoryName ?? '全部' },
    { title: '状态', dataIndex: 'status', valueType: 'select', valueEnum: STOCKTAKE_STATUS_ENUM },
    {
      title: '进度',
      search: false,
      width: 180,
      render: (_, r) => (
        <Progress size="small" percent={r.totalLines ? Math.round((r.checkedLines / r.totalLines) * 100) : 0}
          format={() => `${r.checkedLines}/${r.totalLines}`} />
      ),
    },
    { title: '差异行', dataIndex: 'diffLines', search: false, render: (_, r) => (r.diffLines ? <span style={{ color: '#fa541c' }}>{r.diffLines}</span> : 0) },
    { title: '创建人', dataIndex: 'creatorName', search: false },
    { title: '创建时间', dataIndex: 'createdAt', search: false, render: (_, r) => fmtTime(r.createdAt) },
    { title: '完成时间', dataIndex: 'finishedAt', search: false, render: (_, r) => fmtTime(r.finishedAt) },
    {
      title: '操作',
      valueType: 'option',
      render: (_, r) => [<a key="go" onClick={() => navigate(`/stock/stocktakes/${r.id}`)}>{r.status === 'IN_PROGRESS' ? '去盘点' : '查看'}</a>],
    },
  ];

  return (
    <PageContainer title="库存盘点">
      <NoviceTip steps={['新建盘点单, 选择盘点范围(类目)', '进入详情逐行录入或扫码录入实盘数', '核对差异后点击“完成盘点”自动调整库存']} />
      <ProTable<StocktakeVO>
        rowKey="id"
        actionRef={ref}
        columns={columns}
        request={toProTableRequest<StocktakeVO>('/stocktakes')}
        search={{ labelWidth: 'auto' }}
        pagination={{ defaultPageSize: 20 }}
        scroll={{ x: 1100 }}
        toolBarRender={() => [
          <ModalForm<{ title: string; categoryId?: number; remark?: string }>
            key="new"
            title="新建盘点单"
            width={480}
            modalProps={{ destroyOnHidden: true }}
            trigger={<Button type="primary" icon={<PlusOutlined />}>新建盘点</Button>}
            initialValues={{ title: `${new Date().getFullYear()}年${new Date().getMonth() + 1}月盘点` }}
            onFinish={async (v) => {
              const d = await api.post<StocktakeDetailVO>('/stocktakes', v);
              message.success(`已生成盘点单, 共 ${d.totalLines} 个批次`);
              navigate(`/stock/stocktakes/${d.id}`);
              return true;
            }}
          >
            <ProFormText name="title" label="标题" rules={[{ required: true, message: '请输入标题' }]} />
            <Form.Item name="categoryId" label="盘点范围(类目, 不选=全部)">
              <CategoryTreeSelect />
            </Form.Item>
            <ProFormTextArea name="remark" label="备注" fieldProps={{ maxLength: 200 }} />
          </ModalForm>,
        ]}
      />
    </PageContainer>
  );
}
