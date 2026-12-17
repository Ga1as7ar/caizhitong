import { useState, type ReactNode } from 'react';
import { App, Button, Modal, Space, Typography, Upload } from 'antd';
import { DownloadOutlined, InboxOutlined } from '@ant-design/icons';
import { api, download } from '@/api/request';
import { friendlyMessage } from '@/utils/bizError';

/**
 * 通用 Excel 导入弹窗: 下载模板 + 拖拽上传 xlsx(multipart file) + 结果渲染。
 * T 为接口返回类型(ImportResult / DocDetailVO 等)。
 */
export default function ExcelImportModal<T>({
  open,
  onClose,
  title,
  uploadUrl,
  templateUrl,
  templateName,
  description,
  renderResult,
  onSuccess,
}: {
  open: boolean;
  onClose: () => void;
  title: string;
  uploadUrl: string;
  templateUrl?: string;
  templateName?: string;
  description?: ReactNode;
  renderResult: (r: T) => ReactNode;
  onSuccess?: (r: T) => void;
}) {
  const { message } = App.useApp();
  const [uploading, setUploading] = useState(false);
  const [result, setResult] = useState<T>();

  return (
    <Modal
      open={open}
      title={title}
      onCancel={onClose}
      afterOpenChange={(o) => !o && setResult(undefined)}
      footer={<Button onClick={onClose}>关闭</Button>}
      width={640}
      destroyOnHidden
    >
      <Space direction="vertical" style={{ width: '100%' }}>
        {description && <Typography.Paragraph type="secondary" style={{ marginBottom: 0 }}>{description}</Typography.Paragraph>}
        {templateUrl && (
          <Button icon={<DownloadOutlined />} onClick={() => download(templateUrl, undefined, templateName ?? '导入模板.xlsx').catch(() => undefined)}>
            下载导入模板
          </Button>
        )}
        <Upload.Dragger
          accept=".xlsx,.xls"
          maxCount={1}
          showUploadList={false}
          disabled={uploading}
          customRequest={async ({ file }) => {
            const fd = new FormData();
            fd.append('file', file as Blob);
            setUploading(true);
            try {
              const r = await api.upload<T>(uploadUrl, fd, { silent: true });
              setResult(r);
              onSuccess?.(r);
            } catch (e) {
              message.error(friendlyMessage(e));
            } finally {
              setUploading(false);
            }
          }}
        >
          <p className="ant-upload-drag-icon"><InboxOutlined /></p>
          <p className="ant-upload-text">{uploading ? '正在导入…' : '点击或拖拽 Excel 文件到此处上传'}</p>
          <p className="ant-upload-hint">仅支持 .xlsx, 请使用模板格式</p>
        </Upload.Dragger>
        {result !== undefined && renderResult(result)}
      </Space>
    </Modal>
  );
}
