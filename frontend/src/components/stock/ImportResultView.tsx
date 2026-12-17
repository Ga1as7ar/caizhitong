import { Alert, Table } from 'antd';
import type { ImportResult } from '@/api/types';

/** Excel 导入结果: 成功/失败数 + 错误行明细 */
export default function ImportResultView({ result }: { result: ImportResult }) {
  return (
    <>
      <Alert
        type={result.failed ? (result.success ? 'warning' : 'error') : 'success'}
        showIcon
        message={`导入完成: 成功 ${result.success} 行, 失败 ${result.failed} 行`}
        style={{ marginBottom: 12 }}
      />
      {result.errors?.length > 0 && (
        <Table
          size="small"
          rowKey={(r) => `${r.row}-${r.message}`}
          dataSource={result.errors}
          pagination={result.errors.length > 10 ? { pageSize: 10 } : false}
          columns={[
            { title: 'Excel 行号', dataIndex: 'row', width: 100 },
            { title: '错误原因', dataIndex: 'message' },
          ]}
        />
      )}
    </>
  );
}
