import { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageContainer } from '@ant-design/pro-components';
import { App, Badge, Button, Card, List, Segmented, Space, Tag, Typography } from 'antd';
import { CheckOutlined, BellOutlined, RightOutlined } from '@ant-design/icons';
import { api } from '@/api/request';
import type { NotificationVO, PageResult } from '@/api/types';
import { fmtTime } from '@/utils/format';
import NoviceTip from '@/components/shared/NoviceTip';

const TYPE_LABEL: Record<string, { text: string; color: string }> = {
  ALERT: { text: '预警', color: 'red' },
  LOW_STOCK: { text: '低库存', color: 'orange' },
  EXPIRING: { text: '临期', color: 'gold' },
  EXPIRED: { text: '过期', color: 'red' },
  APPROVAL: { text: '审批', color: 'blue' },
  APPROVAL_RESULT: { text: '审批结果', color: 'cyan' },
  PURCHASE: { text: '采购', color: 'purple' },
  SYSTEM: { text: '系统', color: 'default' },
};

/** 站内链接 → 前端路由(兼容后端给出的 /api/v1 前缀或完整 URL) */
function toRoute(link: string): { internal: boolean; to: string } {
  if (/^https?:\/\//i.test(link)) {
    try {
      const u = new URL(link);
      if (u.origin === location.origin) return { internal: true, to: u.pathname + u.search };
    } catch {
      /* 非法 URL 按外链处理 */
    }
    return { internal: false, to: link };
  }
  return { internal: true, to: link.startsWith('/') ? link : `/${link}` };
}

/** 通知中心: 未读高亮, 点击标记已读并跳转 */
export default function NotificationPage() {
  const { message } = App.useApp();
  const navigate = useNavigate();
  const [unreadOnly, setUnreadOnly] = useState(false);
  const [page, setPage] = useState(1);
  const [size, setSize] = useState(20);
  const [data, setData] = useState<PageResult<NotificationVO>>();
  const [loading, setLoading] = useState(false);

  const load = useCallback(() => {
    setLoading(true);
    api.get<PageResult<NotificationVO>>('/notifications', { unreadOnly: unreadOnly || undefined, page, size })
      .then(setData)
      .catch(() => undefined)
      .finally(() => setLoading(false));
  }, [unreadOnly, page, size]);

  useEffect(() => {
    load();
  }, [load]);

  const markLocal = (id?: number) =>
    setData((d) => d && { ...d, records: d.records.map((n) => (id === undefined || n.id === id ? { ...n, isRead: true } : n)) });

  const open = async (n: NotificationVO) => {
    if (!n.isRead) {
      markLocal(n.id);
      api.post(`/notifications/${n.id}/read`, undefined, { silent: true }).catch(() => undefined);
    }
    if (n.link) {
      const r = toRoute(n.link);
      if (r.internal) navigate(r.to);
      else window.open(r.to, '_blank', 'noopener');
    }
  };

  const readAll = async () => {
    await api.post('/notifications/read-all');
    markLocal();
    message.success('已全部标记为已读');
    if (unreadOnly) load();
  };

  const unreadInPage = data?.records.filter((n) => !n.isRead).length ?? 0;

  return (
    <PageContainer title="通知中心">
      <NoviceTip title="通知说明" steps={['蓝点表示未读消息', '点击消息查看并跳转到相关页面', '可一键全部标为已读']} />
      <Card
        size="small"
        title={
          <Segmented
            value={unreadOnly ? 'unread' : 'all'}
            onChange={(v) => {
              setUnreadOnly(v === 'unread');
              setPage(1);
            }}
            options={[{ label: '全部', value: 'all' }, { label: '仅未读', value: 'unread' }]}
          />
        }
        extra={<Button icon={<CheckOutlined />} onClick={readAll} disabled={!data?.total}>全部已读</Button>}
      >
        <List<NotificationVO>
          loading={loading}
          dataSource={data?.records ?? []}
          locale={{ emptyText: unreadOnly ? '没有未读通知' : '暂无通知' }}
          pagination={{
            current: page,
            pageSize: size,
            total: data?.total ?? 0,
            size: 'small',
            showSizeChanger: true,
            onChange: (p, s) => {
              setPage(p);
              setSize(s);
            },
            showTotal: (t) => `共 ${t} 条${unreadInPage ? `，本页 ${unreadInPage} 条未读` : ''}`,
          }}
          renderItem={(n) => (
            <List.Item
              onClick={() => open(n)}
              style={{
                cursor: 'pointer',
                paddingInline: 12,
                background: n.isRead ? undefined : '#f0f7ff',
                borderRadius: 6,
              }}
              extra={n.link ? <RightOutlined style={{ color: '#bfbfbf' }} /> : null}
            >
              <List.Item.Meta
                avatar={<Badge dot={!n.isRead} offset={[-2, 2]}><BellOutlined style={{ fontSize: 20, color: n.isRead ? '#bfbfbf' : '#1677ff' }} /></Badge>}
                title={
                  <Space size={6} wrap>
                    {TYPE_LABEL[n.type] && <Tag color={TYPE_LABEL[n.type].color}>{TYPE_LABEL[n.type].text}</Tag>}
                    <Typography.Text strong={!n.isRead}>{n.title}</Typography.Text>
                  </Space>
                }
                description={
                  <>
                    {n.content && <div style={{ color: n.isRead ? undefined : '#595959' }}>{n.content}</div>}
                    <Typography.Text type="secondary" style={{ fontSize: 12 }}>{fmtTime(n.createdAt)}</Typography.Text>
                  </>
                }
              />
            </List.Item>
          )}
        />
      </Card>
    </PageContainer>
  );
}
