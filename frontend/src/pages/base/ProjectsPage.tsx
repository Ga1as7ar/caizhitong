import { useRef, useState } from 'react';
import {
  ModalForm,
  PageContainer,
  ProFormDateRangePicker,
  ProFormDigit,
  ProFormSelect,
  ProFormSwitch,
  ProFormText,
  ProTable,
  type ActionType,
  type ProColumns,
} from '@ant-design/pro-components';
import { App, Button, Col, Form, Popconfirm, Progress, Row, Tag, Tooltip } from 'antd';
import { PlusOutlined } from '@ant-design/icons';
import { api } from '@/api/request';
import type { ProjectType, ProjectVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import UserSelect from '@/components/shared/UserSelect';
import { hasRole, useUser } from '@/stores/auth';
import { toProTableRequest } from '@/utils/proTable';
import { friendlyMessage } from '@/utils/bizError';
import { fmtMoney } from '@/utils/format';
import { PROJECT_TYPE_ENUM } from '@/pages/stock/enums';

interface FormVals {
  projectNo: string;
  name: string;
  type: ProjectType;
  courseCode?: string;
  ownerId?: number;
  budgetAmount?: number;
  fundCode?: string;
  range?: [string, string];
  enabled?: boolean;
}

/** 预算使用率进度条 */
function BudgetProgress({ p }: { p: ProjectVO }) {
  if (!p.budgetAmount) return <span>{fmtMoney(p.usedAmount)} <Tag>无预算</Tag></span>;
  const pct = Math.round((p.usedAmount / p.budgetAmount) * 1000) / 10;
  return (
    <Tooltip title={`已用 ${fmtMoney(p.usedAmount)} / 预算 ${fmtMoney(p.budgetAmount)}`}>
      <Progress
        size="small"
        percent={Math.min(pct, 100)}
        format={() => `${pct}%`}
        status={pct >= 100 ? 'exception' : pct >= 80 ? 'active' : 'normal'}
        strokeColor={pct >= 100 ? '#ff4d4f' : pct >= 80 ? '#fa8c16' : undefined}
        style={{ minWidth: 140 }}
      />
    </Tooltip>
  );
}

/** 项目/课程: 教师可编辑, 学生只读 */
export default function ProjectsPage() {
  const { message } = App.useApp();
  const user = useUser();
  const canEdit = hasRole(user, 'TEACHER');
  const ref = useRef<ActionType>(null);
  const [editing, setEditing] = useState<ProjectVO>();
  const [open, setOpen] = useState(false);

  const remove = async (r: ProjectVO) => {
    try {
      await api.del(`/projects/${r.id}`, { silent: true });
      message.success('已删除');
      ref.current?.reload();
    } catch (e) {
      message.error(friendlyMessage(e));
    }
  };

  const columns: ProColumns<ProjectVO>[] = [
    { title: '关键字', dataIndex: 'keyword', hideInTable: true, fieldProps: { placeholder: '项目号/名称/课程号' } },
    { title: '项目号', dataIndex: 'projectNo', search: false, copyable: true },
    { title: '名称', dataIndex: 'name', search: false, ellipsis: true },
    { title: '类型', dataIndex: 'type', valueType: 'select', valueEnum: PROJECT_TYPE_ENUM },
    { title: '课程号', dataIndex: 'courseCode', search: false },
    { title: '负责人', dataIndex: 'ownerName', search: false },
    { title: '经费卡号', dataIndex: 'fundCode', search: false, responsive: ['lg'] },
    { title: '预算使用率', search: false, width: 180, render: (_, r) => <BudgetProgress p={r} /> },
    { title: '起止', search: false, responsive: ['xl'], render: (_, r) => (r.startDate ? `${r.startDate} ~ ${r.endDate ?? ''}` : '-') },
    {
      title: '状态',
      dataIndex: 'enabled',
      valueType: 'select',
      valueEnum: { true: { text: '启用', status: 'Success' }, false: { text: '停用', status: 'Default' } },
      render: (_, r) => (r.enabled ? <Tag color="green">启用</Tag> : <Tag>停用</Tag>),
    },
    ...(canEdit
      ? [
          {
            title: '操作',
            valueType: 'option' as const,
            render: (_: unknown, r: ProjectVO) => [
              <a key="e" onClick={() => { setEditing(r); setOpen(true); }}>编辑</a>,
              <Popconfirm key="d" title={`删除项目 ${r.projectNo}?`} onConfirm={() => remove(r)}>
                <a style={{ color: '#ff4d4f' }}>删除</a>
              </Popconfirm>,
            ],
          },
        ]
      : []),
  ];

  return (
    <PageContainer title="项目 / 课程">
      <NoviceTip steps={['按关键字或类型查找项目', '查看预算使用率(橙色≥80%, 红色超预算)', ...(canEdit ? ['点击“新增项目”维护项目号与预算'] : ['领用时选择对应项目号即可'])]} />
      <ProTable<ProjectVO>
        rowKey="id"
        actionRef={ref}
        columns={columns}
        request={toProTableRequest<ProjectVO>('/projects')}
        search={{ labelWidth: 'auto' }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        scroll={{ x: 1100 }}
        toolBarRender={() =>
          canEdit ? [<Button key="add" type="primary" icon={<PlusOutlined />} onClick={() => { setEditing(undefined); setOpen(true); }}>新增项目</Button>] : []
        }
      />
      <ModalForm<FormVals>
        title={editing ? `编辑项目 ${editing.projectNo}` : '新增项目'}
        open={open}
        onOpenChange={setOpen}
        width={640}
        modalProps={{ destroyOnHidden: true }}
        initialValues={
          editing
            ? { ...editing, range: editing.startDate && editing.endDate ? [editing.startDate, editing.endDate] : undefined }
            : { type: 'TEACHING', enabled: true }
        }
        onFinish={async ({ range, ...v }) => {
          const body = {
            ...v,
            startDate: range?.[0] ? String(range[0]).slice(0, 10) : undefined,
            endDate: range?.[1] ? String(range[1]).slice(0, 10) : undefined,
          };
          if (editing) await api.put(`/projects/${editing.id}`, body);
          else await api.post('/projects', body);
          message.success('保存成功');
          ref.current?.reload();
          return true;
        }}
      >
        <Row gutter={16}>
          <Col xs={24} md={12}><ProFormText name="projectNo" label="项目号" rules={[{ required: true, message: '请输入项目号' }]} /></Col>
          <Col xs={24} md={12}><ProFormText name="name" label="名称" rules={[{ required: true, message: '请输入名称' }]} /></Col>
          <Col xs={24} md={12}>
            <ProFormSelect name="type" label="类型" rules={[{ required: true }]}
              options={Object.entries(PROJECT_TYPE_ENUM).map(([value, v]) => ({ value, label: v.text }))} />
          </Col>
          <Col xs={24} md={12}><ProFormText name="courseCode" label="课程号" placeholder="教学课程填写" /></Col>
          <Col xs={24} md={12}>
            <Form.Item name="ownerId" label="负责人(审批人)"><UserSelect role="TEACHER" /></Form.Item>
          </Col>
          <Col xs={24} md={12}><ProFormText name="fundCode" label="经费卡号" /></Col>
          <Col xs={24} md={12}><ProFormDigit name="budgetAmount" label="预算(元)" min={0} fieldProps={{ precision: 2 }} /></Col>
          <Col xs={24} md={12}><ProFormDateRangePicker name="range" label="起止日期" /></Col>
          <Col xs={24} md={12}><ProFormSwitch name="enabled" label="启用" /></Col>
        </Row>
      </ModalForm>
    </PageContainer>
  );
}
