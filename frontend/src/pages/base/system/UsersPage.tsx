import { useRef, useState } from 'react';
import {
  ModalForm,
  PageContainer,
  ProFormDigit,
  ProFormSelect,
  ProFormText,
  ProTable,
  type ActionType,
  type ProColumns,
} from '@ant-design/pro-components';
import { App, Button, Col, Popconfirm, Row, Space, Switch, Tag } from 'antd';
import { KeyOutlined, PlusOutlined, UploadOutlined } from '@ant-design/icons';
import { api } from '@/api/request';
import type { ImportResult, Role, UserVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import ExcelImportModal from '@/components/stock/ExcelImportModal';
import ImportResultView from '@/components/stock/ImportResultView';
import { useUser } from '@/stores/auth';
import { toProTableRequest } from '@/utils/proTable';
import { friendlyMessage } from '@/utils/bizError';
import { fmtMoney, fmtTime, ROLE_LABEL } from '@/utils/format';

const ROLE_OPTIONS = (['STUDENT', 'LAB_ADMIN', 'TEACHER', 'PURCHASER', 'ADMIN', 'GUEST'] as Role[]).map((r) => ({ value: r, label: ROLE_LABEL[r] }));
const ROLE_COLOR: Record<string, string> = { ADMIN: 'red', LAB_ADMIN: 'blue', TEACHER: 'purple', PURCHASER: 'gold', STUDENT: 'green', GUEST: 'default' };
const PWD_RULES = [
  { required: true, message: '请输入密码' },
  { pattern: /^(?=.*[A-Za-z])(?=.*\d).{8,}$/, message: '至少 8 位, 且包含字母和数字' },
];

/** 用户管理(管理员): 增删改、重置密码、启用禁用、Excel 导入 */
export default function UsersPage() {
  const { message } = App.useApp();
  const me = useUser();
  const ref = useRef<ActionType>(null);
  const [editing, setEditing] = useState<UserVO>();
  const [formOpen, setFormOpen] = useState(false);
  const [pwdUser, setPwdUser] = useState<UserVO>();
  const [importOpen, setImportOpen] = useState(false);
  const [toggling, setToggling] = useState<number>();

  const toggle = async (u: UserVO, enabled: boolean) => {
    setToggling(u.id);
    try {
      await api.put(`/users/${u.id}`, { enabled }, { silent: true });
      message.success(enabled ? `已启用 ${u.name}` : `已禁用 ${u.name}`);
      ref.current?.reload();
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setToggling(undefined);
    }
  };

  const remove = async (u: UserVO) => {
    try {
      await api.del(`/users/${u.id}`, { silent: true });
      message.success('已删除');
      ref.current?.reload();
    } catch (e) {
      message.error(friendlyMessage(e));
    }
  };

  const columns: ProColumns<UserVO>[] = [
    { title: '关键字', dataIndex: 'keyword', hideInTable: true, fieldProps: { placeholder: '用户名/姓名/学号' } },
    { title: '用户名', dataIndex: 'username', search: false },
    { title: '姓名', dataIndex: 'name', search: false },
    {
      title: '角色',
      dataIndex: 'role',
      valueType: 'select',
      fieldProps: { options: ROLE_OPTIONS },
      render: (_, r) => <Tag color={ROLE_COLOR[r.role]}>{r.roleLabel || ROLE_LABEL[r.role]}</Tag>,
    },
    { title: '学号', dataIndex: 'studentNo', search: false },
    { title: '院系', dataIndex: 'dept', search: false, responsive: ['lg'] },
    { title: '手机', dataIndex: 'phone', search: false, responsive: ['xl'] },
    { title: '月度限额', dataIndex: 'monthlyQuota', search: false, render: (_, r) => (r.monthlyQuota !== undefined ? fmtMoney(r.monthlyQuota) : '默认'), responsive: ['lg'] },
    { title: '最近登录', dataIndex: 'lastLoginAt', search: false, render: (_, r) => fmtTime(r.lastLoginAt), responsive: ['xl'] },
    {
      title: '启用',
      dataIndex: 'enabled',
      valueType: 'select',
      valueEnum: { true: { text: '启用' }, false: { text: '禁用' } },
      render: (_, r) => (
        <Switch size="small" checked={r.enabled} loading={toggling === r.id} disabled={r.id === me?.id} onChange={(v) => toggle(r, v)} />
      ),
    },
    {
      title: '操作',
      valueType: 'option',
      width: 180,
      render: (_, r) => [
        <a key="e" onClick={() => { setEditing(r); setFormOpen(true); }}>编辑</a>,
        <a key="p" onClick={() => setPwdUser(r)}>重置密码</a>,
        ...(r.id !== me?.id
          ? [
              <Popconfirm key="d" title={`删除用户 ${r.name}?`} onConfirm={() => remove(r)}>
                <a style={{ color: '#ff4d4f' }}>删除</a>
              </Popconfirm>,
            ]
          : []),
      ],
    },
  ];

  return (
    <PageContainer title="用户管理">
      <NoviceTip steps={['新增单个用户或 Excel 批量导入', '开关可直接启用/禁用账号', '学生可单独设置月度领用限额(留空用系统默认)']} />
      <ProTable<UserVO>
        rowKey="id"
        actionRef={ref}
        columns={columns}
        request={toProTableRequest<UserVO>('/users')}
        search={{ labelWidth: 'auto' }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        scroll={{ x: 1200 }}
        toolBarRender={() => [
          <Button key="add" type="primary" icon={<PlusOutlined />} onClick={() => { setEditing(undefined); setFormOpen(true); }}>新增用户</Button>,
          <Button key="imp" icon={<UploadOutlined />} onClick={() => setImportOpen(true)}>Excel 导入</Button>,
        ]}
      />
      <ModalForm<Record<string, unknown>>
        title={editing ? `编辑用户 ${editing.username}` : '新增用户'}
        open={formOpen}
        onOpenChange={setFormOpen}
        width={640}
        modalProps={{ destroyOnHidden: true }}
        initialValues={editing ?? { role: 'STUDENT' }}
        onFinish={async (v) => {
          if (editing) {
            const { username: _u, password: _p, ...rest } = v;
            void _u;
            void _p;
            await api.put(`/users/${editing.id}`, rest);
          } else {
            await api.post('/users', v);
          }
          message.success('保存成功');
          ref.current?.reload();
          return true;
        }}
      >
        <Row gutter={16}>
          <Col xs={24} md={12}>
            <ProFormText name="username" label="用户名" disabled={!!editing} rules={[{ required: true, message: '请输入用户名' }]} />
          </Col>
          <Col xs={24} md={12}>
            {!editing && <ProFormText.Password name="password" label="初始密码" rules={PWD_RULES} />}
          </Col>
          <Col xs={24} md={12}><ProFormText name="name" label="姓名" rules={[{ required: true, message: '请输入姓名' }]} /></Col>
          <Col xs={24} md={12}><ProFormSelect name="role" label="角色" options={ROLE_OPTIONS} rules={[{ required: true }]} /></Col>
          <Col xs={24} md={12}><ProFormText name="studentNo" label="学号/工号" /></Col>
          <Col xs={24} md={12}><ProFormText name="dept" label="院系" /></Col>
          <Col xs={24} md={12}><ProFormText name="email" label="邮箱" rules={[{ type: 'email', message: '邮箱格式不正确' }]} /></Col>
          <Col xs={24} md={12}><ProFormText name="phone" label="手机" /></Col>
          <Col xs={24} md={12}>
            <ProFormDigit name="monthlyQuota" label="月度限额(元)" min={0} fieldProps={{ precision: 2 }} tooltip="仅对学生生效, 留空使用系统默认限额" />
          </Col>
        </Row>
      </ModalForm>
      <ModalForm<{ newPassword: string }>
        title={`重置密码: ${pwdUser?.name ?? ''}`}
        open={!!pwdUser}
        onOpenChange={(o) => !o && setPwdUser(undefined)}
        width={420}
        modalProps={{ destroyOnHidden: true }}
        onFinish={async (v) => {
          await api.put(`/users/${pwdUser!.id}/reset-password`, v);
          message.success('密码已重置, 该用户需重新登录');
          return true;
        }}
      >
        <Space style={{ marginBottom: 8 }}><KeyOutlined />新密码将立即生效</Space>
        <ProFormText.Password name="newPassword" label="新密码" rules={PWD_RULES} />
      </ModalForm>
      <ExcelImportModal<ImportResult>
        open={importOpen}
        onClose={() => setImportOpen(false)}
        title="Excel 导入用户"
        uploadUrl="/users/import"
        description="xlsx 列顺序: 用户名, 姓名, 角色, 邮箱, 手机, 院系, 学号(第一行为表头)。"
        renderResult={(r) => <ImportResultView result={r} />}
        onSuccess={(r) => r.success > 0 && ref.current?.reload()}
      />
    </PageContainer>
  );
}
