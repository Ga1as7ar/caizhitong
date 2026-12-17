import { useCallback, useEffect, useState } from 'react';
import { PageContainer } from '@ant-design/pro-components';
import { App, Button, Card, Input, InputNumber, Space, Switch, Table, Tag, Typography } from 'antd';
import { ReloadOutlined, SaveOutlined, UndoOutlined } from '@ant-design/icons';
import { api } from '@/api/request';
import type { SysConfigVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import { friendlyMessage } from '@/utils/bizError';

/** 系统参数(管理员): 可编辑表格, 按 valueType 渲染输入控件, 逐行保存 */
export default function ConfigsPage() {
  const { message } = App.useApp();
  const [list, setList] = useState<SysConfigVO[]>([]);
  const [drafts, setDrafts] = useState<Record<string, string>>({});
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState<string>();

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setList(await api.get<SysConfigVO[]>('/system/configs'));
      setDrafts({});
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load().catch(() => undefined);
  }, [load]);

  const save = async (c: SysConfigVO) => {
    const value = drafts[c.configKey];
    if (value === undefined) return;
    if (c.valueType === 'JSON') {
      try {
        JSON.parse(value);
      } catch {
        message.error('JSON 格式不正确');
        return;
      }
    }
    setSaving(c.configKey);
    try {
      await api.put(`/system/configs/${encodeURIComponent(c.configKey)}`, { value }, { silent: true });
      message.success(`已保存 ${c.configKey}`);
      setList((l) => l.map((x) => (x.configKey === c.configKey ? { ...x, configValue: value } : x)));
      setDrafts((d) => {
        const n = { ...d };
        delete n[c.configKey];
        return n;
      });
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setSaving(undefined);
    }
  };

  const editor = (c: SysConfigVO) => {
    const v = drafts[c.configKey] ?? c.configValue ?? '';
    const set = (nv: string) => setDrafts((d) => ({ ...d, [c.configKey]: nv }));
    switch (c.valueType) {
      case 'NUMBER':
        return <InputNumber style={{ width: 200 }} value={v === '' ? null : Number(v)} onChange={(n) => set(n === null ? '' : String(n))} />;
      case 'BOOLEAN':
        return <Switch checked={v === 'true'} onChange={(b) => set(String(b))} />;
      case 'JSON':
        return <Input.TextArea autoSize={{ minRows: 2, maxRows: 8 }} value={v} onChange={(e) => set(e.target.value)} style={{ fontFamily: 'monospace' }} />;
      default:
        return <Input value={v} onChange={(e) => set(e.target.value)} />;
    }
  };

  return (
    <PageContainer title="系统参数" extra={<Button icon={<ReloadOutlined />} onClick={load}>刷新</Button>}>
      <NoviceTip steps={['修改参数值(数字/开关/文本)', '点击该行“保存”立即生效']} />
      <Card size="small">
        <Table<SysConfigVO>
          rowKey="configKey"
          loading={loading}
          dataSource={list}
          pagination={false}
          scroll={{ x: 900 }}
          columns={[
            {
              title: '参数',
              dataIndex: 'configKey',
              width: 280,
              render: (k: string, c) => (
                <div>
                  <Typography.Text code>{k}</Typography.Text>
                  <div><Typography.Text type="secondary" style={{ fontSize: 12 }}>{c.description}</Typography.Text></div>
                </div>
              ),
            },
            { title: '类型', dataIndex: 'valueType', width: 90, render: (t: string) => <Tag>{t}</Tag> },
            { title: '值', render: (_, c) => editor(c) },
            {
              title: '操作',
              width: 150,
              render: (_, c) => {
                const dirty = drafts[c.configKey] !== undefined && drafts[c.configKey] !== c.configValue;
                return (
                  <Space>
                    <Button type="primary" size="small" icon={<SaveOutlined />} disabled={!dirty} loading={saving === c.configKey} onClick={() => save(c)}>保存</Button>
                    {dirty && (
                      <Button size="small" icon={<UndoOutlined />} aria-label="撤销"
                        onClick={() => setDrafts((d) => { const n = { ...d }; delete n[c.configKey]; return n; })} />
                    )}
                  </Space>
                );
              },
            },
          ]}
        />
      </Card>
    </PageContainer>
  );
}
