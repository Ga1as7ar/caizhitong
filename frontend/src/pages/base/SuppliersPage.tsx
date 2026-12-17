import { useRef, useState } from 'react';
import {
  ModalForm,
  PageContainer,
  ProFormText,
  ProFormTextArea,
  ProTable,
  type ActionType,
  type ProColumns,
} from '@ant-design/pro-components';
import { App, Button, Popconfirm } from 'antd';
import { PlusOutlined } from '@ant-design/icons';
import { api } from '@/api/request';
import type { SupplierVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import { hasRole, useUser } from '@/stores/auth';
import { toProTableRequest } from '@/utils/proTable';
import { friendlyMessage } from '@/utils/bizError';

/** 供应商管理(采购员) */
export default function SuppliersPage() {
  const { message } = App.useApp();
  const user = useUser();
  const canEdit = hasRole(user, 'PURCHASER');
  const ref = useRef<ActionType>(null);
  const [editing, setEditing] = useState<SupplierVO>();
  const [open, setOpen] = useState(false);

  const remove = async (r: SupplierVO) => {
    try {
      await api.del(`/suppliers/${r.id}`, { silent: true });
      message.success('已删除');
      ref.current?.reload();
    } catch (e) {
      message.error(friendlyMessage(e));
    }
  };

  const columns: ProColumns<SupplierVO>[] = [
    { title: '关键字', dataIndex: 'keyword', hideInTable: true, fieldProps: { placeholder: '名称/联系人/电话' } },
    { title: '名称', dataIndex: 'name', search: false },
    { title: '联系人', dataIndex: 'contact', search: false },
    { title: '电话', dataIndex: 'phone', search: false, copyable: true },
    { title: '邮箱', dataIndex: 'email', search: false, responsive: ['lg'] },
    { title: '地址', dataIndex: 'address', search: false, ellipsis: true, responsive: ['lg'] },
    { title: '备注', dataIndex: 'remark', search: false, ellipsis: true, responsive: ['xl'] },
    ...(canEdit
      ? [
          {
            title: '操作',
            valueType: 'option' as const,
            render: (_: unknown, r: SupplierVO) => [
              <a key="e" onClick={() => { setEditing(r); setOpen(true); }}>编辑</a>,
              <Popconfirm key="d" title={`删除供应商 ${r.name}?`} onConfirm={() => remove(r)}>
                <a style={{ color: '#ff4d4f' }}>删除</a>
              </Popconfirm>,
            ],
          },
        ]
      : []),
  ];

  return (
    <PageContainer title="供应商">
      <NoviceTip steps={['按名称/联系人搜索', '点击“新增供应商”录入联系方式', '入库与采购时可直接选择']} />
      <ProTable<SupplierVO>
        rowKey="id"
        actionRef={ref}
        columns={columns}
        request={toProTableRequest<SupplierVO>('/suppliers')}
        search={{ labelWidth: 'auto' }}
        pagination={{ defaultPageSize: 20 }}
        scroll={{ x: 900 }}
        toolBarRender={() =>
          canEdit ? [<Button key="add" type="primary" icon={<PlusOutlined />} onClick={() => { setEditing(undefined); setOpen(true); }}>新增供应商</Button>] : []
        }
      />
      <ModalForm<Omit<SupplierVO, 'id'>>
        title={editing ? '编辑供应商' : '新增供应商'}
        open={open}
        onOpenChange={setOpen}
        width={520}
        modalProps={{ destroyOnHidden: true }}
        initialValues={editing}
        onFinish={async (v) => {
          if (editing) await api.put(`/suppliers/${editing.id}`, v);
          else await api.post('/suppliers', v);
          message.success('保存成功');
          ref.current?.reload();
          return true;
        }}
      >
        <ProFormText name="name" label="名称" rules={[{ required: true, message: '请输入名称' }]} />
        <ProFormText name="contact" label="联系人" />
        <ProFormText name="phone" label="电话" />
        <ProFormText name="email" label="邮箱" rules={[{ type: 'email', message: '邮箱格式不正确' }]} />
        <ProFormText name="address" label="地址" />
        <ProFormTextArea name="remark" label="备注" />
      </ModalForm>
    </PageContainer>
  );
}
