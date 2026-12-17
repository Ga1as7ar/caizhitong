import { useState } from 'react';
import { Button, Space } from 'antd';
import { FileExcelOutlined, FilePdfOutlined } from '@ant-design/icons';
import { download } from '@/api/request';

/** Excel + PDF 双格式导出按钮, 调用 GET path?format=xlsx|pdf&...params */
export default function ExportButtons({ path, params, name }: { path: string; params?: object; name: string }) {
  const [loading, setLoading] = useState<string>();
  const run = async (format: 'xlsx' | 'pdf') => {
    setLoading(format);
    try {
      await download(path, { ...params, format }, `${name}.${format}`);
    } finally {
      setLoading(undefined);
    }
  };
  return (
    <Space>
      <Button icon={<FileExcelOutlined />} loading={loading === 'xlsx'} onClick={() => run('xlsx')}>导出 Excel</Button>
      <Button icon={<FilePdfOutlined />} loading={loading === 'pdf'} onClick={() => run('pdf')}>导出 PDF</Button>
    </Space>
  );
}
