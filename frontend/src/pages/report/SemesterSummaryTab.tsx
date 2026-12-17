import { useEffect, useMemo, useState } from 'react';
import { Button, Card, Col, Form, Row, Space, Table, Typography } from 'antd';
import type { TableColumnsType } from 'antd';
import { SearchOutlined } from '@ant-design/icons';
import { api } from '@/api/request';
import type { SummaryRow } from '@/api/types';
import { fmtMoney, fmtQty } from '@/utils/format';
import { useAppStore } from '@/stores/app';
import CategoryTreeSelect from '@/components/shared/CategoryTreeSelect';
import ExportButtons from '@/components/shared/ExportButtons';
import NoviceTip from '@/components/shared/NoviceTip';
import { SemesterSelect, loadCurrentSemester } from './selects';
import CourseCodeInput from './CourseCodeInput';
import { categoryRowSpans, summaryTotals } from './reportLogic';

interface Query {
  semesterCode?: string;
  courseCode?: string;
  categoryId?: number;
}

const clean = (q: Query) =>
  Object.fromEntries(Object.entries(q).filter(([, v]) => v !== undefined && v !== null && v !== '')) as Query;

/** 学期耗材汇总: 按类目→材料汇总 领用/归还/报废/净耗 */
export default function SemesterSummaryTab() {
  const [form] = Form.useForm<Query>();
  const setSemesterCode = useAppStore((s) => s.setSemesterCode);
  const [rows, setRows] = useState<SummaryRow[]>();
  const [loading, setLoading] = useState(false);
  const [query, setQuery] = useState<Query>({});

  // 仅首次进入时设置默认学期: 上次选择的学期优先, 否则当前学期
  useEffect(() => {
    const remembered = useAppStore.getState().semesterCode;
    if (remembered) {
      form.setFieldsValue({ semesterCode: remembered });
      return;
    }
    loadCurrentSemester().then((s) => s && form.setFieldsValue({ semesterCode: s.code })).catch(() => undefined);
  }, [form]);

  const preview = async () => {
    const v = clean(await form.validateFields());
    setSemesterCode(v.semesterCode);
    setLoading(true);
    try {
      const r = await api.get<SummaryRow[]>('/reports/preview/semester-summary', v);
      setRows(r ?? []);
      setQuery(v);
    } finally {
      setLoading(false);
    }
  };

  const spans = useMemo(() => categoryRowSpans(rows ?? []), [rows]);
  const totals = useMemo(() => summaryTotals(rows ?? []), [rows]);

  const columns: TableColumnsType<SummaryRow> = [
    {
      title: '类目', dataIndex: 'categoryName', width: 140, fixed: 'left',
      onCell: (_r, i) => ({ rowSpan: spans[i ?? 0] }),
    },
    { title: '材料编码', dataIndex: 'itemCode', width: 110 },
    { title: '材料名称', dataIndex: 'itemName', width: 180, ellipsis: true },
    { title: '规格', dataIndex: 'spec', width: 120, ellipsis: true, render: (v?: string) => v ?? '-' },
    { title: '领用数量', dataIndex: 'outQty', align: 'right', width: 110, render: (v: number, r) => fmtQty(v, r.unit) },
    { title: '归还数量', dataIndex: 'returnQty', align: 'right', width: 110, render: (v: number, r) => fmtQty(v, r.unit) },
    { title: '报废数量', dataIndex: 'scrapQty', align: 'right', width: 110, render: (v: number, r) => fmtQty(v, r.unit) },
    { title: '净耗数量', dataIndex: 'netQty', align: 'right', width: 110, render: (v: number, r) => <b>{fmtQty(v, r.unit)}</b> },
    { title: '领用金额', dataIndex: 'outAmount', align: 'right', width: 120, render: fmtMoney },
    { title: '归还金额', dataIndex: 'returnAmount', align: 'right', width: 120, render: fmtMoney },
    { title: '净耗金额', dataIndex: 'netAmount', align: 'right', width: 130, render: (v: number) => <b>{fmtMoney(v)}</b> },
  ];

  return (
    <>
      <NoviceTip
        title="学期耗材汇总"
        steps={['选择学期（默认当前学期）', '可选填课程代码/类目', '点击“生成预览”核对数据', '导出 Excel 或 PDF']}
      />
      <Card size="small">
        <Form form={form} layout="vertical">
          <Row gutter={12} align="bottom">
            <Col xs={24} sm={12} lg={6}>
              <Form.Item name="semesterCode" label="学期" rules={[{ required: true, message: '请选择学期' }]}>
                <SemesterSelect />
              </Form.Item>
            </Col>
            <Col xs={24} sm={12} lg={6}>
              <Form.Item name="courseCode" label="课程代码">
                <CourseCodeInput />
              </Form.Item>
            </Col>
            <Col xs={24} sm={12} lg={6}>
              <Form.Item name="categoryId" label="类目">
                <CategoryTreeSelect />
              </Form.Item>
            </Col>
            <Col xs={24} sm={12} lg={6}>
              <Form.Item>
                <Button type="primary" icon={<SearchOutlined />} loading={loading} onClick={preview} block>生成预览</Button>
              </Form.Item>
            </Col>
          </Row>
        </Form>
      </Card>

      {rows && (
        <Card
          size="small"
          style={{ marginTop: 12 }}
          title={<Space>预览结果<Typography.Text type="secondary" style={{ fontSize: 12 }}>共 {rows.length} 种材料</Typography.Text></Space>}
          extra={<ExportButtons path="/reports/semester-summary" params={query} name={`学期耗材汇总_${query.semesterCode ?? ''}`} />}
        >
          <Table<SummaryRow>
            size="small"
            bordered
            rowKey={(r) => `${r.categoryName}-${r.itemCode}`}
            columns={columns}
            dataSource={rows}
            loading={loading}
            pagination={false}
            scroll={{ x: 1360, y: 520 }}
            summary={() =>
              rows.length > 0 ? (
                <Table.Summary fixed>
                  <Table.Summary.Row style={{ background: '#fafafa', fontWeight: 600 }}>
                    <Table.Summary.Cell index={0} colSpan={8}>合计（{totals.itemCount} 种材料）</Table.Summary.Cell>
                    <Table.Summary.Cell index={8} align="right">{fmtMoney(totals.outAmount)}</Table.Summary.Cell>
                    <Table.Summary.Cell index={9} align="right">{fmtMoney(totals.returnAmount)}</Table.Summary.Cell>
                    <Table.Summary.Cell index={10} align="right">
                      <Typography.Text type="danger" strong>{fmtMoney(totals.netAmount)}</Typography.Text>
                    </Table.Summary.Cell>
                  </Table.Summary.Row>
                </Table.Summary>
              ) : null
            }
          />
        </Card>
      )}
    </>
  );
}
