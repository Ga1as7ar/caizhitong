import { useEffect, useMemo, useState } from 'react';
import { Alert, Button, Card, Col, DatePicker, Form, Progress, Row, Space, Statistic, Steps, Table, Tag, Typography } from 'antd';
import type { TableColumnsType } from 'antd';
import { ThunderboltOutlined, FileExcelOutlined, FilePdfOutlined, CheckCircleFilled } from '@ant-design/icons';
import type { Dayjs } from 'dayjs';
import dayjs from 'dayjs';
import { api, download } from '@/api/request';
import type { FundRow, SemesterVO } from '@/api/types';
import { fmtMoney } from '@/utils/format';
import { useAppStore } from '@/stores/app';
import ProjectSelect from '@/components/shared/ProjectSelect';
import NoviceTip from '@/components/shared/NoviceTip';
import { SemesterSelect, loadCurrentSemester, loadSemesters } from './selects';
import { budgetPercent, budgetStatus, fundTotals } from './reportLogic';

interface FormValues {
  semesterCode?: string;
  projectNo?: string;
  range?: [Dayjs, Dayjs];
}

const PROJECT_TYPE: Record<string, { text: string; color: string }> = {
  TEACHING: { text: '教学', color: 'blue' },
  RESEARCH: { text: '科研', color: 'purple' },
  OTHER: { text: '其他', color: 'default' },
};

function toQuery(v: FormValues): Record<string, string> {
  const q: Record<string, string> = {};
  if (v.semesterCode) q.semesterCode = v.semesterCode;
  if (v.projectNo) q.projectNo = v.projectNo;
  if (v.range?.[0]) q.from = v.range[0].format('YYYY-MM-DD');
  if (v.range?.[1]) q.to = v.range[1].format('YYYY-MM-DD');
  return q;
}

