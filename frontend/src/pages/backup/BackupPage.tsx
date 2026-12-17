import { useRef, useState } from 'react';
import { PageContainer, ProTable } from '@ant-design/pro-components';
import type { ActionType, ProColumns } from '@ant-design/pro-components';
import { App, Badge, Button, Popconfirm, Tooltip, Typography } from 'antd';
import { CloudUploadOutlined, DownloadOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { api, download } from '@/api/request';
import type { BackupRecordVO } from '@/api/types';
import { fmtTime } from '@/utils/format';
import { pageRequest } from '@/utils/proTableInsight';
import NoviceTip from '@/components/shared/NoviceTip';
import { fmtSize } from './backupLogic';

/** 数据备份(ADMIN): 记录列表、立即备份、下载 */
export default function BackupPage() {
  const { message } = App.useApp();
  const actionRef = useRef<ActionType>(null);
  const [running, setRunning] = useState(false);

  const runNow = async () => {
    setRunning(true);
    try {
      await api.post('/backups/run', undefined, { timeout: 600000 });
      message.success('备份完成');
      actionRef.current?.reload();
    } finally {
      setRunning(false);
    }
  };

  const columns: ProColumns<BackupRecordVO>[] = [
    { title: '文件名', dataIndex: 'fileName', ellipsis: true },
    { title: '大小', dataIndex: 'sizeBytes', width: 110, align: 'right', render: (_, r) => fmtSize(r.sizeBytes) },
    {
      title: '状态', dataIndex: 'status', width: 100,
      render: (_, r) => (
        <Tooltip title={r.message}>
          <Badge status={r.status === 'SUCCESS' ? 'success' : 'error'} text={r.status === 'SUCCESS' ? '成功' : '失败'} />
        </Tooltip>
      ),
    },
    { title: '开始时间', dataIndex: 'startedAt', width: 160, render: (_, r) => fmtTime(r.startedAt) },
    {
      title: '耗时', key: 'cost', width: 100,
      render: (_, r) => (r.finishedAt ? `${Math.max(0, dayjs(r.finishedAt).diff(dayjs(r.startedAt), 'second'))} 秒` : '-'),
    },
    { title: '说明', dataIndex: 'message', ellipsis: true, render: (_, r) => r.message ?? '-' },
    {
      title: '操作', valueType: 'option', width: 90,
      render: (_, r) => r.status === 'SUCCESS' ? [
        <a key="dl" onClick={() => download(`/backups/${r.id}/download`, undefined, r.fileName)}><DownloadOutlined /> 下载</a>,
      ] : [],
    },
  ];

  return (
    <PageContainer title="数据备份">
      <NoviceTip title="备份说明" steps={['系统每日 02:30 自动全量备份', '重要操作前可点“立即备份”', '下载备份文件并异地保存']} />
      <ProTable<BackupRecordVO>
        rowKey="id"
        actionRef={actionRef}
        columns={columns}
        search={false}
        request={pageRequest<BackupRecordVO>('/backups')}
        pagination={{ defaultPageSize: 20 }}
        scroll={{ x: 900 }}
        headerTitle={<Typography.Text type="secondary">备份文件按系统配置保留天数自动清理</Typography.Text>}
        toolBarRender={() => [
          <Popconfirm key="run" title="立即执行一次全量备份？" description="数据量较大时可能需要几分钟" onConfirm={runNow}>
            <Button type="primary" icon={<CloudUploadOutlined />} loading={running}>立即备份</Button>
          </Popconfirm>,
        ]}
      />
    </PageContainer>
  );
}
