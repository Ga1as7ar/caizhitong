import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageContainer } from '@ant-design/pro-components';
import { App, Button, Card, Col, Descriptions, Form, Input, Row, Switch, Typography } from 'antd';
import { api } from '@/api/request';
import { useAuthStore, useUser } from '@/stores/auth';
import { useAppStore } from '@/stores/app';
import { friendlyMessage } from '@/utils/bizError';
import { fmtMoney, fmtTime } from '@/utils/format';

const PWD_RULE = { pattern: /^(?=.*[A-Za-z])(?=.*\d).{8,}$/, message: '至少 8 位, 且包含字母和数字' };

/** 个人中心: 基本信息、修改密码、新手模式开关 */
export default function ProfilePage() {
  const user = useUser();
  const logout = useAuthStore((s) => s.logout);
  const setUser = useAuthStore((s) => s.setUser);
  const { noviceMode, setNoviceMode } = useAppStore();
  const navigate = useNavigate();
  const { message, modal } = App.useApp();
  const [form] = Form.useForm<{ oldPassword: string; newPassword: string; confirm: string }>();
  const [saving, setSaving] = useState(false);

  const changePwd = async () => {
    const v = await form.validateFields();
    setSaving(true);
    try {
      await api.put('/auth/password', { oldPassword: v.oldPassword, newPassword: v.newPassword }, { silent: true });
      form.resetFields();
      modal.success({
        title: '密码已修改',
        content: '为了安全, 请使用新密码重新登录',
        onOk: () => {
          logout();
          navigate('/login');
        },
      });
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setSaving(false);
    }
  };

  const toggleNovice = async (v: boolean) => {
    setNoviceMode(v);
    try {
      await api.put('/auth/preferences', { noviceMode: v }, { silent: true });
      if (user) setUser({ ...user, noviceMode: v });
      message.success(v ? '已开启新手模式, 页面将显示操作引导' : '已关闭新手模式');
    } catch {
      message.warning('偏好未能同步到服务器, 仅本机生效');
    }
  };

  return (
    <PageContainer title="个人中心">
      <Row gutter={16}>
        <Col xs={24} md={12}>
          <Card title="基本信息" size="small" style={{ marginBottom: 16 }}>
            <Descriptions column={1} size="small">
              <Descriptions.Item label="姓名">{user?.name}</Descriptions.Item>
              <Descriptions.Item label="用户名">{user?.username}</Descriptions.Item>
              <Descriptions.Item label="角色">{user?.roleLabel}</Descriptions.Item>
              {user?.studentNo && <Descriptions.Item label="学号/工号">{user.studentNo}</Descriptions.Item>}
              {user?.dept && <Descriptions.Item label="院系">{user.dept}</Descriptions.Item>}
              {user?.email && <Descriptions.Item label="邮箱">{user.email}</Descriptions.Item>}
              {user?.monthlyQuota !== undefined && <Descriptions.Item label="月度领用限额">{fmtMoney(user.monthlyQuota)}</Descriptions.Item>}
              <Descriptions.Item label="最近登录">{fmtTime(user?.lastLoginAt)}</Descriptions.Item>
            </Descriptions>
          </Card>
          <Card title="使用偏好" size="small" style={{ marginBottom: 16 }}>
            <Switch checked={noviceMode} onChange={toggleNovice} />{' '}
            <Typography.Text>新手模式</Typography.Text>
            <div><Typography.Text type="secondary" style={{ fontSize: 12 }}>开启后每个页面顶部显示 2~4 步操作引导</Typography.Text></div>
          </Card>
        </Col>
        <Col xs={24} md={12}>
          <Card title="修改密码" size="small">
            <Form form={form} layout="vertical" style={{ maxWidth: 400 }}>
              <Form.Item name="oldPassword" label="原密码" rules={[{ required: true, message: '请输入原密码' }]}>
                <Input.Password autoComplete="current-password" />
              </Form.Item>
              <Form.Item name="newPassword" label="新密码" rules={[{ required: true, message: '请输入新密码' }, PWD_RULE]}>
                <Input.Password autoComplete="new-password" />
              </Form.Item>
              <Form.Item
                name="confirm"
                label="确认新密码"
                dependencies={['newPassword']}
                rules={[
                  { required: true, message: '请再次输入新密码' },
                  ({ getFieldValue }) => ({
                    validator: (_, v) => (!v || v === getFieldValue('newPassword') ? Promise.resolve() : Promise.reject(new Error('两次输入不一致'))),
                  }),
                ]}
              >
                <Input.Password autoComplete="new-password" />
              </Form.Item>
              <Button type="primary" loading={saving} onClick={changePwd}>修改密码</Button>
            </Form>
          </Card>
        </Col>
      </Row>
    </PageContainer>
  );
}
