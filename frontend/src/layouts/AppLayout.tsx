import { Suspense, useEffect, useMemo } from 'react';
import { Link, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { ProLayout } from '@ant-design/pro-components';
import { Badge, Dropdown, Space, Spin, Switch, Tooltip, Typography } from 'antd';
import { BellOutlined, LogoutOutlined, ScanOutlined, UserOutlined, KeyOutlined } from '@ant-design/icons';
import { appRoutes } from '@/routes';
import type { AppRoute } from '@/routes/types';
import { hasRole, useAuthStore } from '@/stores/auth';
import { useAppStore } from '@/stores/app';
import { api } from '@/api/request';
import type { UserVO } from '@/api/types';
import { useUnreadCount } from '@/hooks/useUnreadCount';
import OfflineBanner from '@/components/OfflineBanner';

function filterByRole(routes: AppRoute[], user?: UserVO): AppRoute[] {
  return routes
    .filter((r) => !r.roles || hasRole(user, ...r.roles))
    .map((r) => ({ ...r, children: r.children ? filterByRole(r.children, user) : undefined }))
    .filter((r) => r.component || (r.children && r.children.length > 0));
}

function toMenu(routes: AppRoute[]): object[] {
  return routes.map((r) => ({
    path: r.path,
    name: r.name,
    icon: r.icon,
    hideInMenu: r.hideInMenu,
    children: r.children ? toMenu(r.children) : undefined,
  }));
}

export default function AppLayout() {
  const user = useAuthStore((s) => s.user);
  const setUser = useAuthStore((s) => s.setUser);
  const logout = useAuthStore((s) => s.logout);
  const { noviceMode, setNoviceMode } = useAppStore();
  const location = useLocation();
  const navigate = useNavigate();
  const unread = useUnreadCount();

  // 每次进入刷新一次用户信息(权限/新手模式)
  useEffect(() => {
    api.get<UserVO>('/auth/me', undefined, { silent: true }).then((u) => {
      setUser(u);
      setNoviceMode(u.noviceMode);
    }).catch(() => undefined);
  }, [setUser, setNoviceMode]);

  const menu = useMemo(() => toMenu(filterByRole(appRoutes, user)), [user]);

  const toggleNovice = (v: boolean) => {
    setNoviceMode(v);
    if (user && user.role !== 'GUEST') api.put('/auth/preferences', { noviceMode: v }, { silent: true }).catch(() => undefined);
  };

  return (
    <>
      <OfflineBanner />
      <ProLayout
        title="材智通"
        logo="/favicon.svg"
        layout="mix"
        fixSiderbar
        splitMenus={false}
        location={{ pathname: location.pathname }}
        route={{ path: '/', children: menu }}
        menuItemRender={(item, dom) => <Link to={item.path ?? '/'}>{dom}</Link>}
        token={{ header: { colorBgHeader: '#fff' } }}
        actionsRender={() => [
          user && hasRole(user, 'STUDENT') ? (
            <Tooltip title="扫码领用" key="scan">
              <ScanOutlined style={{ fontSize: 18 }} onClick={() => navigate('/scan')} />
            </Tooltip>
          ) : null,
          <Tooltip title="新手模式: 显示操作引导" key="novice">
            <Space size={4}>
              <Typography.Text type="secondary" className="czt-hide-mobile" style={{ fontSize: 12 }}>新手</Typography.Text>
              <Switch size="small" checked={noviceMode} onChange={toggleNovice} />
            </Space>
          </Tooltip>,
          user && user.role !== 'GUEST' ? (
            <Badge count={unread} size="small" key="bell" offset={[-2, 2]}>
              <BellOutlined style={{ fontSize: 18, cursor: 'pointer' }} onClick={() => navigate('/notifications')} />
            </Badge>
          ) : null,
        ]}
        avatarProps={{
          icon: <UserOutlined />,
          size: 'small',
          title: `${user?.name ?? ''}${user ? ` · ${user.roleLabel}` : ''}`,
          render: (_p, dom) => (
            <Dropdown
              menu={{
                items: [
                  ...(user?.role !== 'GUEST'
                    ? [{ key: 'pwd', icon: <KeyOutlined />, label: '修改密码', onClick: () => navigate('/profile') }]
                    : []),
                  {
                    key: 'logout',
                    icon: <LogoutOutlined />,
                    label: '退出登录',
                    onClick: async () => {
                      await api.post('/auth/logout', undefined, { silent: true }).catch(() => undefined);
                      logout();
                      navigate('/login');
                    },
                  },
                ],
              }}
            >
              {dom}
            </Dropdown>
          ),
        }}
      >
        <Suspense fallback={<div style={{ padding: 80, textAlign: 'center' }}><Spin size="large" /></div>}>
          <Outlet />
        </Suspense>
      </ProLayout>
    </>
  );
}
