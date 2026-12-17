import { useEffect, useState } from 'react';
import { App, Badge, Button, Drawer, Empty, List, Popconfirm, Space, Tabs, Tag, Tooltip, Typography } from 'antd';
import { CloudSyncOutlined, DeleteOutlined, RedoOutlined } from '@ant-design/icons';
import { clearFailed, onReplayed, removePending, replayQueue, retryFailed } from '@/utils/offline/queue';
import { useOfflineQueue } from '@/utils/offline/submit';
import { useOnline } from '@/hooks/useOnline';
import { fmtTime } from '@/utils/format';

const KIND_LABEL = { OUTBOUND: { text: '领用', color: 'blue' }, RETURN: { text: '归还', color: 'cyan' } } as const;

/** "待同步"徽标按钮 + 抽屉: 查看离线暂存的领用/归还, 手动同步, 查看失败原因 */
export default function OfflineQueueButton({ size = 'middle' }: { size?: 'small' | 'middle' | 'large' }) {
  const { pending, failed, syncing } = useOfflineQueue();
  const online = useOnline();
  const [open, setOpen] = useState(false);
  const { message, notification } = App.useApp();

  // 后台自动重放后给出结果提示
  useEffect(
    () =>
      onReplayed((r) => {
        if (r.succeeded.length) message.success(`离线暂存的 ${r.succeeded.length} 张单据已自动提交`);
        if (r.failed.length)
          notification.warning({
            message: `${r.failed.length} 张离线单据提交失败`,
            description: r.failed.map((f) => `${f.summary}: ${f.errorMessage}`).join('\n'),
            duration: 8,
          });
      }),
    [message, notification],
  );

  const total = pending.length + failed.length;
  if (total === 0 && !open) return null;

  const syncNow = async () => {
    if (!online) {
      message.warning('当前离线, 联网后会自动提交');
      return;
    }
    const r = await replayQueue();
    if (!r.succeeded.length && !r.failed.length && r.interrupted) message.warning('暂时无法连接服务器, 稍后自动重试');
  };

  return (
    <>
      <Badge count={pending.length} size="small" offset={[-4, 4]}>
        <Badge dot={failed.length > 0} offset={[-2, 2]} color="red">
          <Button size={size} icon={<CloudSyncOutlined spin={syncing} />} onClick={() => setOpen(true)}>
            待同步
          </Button>
        </Badge>
      </Badge>
      <Drawer
        title="离线暂存单据"
        placement="bottom"
        height="70%"
        open={open}
        onClose={() => setOpen(false)}
        extra={
          <Button type="primary" icon={<CloudSyncOutlined />} loading={syncing} onClick={syncNow} disabled={pending.length === 0}>
            立即同步
          </Button>
        }
      >
        <Typography.Paragraph type="secondary" style={{ fontSize: 12 }}>
          离线时提交的领用/归还会暂存在本机, 联网后按提交顺序自动上传; 每张单据带唯一幂等键, 重复上传不会重复出库。
          {!online && <Tag color="orange" style={{ marginInlineStart: 8 }}>当前离线</Tag>}
        </Typography.Paragraph>
        <Tabs
          items={[
            {
              key: 'pending',
              label: `待提交 (${pending.length})`,
              children: pending.length ? (
                <List
                  dataSource={pending}
                  renderItem={(t) => (
                    <List.Item
                      actions={[
                        <Popconfirm key="del" title="删除后该单据不会再提交, 确定?" onConfirm={() => removePending(t.id)}>
                          <Button type="text" danger icon={<DeleteOutlined />} aria-label="删除" />
                        </Popconfirm>,
                      ]}
                    >
                      <List.Item.Meta
                        title={
                          <Space size={4} wrap>
                            <Tag color={KIND_LABEL[t.kind].color}>{KIND_LABEL[t.kind].text}</Tag>
                            <span>{t.summary}</span>
                          </Space>
                        }
                        description={
                          <span style={{ fontSize: 12 }}>
                            暂存于 {fmtTime(t.createdAt)}
                            {t.attempts > 0 && ` · 已尝试 ${t.attempts} 次`}
                            {t.lastError && ` · ${t.lastError}`}
                          </span>
                        }
                      />
                    </List.Item>
                  )}
                />
              ) : (
                <Empty description="没有待提交的单据" />
              ),
            },
            {
              key: 'failed',
              label: <span style={failed.length ? { color: '#ff4d4f' } : undefined}>提交失败 ({failed.length})</span>,
              children: failed.length ? (
                <>
                  <List
                    dataSource={failed}
                    renderItem={(t) => (
                      <List.Item
                        actions={[
                          <Tooltip key="retry" title="重新提交(如库存已补充)">
                            <Button type="text" icon={<RedoOutlined />} aria-label="重试" onClick={() => retryFailed(t.id).then(syncNow)} />
                          </Tooltip>,
                          <Button key="del" type="text" danger icon={<DeleteOutlined />} aria-label="删除" onClick={() => clearFailed(t.id)} />,
                        ]}
                      >
                        <List.Item.Meta
                          title={
                            <Space size={4} wrap>
                              <Tag color={KIND_LABEL[t.kind].color}>{KIND_LABEL[t.kind].text}</Tag>
                              <span>{t.summary}</span>
                            </Space>
                          }
                          description={
                            <Typography.Text type="danger" style={{ fontSize: 12 }}>
                              [{t.errorCode}] {t.errorMessage} · {fmtTime(t.failedAt)}
                            </Typography.Text>
                          }
                        />
                      </List.Item>
                    )}
                  />
                  <Button block onClick={() => clearFailed()}>清空失败记录</Button>
                </>
              ) : (
                <Empty description="没有失败记录" />
              ),
            },
          ]}
        />
      </Drawer>
    </>
  );
}
