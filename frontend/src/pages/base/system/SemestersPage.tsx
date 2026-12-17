import { useRef, useState } from 'react';
import {
  ModalForm,
  PageContainer,
  ProFormDateRangePicker,
  ProFormSwitch,
  ProFormText,
  ProTable,
  type ActionType,
  type ProColumns,
} from '@ant-design/pro-components';
import { App, Button, Popconfirm, Tag } from 'antd';
import { PlusOutlined } from '@ant-design/icons';
import { api } from '@/api/request';
import type { SemesterVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import { toProTableListRequest } from '@/utils/proTable';
import { friendlyMessage } from '@/utils/bizError';

/** 学期管理(管理员) */
export default function SemestersPage() {
  const { message } = App.useApp();
  const ref = useRef<ActionType>(null);
  const [editing, setEditing] = useState<SemesterVO>();
  const [open, setOpen] = useState(false);

  const remove = async (r: SemesterVO) => {
    try {
      await api.del(`/semesters/${r.id}`, { silent: true });
      message.success('已删除');
      ref.current?.reload();
    } catch (e) {
      message.error(friendlyMessage(e));
    }
  };

  const columns: ProColumns<SemesterVO>[] = [
    { title: '学期编码', dataIndex: 'code' },
    { title: '名称', dataIndex: 'name' },
    { title: '开始日期', dataIndex: 'startDate' },
    { title: '结束日期', dataIndex: 'endDate' },
    { title: '当前学期', dataIndex: 'isCurrent', render: (_, r) => (r.isCurrent ? <Tag color="blue">当前</Tag> : '-') },
    {
      title: '操作',
      valueType: 'option',
      render: (_, r) => [
        <a key="e" onClick={() => { setEditing(r); setOpen(true); }}>编辑</a>,
        <Popconfirm key="d" title={`删除学期 ${r.name}?`} onConfirm={() => remove(r)}>
          <a style={{ color: '#ff4d4f' }}>删除</a>
        </Popconfirm>,
      ],
    },
  ];

  return (
    <PageContainer title="学期管理">
      <NoviceTip steps={['新增学期并设置起止日期', '勾选“当前学期”作为领用与报表默认学期']} />
      <ProTable<SemesterVO>
        rowKey="id"
        actionRef={ref}
        columns={columns}
        search={false}
        request={toProTableListRequest<SemesterVO>('/semesters')}
        pagination={false}
        toolBarRender={() => [
          <Button key="add" type="primary" icon={<PlusOutlined />} onClick={() => { setEditing(undefined); setOpen(true); }}>新增学期</Button>,
        ]}
      />
      <ModalForm<{ code: string; name: string; range: [string, string]; isCurrent?: boolean }>
        title={editing ? '编辑学期' : '新增学期'}
        open={open}
        onOpenChange={setOpen}
        width={480}
        modalProps={{ destroyOnHidden: true }}
        initialValues={editing ? { ...editing, range: [editing.startDate, editing.endDate] } : { isCurrent: false }}
        onFinish={async ({ range, ...v }) => {
          const body = { ...v, isCurrent: !!v.isCurrent, startDate: String(range[0]).slice(0, 10), endDate: String(range[1]).slice(0, 10) };
          if (editing) await api.put(`/semesters/${editing.id}`, body);
          else await api.post('/semesters', body);
          message.success('保存成功');
          ref.current?.reload();
          return true;
        }}
      >
        <ProFormText name="code" label="学期编码" placeholder="如 2026-2027-1" rules={[{ required: true, message: '请输入编码' }]} />
        <ProFormText name="name" label="名称" placeholder="如 2026-2027 学年第一学期" rules={[{ required: true, message: '请输入名称' }]} />
        <ProFormDateRangePicker name="range" label="起止日期" rules={[{ required: true, message: '请选择起止日期' }]} />
        <ProFormSwitch name="isCurrent" label="设为当前学期" />
      </ModalForm>
    </PageContainer>
  );
}
