import { useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { PageContainer, ProTable } from '@ant-design/pro-components';
import type { ActionType, ProColumns } from '@ant-design/pro-components';
import {
  App, Button, Card, Col, Empty, InputNumber, Pagination, Radio, Row, Space, Tag, Typography,
} from 'antd';
import { FilePdfOutlined, PrinterOutlined, ClearOutlined } from '@ant-design/icons';
import { authUrl } from '@/api/request';
import type { BatchVO } from '@/api/types';
import { fmtDate, fmtQty } from '@/utils/format';
import { pageRequest } from '@/utils/proTableInsight';
import ItemSelect from '@/components/shared/ItemSelect';
import NoviceTip from '@/components/shared/NoviceTip';
import { LABEL_LAYOUTS, chunkPages, expandCopies, layoutSpec, type LabelLayout } from './labelLogic';
import { LabelPage, LayoutThumb } from './LabelSheet';
import './label.css';

const MM = 96 / 25.4; // 1mm 对应的 CSS 像素

/** 标签打印: 选择批次 → 选择版式 → 预览 → 生成 PDF / 浏览器打印 */
export default function LabelPrintPage() {
  const { message } = App.useApp();
  const actionRef = useRef<ActionType>(null);
  const [selected, setSelected] = useState<BatchVO[]>([]);
  const [copies, setCopies] = useState<Record<number, number>>({});
  const [layout, setLayout] = useState<LabelLayout>('A4_3x8');
  const [previewPage, setPreviewPage] = useState(1);
  const [printing, setPrinting] = useState(false);

  const spec = layoutSpec(layout);
  const perPage = spec.cols * spec.rows;
  const labels = useMemo(() => expandCopies(selected, copies), [selected, copies]);
  const pages = useMemo(() => chunkPages(labels, perPage), [labels, perPage]);
  const curPage = Math.min(previewPage, Math.max(1, pages.length));

  // 预览缩放: A4 宽 210mm ≈ 794px, 缩放到约 420px
  const previewWidth = layout === 'THERMAL_50x30' ? 300 : 420;
  const scale = previewWidth / (spec.pageWidth * MM);

  const openPdf = () => {
    if (!selected.length) {
      message.warning('请先勾选要打印的批次');
      return;
    }
    // 每个批次 ID 打一枚; 多份时按份数重复 ID
    const ids = labels.map((b) => b.id).join(',');
    window.open(authUrl('/labels/batches.pdf', { ids, layout }), '_blank', 'noopener');
  };

  const browserPrint = () => {
    if (!selected.length) {
      message.warning('请先勾选要打印的批次');
      return;
    }
    setPrinting(true);
    document.body.classList.add('czt-printing-labels');
    const cleanup = () => {
      document.body.classList.remove('czt-printing-labels');
      window.removeEventListener('afterprint', cleanup);
      setPrinting(false);
    };
    window.addEventListener('afterprint', cleanup);
    // 等待打印 DOM 渲染及二维码 SVG 完成后再调起打印
    setTimeout(() => {
      window.print();
      // 部分浏览器不触发 afterprint, 兜底清理
      setTimeout(cleanup, 1000);
    }, 300);
  };

  const columns: ProColumns<BatchVO>[] = [
    {
      title: '关键字', dataIndex: 'keyword', hideInTable: true,
      fieldProps: { placeholder: '批次号 / 材料名称 / 入库单号' },
    },
    {
      title: '材料', dataIndex: 'itemId', hideInTable: true,
      renderFormItem: () => <ItemSelect />,
    },
    { title: '批次号', dataIndex: 'batchCode', search: false, width: 150, copyable: true },
    {
      title: '材料', dataIndex: 'itemName', search: false, ellipsis: true,
      render: (_, r) => (
        <Space direction="vertical" size={0}>
          <span>{r.itemName}</span>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>{r.itemCode}</Typography.Text>
        </Space>
      ),
    },
    { title: '库存', dataIndex: 'quantity', search: false, width: 100, align: 'right', render: (_, r) => fmtQty(r.quantity, r.unit) },
    { title: '有效期', dataIndex: 'expireDate', search: false, width: 110, render: (_, r) => fmtDate(r.expireDate) },
    { title: '货位', dataIndex: 'location', search: false, width: 90 },
  ];

  return (
    <PageContainer title="标签打印" subTitle="批次二维码标签（内容 CZT:B:批次号）">
      <NoviceTip
        title="标签打印三步"
        steps={['勾选需要打印的批次（可跨页）', '选择标签纸版式并核对预览', '点击“生成 PDF”或“浏览器打印”']}
      />
      <Row gutter={[12, 12]}>
        <Col xs={24} xl={14}>
          <ProTable<BatchVO, { keyword?: string; itemId?: number }>
            rowKey="id"
            actionRef={actionRef}
            columns={columns}
            request={pageRequest<BatchVO>('/batches', { extra: { status: 'ACTIVE' } })}
            pagination={{ defaultPageSize: 10, showSizeChanger: true }}
            search={{ labelWidth: 'auto', span: { xs: 24, sm: 12, md: 12, lg: 12, xl: 12, xxl: 8 } }}
            scroll={{ x: 700 }}
            options={false}
            headerTitle="在库批次"
            rowSelection={{
              selectedRowKeys: selected.map((b) => b.id),
              preserveSelectedRowKeys: true,
              onChange: (_keys, rows) => {
                // 跨页保留: rows 中可能包含 undefined(其他页的行), 用已选列表补齐
                setSelected((prev) => {
                  const map = new Map(prev.map((b) => [b.id, b]));
                  return _keys
                    .map((k) => rows.find((r) => r?.id === k) ?? map.get(Number(k)))
                    .filter((b): b is BatchVO => !!b);
                });
              },
            }}
            tableAlertRender={({ selectedRowKeys, onCleanSelected }) => (
              <Space>已选 {selectedRowKeys.length} 个批次<a onClick={onCleanSelected}>清空</a></Space>
            )}
            tableAlertOptionRender={false}
          />
        </Col>
        <Col xs={24} xl={10}>
          <Card size="small" title="版式">
            <Radio.Group value={layout} onChange={(e) => { setLayout(e.target.value); setPreviewPage(1); }} style={{ width: '100%' }}>
              <Space direction="vertical" style={{ width: '100%' }}>
                {LABEL_LAYOUTS.map((l) => (
                  <Radio key={l.value} value={l.value} style={{ width: '100%' }}>
                    <Space align="center" size={12}>
                      <LayoutThumb spec={l} />
                      <span>
                        <Typography.Text strong>{l.title}</Typography.Text>
                        <br />
                        <Typography.Text type="secondary" style={{ fontSize: 12 }}>{l.desc}</Typography.Text>
                      </span>
                    </Space>
                  </Radio>
                ))}
              </Space>
            </Radio.Group>
          </Card>

          {selected.length > 0 && (
            <Card
              size="small"
              title="打印份数"
              style={{ marginTop: 12 }}
              extra={<Button size="small" type="link" icon={<ClearOutlined />} onClick={() => { setSelected([]); setCopies({}); }}>清空</Button>}
              styles={{ body: { maxHeight: 200, overflow: 'auto' } }}
            >
              {selected.map((b) => (
                <div key={b.id} style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', padding: '2px 0' }}>
                  <Typography.Text ellipsis style={{ maxWidth: '70%' }}>
                    <Tag>{b.batchCode}</Tag>{b.itemName}
                  </Typography.Text>
                  <InputNumber
                    size="small"
                    min={1}
                    max={99}
                    value={copies[b.id] ?? 1}
                    onChange={(v) => setCopies((c) => ({ ...c, [b.id]: Number(v ?? 1) }))}
                    addonAfter="张"
                    style={{ width: 100 }}
                  />
                </div>
              ))}
            </Card>
          )}

          <Card
            size="small"
            title={`预览（共 ${labels.length} 枚 / ${pages.length} 页）`}
            style={{ marginTop: 12 }}
            extra={
              <Space>
                <Button type="primary" icon={<FilePdfOutlined />} onClick={openPdf}>生成 PDF</Button>
                <Button icon={<PrinterOutlined />} onClick={browserPrint} loading={printing}>浏览器打印</Button>
              </Space>
            }
          >
            {pages.length === 0 ? (
              <Empty description="勾选左侧批次后在此预览标签样张" />
            ) : (
              <>
                <div style={{ width: previewWidth, height: spec.pageHeight * MM * scale, margin: '0 auto', overflow: 'hidden' }}>
                  <LabelPage
                    batches={pages[curPage - 1]}
                    spec={spec}
                    className="czt-label-preview-sheet"
                    style={{ transform: `scale(${scale})` }}
                  />
                </div>
                {pages.length > 1 && (
                  <Pagination
                    size="small"
                    style={{ marginTop: 8, textAlign: 'center' }}
                    current={curPage}
                    pageSize={1}
                    total={pages.length}
                    onChange={setPreviewPage}
                  />
                )}
                {Object.values(copies).some((c) => c > 1) && (
                  <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                    提示：多份标签在“生成 PDF”时按份数重复批次 ID 提交。
                  </Typography.Text>
                )}
              </>
            )}
          </Card>
        </Col>
      </Row>

      {/* 打印专用 DOM: 挂到 body 下, @media print 时只显示它 */}
      {pages.length > 0 &&
        createPortal(
          <div className={`czt-label-print-root${layout === 'THERMAL_50x30' ? ' thermal' : ''}`}>
            {pages.map((p, i) => (
              <LabelPage key={i} batches={p} spec={spec} className="czt-label-print-page" />
            ))}
          </div>,
          document.body,
        )}
    </PageContainer>
  );
}