/** 经费对应表: 选择学期/项目 → 一键生成 → 导出财务模板(演示重点) */
export default function FundMappingTab() {
  const [form] = Form.useForm<FormValues>();
  const setSemesterCode = useAppStore((s) => s.setSemesterCode);
  const [rows, setRows] = useState<FundRow[]>();
  const [query, setQuery] = useState<Record<string, string>>({});
  const [loading, setLoading] = useState(false);
  const [exporting, setExporting] = useState<string>();
  const [costMs, setCostMs] = useState<number>();

  useEffect(() => {
    // 仅首次进入时设置默认学期及其起止日期(上次选择的学期优先, 否则当前学期)
    const remembered = useAppStore.getState().semesterCode;
    const apply = (s?: SemesterVO) =>
      s && form.setFieldsValue({ semesterCode: s.code, range: [dayjs(s.startDate), dayjs(s.endDate)] });
    if (remembered) {
      loadSemesters().then((list) => apply(list.find((x) => x.code === remembered))).catch(() => undefined);
      form.setFieldsValue({ semesterCode: remembered });
    } else {
      loadCurrentSemester().then(apply).catch(() => undefined);
    }
  }, [form]);

  /** 切换学期时, 时间范围默认填为学期起止日期 */
  const onSemesterChange = async (code?: string) => {
    const list = await loadSemesters().catch(() => [] as SemesterVO[]);
    const s = list.find((x) => x.code === code);
    form.setFieldsValue({ range: s ? [dayjs(s.startDate), dayjs(s.endDate)] : undefined });
  };

  const generate = async () => {
    const v = await form.validateFields();
    const q = toQuery(v);
    setSemesterCode(v.semesterCode);
    setLoading(true);
    const t0 = performance.now();
    try {
      const r = await api.get<FundRow[]>('/reports/preview/fund-mapping', q);
      setRows(r ?? []);
      setQuery(q);
      setCostMs(Math.round(performance.now() - t0));
    } finally {
      setLoading(false);
    }
  };

  const exportAs = async (format: 'xlsx' | 'pdf') => {
    setExporting(format);
    try {
      await download('/reports/fund-mapping', { ...query, format }, `经费对应表_${query.semesterCode ?? dayjs().format('YYYYMMDD')}.${format}`);
    } finally {
      setExporting(undefined);
    }
  };

  const totals = useMemo(() => fundTotals(rows ?? []), [rows]);
  const step = rows ? 2 : 0;

  const columns: TableColumnsType<FundRow> = [
    { title: '项目号', dataIndex: 'projectNo', width: 130, fixed: 'left' },
    { title: '项目名称', dataIndex: 'projectName', width: 180, ellipsis: true },
    {
      title: '类型', dataIndex: 'projectType', width: 80,
      render: (v: string) => <Tag color={PROJECT_TYPE[v]?.color}>{PROJECT_TYPE[v]?.text ?? v}</Tag>,
    },
    { title: '经费卡号', dataIndex: 'fundCode', width: 130, render: (v?: string) => v ?? '-' },
    { title: '负责人', dataIndex: 'ownerName', width: 90, render: (v?: string) => v ?? '-' },
    { title: '课程代码', dataIndex: 'courseCode', width: 110, render: (v?: string) => v ?? '-' },
    { title: '领用笔数', dataIndex: 'txnCount', width: 90, align: 'right' },
    { title: '领用金额', dataIndex: 'outAmount', width: 120, align: 'right', render: fmtMoney },
    { title: '归还金额', dataIndex: 'returnAmount', width: 120, align: 'right', render: fmtMoney },
    { title: '净支出', dataIndex: 'netAmount', width: 130, align: 'right', render: (v: number) => <b>{fmtMoney(v)}</b> },
    { title: '预算', dataIndex: 'budgetAmount', width: 120, align: 'right', render: (v?: number) => (v ? fmtMoney(v) : '-') },
    {
      title: '预算使用率', key: 'rate', width: 170,
      render: (_: unknown, r) => {
        const p = budgetPercent(r);
        if (p === undefined) return <Typography.Text type="secondary">未设预算</Typography.Text>;
        return (
          <Progress
            percent={Math.min(100, p)}
            size="small"
            status={budgetStatus(p)}
            strokeColor={p >= 100 ? '#ff4d4f' : p >= 80 ? '#fa8c16' : undefined}
            format={() => `${p}%`}
          />
        );
      },
    },
  ];

  return (
    <>
      <NoviceTip
        title="一键生成经费对应表（原需 3 天，现在 5 分钟）"
        steps={['选择学期（默认当前学期）', '可选项目号/时间范围', '点击“生成经费对应表”', '导出财务模板交财务处']}
      />
      <Card
        size="small"
        style={{ borderColor: '#91caff', background: 'linear-gradient(135deg,#f0f7ff 0%,#ffffff 60%)' }}
      >
        <Steps
          size="small"
          current={step}
          style={{ marginBottom: 16, maxWidth: 640 }}
          items={[{ title: '选择学期与项目' }, { title: '生成经费对应表' }, { title: '导出财务模板' }]}
        />
        <Form form={form} layout="vertical">
          <Row gutter={12} align="bottom">
            <Col xs={24} sm={12} lg={5}>
              <Form.Item name="semesterCode" label="学期" rules={[{ required: true, message: '请选择学期' }]}>
                <SemesterSelect onChange={onSemesterChange} />
              </Form.Item>
            </Col>
            <Col xs={24} sm={12} lg={6}>
              <Form.Item name="projectNo" label="项目号 / 课程">
                <ProjectSelect placeholder="全部项目" />
              </Form.Item>
            </Col>
            <Col xs={24} sm={12} lg={7}>
              <Form.Item name="range" label="时间范围（默认整个学期）">
                <DatePicker.RangePicker style={{ width: '100%' }} />
              </Form.Item>
            </Col>
            <Col xs={24} sm={12} lg={6}>
              <Form.Item>
                <Button
                  type="primary"
                  size="large"
                  block
                  icon={<ThunderboltOutlined />}
                  loading={loading}
                  onClick={generate}
                  style={{ fontWeight: 600, boxShadow: '0 4px 12px rgba(22,119,255,.35)' }}
                >
                  生成经费对应表
                </Button>
              </Form.Item>
            </Col>
          </Row>
        </Form>
      </Card>

      {rows && (
        <>
          <Alert
            style={{ marginTop: 12 }}
            type="success"
            showIcon
            icon={<CheckCircleFilled />}
            message={
              <Space wrap>
                <span>经费对应表已生成{costMs !== undefined ? `（耗时 ${costMs < 1000 ? '不到 1' : (costMs / 1000).toFixed(1)} 秒）` : ''}，请核对后导出财务模板</span>
              </Space>
            }
            action={
              <Space wrap>
                <Button type="primary" icon={<FileExcelOutlined />} loading={exporting === 'xlsx'} onClick={() => exportAs('xlsx')}>
                  导出财务模板（Excel）
                </Button>
                <Button icon={<FilePdfOutlined />} loading={exporting === 'pdf'} onClick={() => exportAs('pdf')}>导出 PDF</Button>
              </Space>
            }
          />
          <Row gutter={[12, 12]} style={{ marginTop: 12 }}>
            <Col xs={12} md={6}><Card size="small"><Statistic title="涉及项目" value={totals.projectCount} suffix="个" /></Card></Col>
            <Col xs={12} md={6}><Card size="small"><Statistic title="领用笔数" value={totals.txnCount} suffix="笔" /></Card></Col>
            <Col xs={12} md={6}><Card size="small"><Statistic title="领用金额" value={totals.outAmount} formatter={(v) => fmtMoney(Number(v))} /></Card></Col>
            <Col xs={12} md={6}>
              <Card size="small">
                <Statistic title="净支出合计" value={totals.netAmount} formatter={(v) => fmtMoney(Number(v))} valueStyle={{ color: '#cf1322' }} />
              </Card>
            </Col>
          </Row>
          <Card size="small" style={{ marginTop: 12 }} title="按项目号 / 经费卡汇总">
            <Table<FundRow>
              size="small"
              bordered
              rowKey="projectNo"
              columns={columns}
              dataSource={rows}
              pagination={false}
              scroll={{ x: 1500, y: 520 }}
              summary={() =>
                rows.length > 0 ? (
                  <Table.Summary fixed>
                    <Table.Summary.Row style={{ background: '#fafafa', fontWeight: 600 }}>
                      <Table.Summary.Cell index={0} colSpan={6}>合计（{totals.projectCount} 个项目）</Table.Summary.Cell>
                      <Table.Summary.Cell index={6} align="right">{totals.txnCount}</Table.Summary.Cell>
                      <Table.Summary.Cell index={7} align="right">{fmtMoney(totals.outAmount)}</Table.Summary.Cell>
                      <Table.Summary.Cell index={8} align="right">{fmtMoney(totals.returnAmount)}</Table.Summary.Cell>
                      <Table.Summary.Cell index={9} align="right">
                        <Typography.Text type="danger" strong>{fmtMoney(totals.netAmount)}</Typography.Text>
                      </Table.Summary.Cell>
                      <Table.Summary.Cell index={10} align="right">{totals.budgetAmount ? fmtMoney(totals.budgetAmount) : '-'}</Table.Summary.Cell>
                      <Table.Summary.Cell index={11} />
                    </Table.Summary.Row>
                  </Table.Summary>
                ) : null
              }
            />
          </Card>
        </>
      )}
    </>
  );
}
