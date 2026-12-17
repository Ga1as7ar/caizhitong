import { PageContainer, ProTable, type ProColumns } from '@ant-design/pro-components';
import { Descriptions, Tag, Typography } from 'antd';
import type { AuditLogVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import UserSelect from '@/components/shared/UserSelect';
import { splitRange, toProTableRequest } from '@/utils/proTable';
import { fmtTime } from '@/utils/format';

const MODULES: Record<string, { text: string }> = {
  AUTH: { text: '认证' },
  USER: { text: '用户' },
  CATEGORY: { text: '类目' },
  ITEM: { text: '材料' },
  PROJECT: { text: '项目' },
  SUPPLIER: { text: '供应商' },
  SEMESTER: { text: '学期' },
  STOCK: { text: '库存' },
  STOCKTAKE: { text: '盘点' },
  LABEL: { text: '标签' },
  REPORT: { text: '报表' },
  ALERT: { text: '预警' },
  PURCHASE: { text: '采购' },
  FILE: { text: '文件' },
  SYSTEM: { text: '系统' },
  BACKUP: { text: '备份' },
};

function DetailJson({ detail }: { detail: unknown }) {
  let v = detail;
  if (typeof v === 'string') {
    try {
      v = JSON.parse(v);
    } catch {
      /* 原样显示 */
    }
  }
  return (
    <pre style={{ margin: 0, maxHeight: 320, overflow: 'auto', background: '#fafafa', padding: 8, borderRadius: 6, fontSize: 12 }}>
      {typeof v === 'string' ? v : JSON.stringify(v, null, 2)}
    </pre>
  );
}

/** 审计日志(管理员, 等保): 时间范围/模块/用户筛选, 展开查看 detail JSON */
export default function AuditLogsPage() {
  const columns: ProColumns<AuditLogVO>[] = [
    { title: '时间', dataIndex: 'createdAt', search: false, width: 150, render: (_, r) => fmtTime(r.createdAt) },
    { title: '时间范围', dataIndex: 'range', valueType: 'dateTimeRange', hideInTable: true },
    { title: '用户', dataIndex: 'userId', render: (_, r) => r.username ?? '-', renderFormItem: () => <UserSelect /> },
    { title: '模块', dataIndex: 'module', valueType: 'select', valueEnum: MODULES, render: (_, r) => <Tag>{MODULES[r.module]?.text ?? r.module}</Tag> },
    { title: '操作', dataIndex: 'action' },
    { title: '对象', dataIndex: 'target', search: false, ellipsis: true },
    {
      title: '结果',
      dataIndex: 'success',
      valueType: 'select',
      valueEnum: { true: { text: '成功', status: 'Success' }, false: { text: '失败', status: 'Error' } },
      render: (_, r) => (r.success ? <Tag color="green">成功</Tag> : <Tag color="red">失败</Tag>),
    },
    { title: '关键字', dataIndex: 'keyword', hideInTable: true },
    { title: 'IP', dataIndex: 'ip', search: false, responsive: ['lg'] },
    { title: '耗时', dataIndex: 'costMs', search: false, render: (_, r) => (r.costMs !== undefined ? `${r.costMs} ms` : '-'), responsive: ['lg'] },
  ];

  return (
    <PageContainer title="审计日志">
      <NoviceTip steps={['选择时间范围、模块或用户筛选', '点击行首“+”展开查看请求详情 JSON']} />
      <ProTable<AuditLogVO>
        rowKey="id"
        columns={columns}
        request={toProTableRequest<AuditLogVO>('/audit-logs', { transform: (q) => splitRange(q, 'range') })}
        search={{ labelWidth: 'auto' }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        scroll={{ x: 1000 }}
        expandable={{
          rowExpandable: (r) => r.detail !== undefined || !!r.errorMsg || !!r.userAgent,
          expandedRowRender: (r) => (
            <Descriptions size="small" column={1}>
              {r.errorMsg && <Descriptions.Item label="错误信息"><Typography.Text type="danger">{r.errorMsg}</Typography.Text></Descriptions.Item>}
              {r.userAgent && <Descriptions.Item label="UA">{r.userAgent}</Descriptions.Item>}
              {r.detail !== undefined && <Descriptions.Item label="详情"><DetailJson detail={r.detail} /></Descriptions.Item>}
            </Descriptions>
          ),
        }}
      />
    </PageContainer>
  );
}
