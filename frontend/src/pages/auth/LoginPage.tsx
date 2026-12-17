import { useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { Button, Card, Divider, Form, Input, Typography } from 'antd';
import { LockOutlined, UserOutlined, EyeOutlined } from '@ant-design/icons';
import { api } from '@/api/request';
import type { TokenVO } from '@/api/types';
import { useAuthStore } from '@/stores/auth';
import { useAppStore } from '@/stores/app';
import styles from './login.module.css';

export default function LoginPage() {
  const [loading, setLoading] = useState(false);
  const setSession = useAuthStore((s) => s.setSession);
  const setNovice = useAppStore((s) => s.setNoviceMode);
  const navigate = useNavigate();
  const [sp] = useSearchParams();
  const redirect = sp.get('redirect') || '/';

  const done = (t: TokenVO) => {
    setSession(t);
    setNovice(t.user.noviceMode);
    navigate(redirect.startsWith('/') && !redirect.startsWith('//') ? redirect : '/', { replace: true });
  };

  const onFinish = async (v: { username: string; password: string }) => {
    setLoading(true);
    try {
      done(await api.post<TokenVO>('/auth/login', v));
    } finally {
      setLoading(false);
    }
  };

  const guest = async () => {
    setLoading(true);
    try {
      done(await api.post<TokenVO>('/auth/guest'));
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className={styles.wrap}>
      <Card className={styles.card} variant="borderless">
        <div className={styles.brand}>
          <img src="/favicon.svg" alt="" width={44} height={44} />
          <div>
            <Typography.Title level={3} style={{ margin: 0 }}>材智通</Typography.Title>
            <Typography.Text type="secondary">智慧材料库数字化管理系统</Typography.Text>
          </div>
        </div>
        <Form size="large" onFinish={onFinish} autoComplete="on">
          <Form.Item name="username" rules={[{ required: true, message: '请输入用户名/学号' }]}>
            <Input prefix={<UserOutlined />} placeholder="用户名 / 学号 / 统一身份认证账号" autoComplete="username" />
          </Form.Item>
          <Form.Item name="password" rules={[{ required: true, message: '请输入密码' }]}>
            <Input.Password prefix={<LockOutlined />} placeholder="密码" autoComplete="current-password" />
          </Form.Item>
          <Button type="primary" htmlType="submit" block loading={loading}>登 录</Button>
        </Form>
        <Divider plain><Typography.Text type="secondary" style={{ fontSize: 12 }}>或</Typography.Text></Divider>
        <Button block icon={<EyeOutlined />} onClick={guest} disabled={loading}>游客浏览(只读)</Button>
        <Typography.Paragraph type="secondary" style={{ marginTop: 16, fontSize: 12, textAlign: 'center' }}>
          一键可查 · 全程可追溯 · 报表自动生成
        </Typography.Paragraph>
      </Card>
    </div>
  );
}
