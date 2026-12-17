import { useEffect, useRef, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import {
  EditableProTable,
  PageContainer,
  type EditableFormInstance,
  type ProColumns,
} from '@ant-design/pro-components';
import { App, Button, Card, Col, Form, Input, Result, Row, Space, Table, Tag, Typography } from 'antd';
import { FileExcelOutlined, PrinterOutlined, ScanOutlined, SendOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { api, authUrl } from '@/api/request';
import type { DocDetailVO, InboundReq, ItemVO, TxnVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import ItemSelect from '@/components/shared/ItemSelect';
import SupplierSelect from '@/components/shared/SupplierSelect';
import FileUpload from '@/components/shared/FileUpload';
import ScanModal from '@/components/stock/ScanModal';
import ExcelImportModal from '@/components/stock/ExcelImportModal';
import { friendlyMessage } from '@/utils/bizError';
import { resolveScan } from '@/utils/offline/scanCache';
import { fmtMoney, fmtQty } from '@/utils/format';
import { uuid } from '@/utils/uuid';

interface Row {
  key: string;
  itemId?: number;
  qty?: number;
  unitPrice?: number;
  productionDate?: string | dayjs.Dayjs;
  expireDate?: string | dayjs.Dayjs;
  location?: string;
  barcode?: string;
}

const toDate = (v?: string | dayjs.Dayjs | null) => (v ? (dayjs.isDayjs(v) ? v.format('YYYY-MM-DD') : String(v).slice(0, 10)) : undefined);

/** 入库: 多行录入(每行生成一个新批次) / 扫码添加 / Excel 批量导入, 完成后打印批次标签 */
export default function InboundPage() {
  const { message } = App.useApp();
  const navigate = useNavigate();
  const [sp, setSp] = useSearchParams();
  const [rows, setRows] = useState<Row[]>([{ key: uuid() }]);
  const [form] = Form.useForm<{ supplierId?: number; remark?: string; attachments?: number[] }>();
  const editRef = useRef<EditableFormInstance<Row>>(undefined);
  const itemCache = useRef(new Map<number, ItemVO>());
  const rowsRef = useRef(rows);
  rowsRef.current = rows;
  const [scanOpen, setScanOpen] = useState(false);
  const [importOpen, setImportOpen] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [doc, setDoc] = useState<DocDetailVO>();
  const [source, setSource] = useState<'MANUAL' | 'SCAN'>('MANUAL');

  const getItem = async (id: number) => {
    const c = itemCache.current.get(id);
    if (c) return c;
    const it = await api.get<ItemVO>(`/items/${id}`, undefined, { silent: true });
    itemCache.current.set(id, it);
    return it;
  };

  /** 添加材料行: 已有空行时填充, 同材料已有行时数量 +1 */
  const addItemRow = (item: ItemVO, fromScan: boolean) => {
    itemCache.current.set(item.id, item);
    const cur = rowsRef.current;
    const same = cur.find((r) => r.itemId === item.id);
    let next: Row[];
    if (same && fromScan) {
      next = cur.map((r) => (r.key === same.key ? { ...r, qty: (r.qty ?? 0) + 1 } : r));
      editRef.current?.setRowData?.(same.key, { qty: (same.qty ?? 0) + 1 });
    } else {
      const empty = cur.find((r) => !r.itemId);
      const row: Row = { key: empty?.key ?? uuid(), itemId: item.id, qty: 1, unitPrice: item.unitPrice, location: item.location };
      next = empty ? cur.map((r) => (r.key === empty.key ? row : r)) : [...cur, row];
      if (empty) editRef.current?.setRowData?.(empty.key, row);
    }
    setRows(next);
    if (fromScan) setSource('SCAN');
    message.success({ content: `已添加: ${item.name}`, duration: 1.2 });
  };

  const onScan = async (code: string) => {
    try {
      const { data } = await resolveScan(code);
      addItemRow(data.item, true);
    } catch (e) {
      message.error(friendlyMessage(e));
    }
  };

  // 从扫码页跳转过来: ?code= 或 ?itemId= 预填
  useEffect(() => {
    const code = sp.get('code');
    const itemId = sp.get('itemId');
    if (!code && !itemId) return;
    setSp({}, { replace: true });
    if (code) onScan(code);
    else if (itemId) getItem(Number(itemId)).then((it) => addItemRow(it, false)).catch(() => undefined);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const columns: ProColumns<Row>[] = [
    {
      title: '材料',
      dataIndex: 'itemId',
      width: 280,
      formItemProps: { rules: [{ required: true, message: '请选择材料' }] },
      renderFormItem: () => <ItemSelect style={{ width: '100%' }} />,
    },
    {
      title: '数量',
      dataIndex: 'qty',
      valueType: 'digit',
      width: 110,
      fieldProps: { min: 0.001, precision: 3, style: { width: '100%' } },
      formItemProps: { rules: [{ required: true, message: '必填' }] },
    },
    {
      title: '单价(元)',
      dataIndex: 'unitPrice',
      valueType: 'digit',
      width: 110,
      fieldProps: { min: 0, precision: 4, style: { width: '100%' } },
      tooltip: '默认取材料单价',
    },
    { title: '生产日期', dataIndex: 'productionDate', valueType: 'date', width: 140 },
    { title: '有效期至', dataIndex: 'expireDate', valueType: 'date', width: 140 },
    { title: '货位', dataIndex: 'location', width: 120 },
    { title: '厂商条码', dataIndex: 'barcode', width: 140, tooltip: '可空, 扫厂商原码时可匹配' },
    { title: '操作', valueType: 'option', width: 60 },
  ];

  const submit = async () => {
    try {
      await editRef.current?.validateFields();
    } catch {
      message.error('请完善标红的行');
      return;
    }
    const valid = rows.filter((r) => r.itemId);
    if (!valid.length) {
      message.warning('请至少录入一行材料');
      return;
    }
    if (valid.some((r) => !(Number(r.qty) > 0))) {
      message.error('数量必须大于 0');
      return;
    }
    const bad = valid.find((r) => r.productionDate && r.expireDate && toDate(r.productionDate)! > toDate(r.expireDate)!);
    if (bad) {
      message.error('有效期不能早于生产日期');
      return;
    }
    const h = form.getFieldsValue();
    const body: InboundReq = {
      supplierId: h.supplierId,
      remark: h.remark || undefined,
      source,
      attachments: h.attachments?.length ? h.attachments : undefined,
      lines: valid.map((r) => ({
        itemId: r.itemId!,
        qty: Number(r.qty),
        unitPrice: r.unitPrice ?? undefined,
        productionDate: toDate(r.productionDate),
        expireDate: toDate(r.expireDate),
        location: r.location || undefined,
        barcode: r.barcode || undefined,
      })),
    };
    setSubmitting(true);
    try {
      setDoc(await api.post<DocDetailVO>('/stock/inbound', body, { silent: true }));
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setSubmitting(false);
    }
  };

  const reset = () => {
    setDoc(undefined);
    setRows([{ key: uuid() }]);
    setSource('MANUAL');
    form.resetFields();
  };

  if (doc) {
    return (
      <PageContainer title="入库">
        <Card>
          <Result
            status="success"
            title="入库成功"
            subTitle={`单号 ${doc.docNo} · 共 ${doc.lines.length} 个批次 · 金额 ${fmtMoney(doc.totalAmount)}`}
            extra={[
              <Button key="print" type="primary" icon={<PrinterOutlined />} href={authUrl(`/labels/inbound/${doc.id}.pdf`)} target="_blank">
                打印批次标签
              </Button>,
              <Button key="pdf" href={authUrl(`/documents/${doc.id}/pdf`)} target="_blank">入库单 PDF</Button>,
              <Button key="detail" onClick={() => navigate(`/stock/documents/${doc.id}`)}>查看单据</Button>,
              <Button key="again" onClick={reset}>继续入库</Button>,
            ]}
          />
          <Table<TxnVO>
            size="small"
            rowKey="id"
            pagination={false}
            dataSource={doc.lines}
            scroll={{ x: 700 }}
            columns={[
              { title: '生成批次', dataIndex: 'batchCode', render: (v: string) => <Tag color="blue">{v}</Tag> },
              { title: '材料', render: (_, t) => `${t.itemName} (${t.itemCode})` },
              { title: '数量', render: (_, t) => fmtQty(t.qty, t.unit) },
              { title: '单价', dataIndex: 'unitPrice', render: (v: number) => fmtMoney(v) },
              { title: '金额', dataIndex: 'amount', render: (v: number) => fmtMoney(v) },
            ]}
          />
        </Card>
      </PageContainer>
    );
  }

  return (
    <PageContainer
      title="入库"
      extra={
        <Space wrap>
          <Button icon={<ScanOutlined />} onClick={() => setScanOpen(true)}>扫码添加</Button>
          <Button icon={<FileExcelOutlined />} onClick={() => setImportOpen(true)}>Excel 批量导入</Button>
        </Space>
      }
    >
      <NoviceTip steps={['逐行选择材料(或扫材料码)填写数量', '补充有效期/货位, 单价默认取材料单价', '选择供应商并上传合同/发票', '提交后打印批次标签贴到瓶身']} />
      <Card size="small" title="入库明细" style={{ marginBottom: 16 }}>
        <EditableProTable<Row>
          rowKey="key"
          editableFormRef={editRef}
          columns={columns}
          value={rows}
          onChange={(v) => setRows([...v])}
          scroll={{ x: 1100 }}
          recordCreatorProps={{ position: 'bottom', record: () => ({ key: uuid() }), creatorButtonText: '添加一行' }}
          editable={{
            type: 'multiple',
            editableKeys: rows.map((r) => r.key),
            actionRender: (_row, _cfg, doms) => [doms.delete],
            onValuesChange: (record, list) => {
              setRows(list);
              // 选中材料后, 单价/货位为空时自动带出材料默认值
              const prev = rowsRef.current.find((r) => r.key === record.key);
              if (record.itemId && record.itemId !== prev?.itemId) {
                getItem(record.itemId)
                  .then((it) => {
                    const patch: Partial<Row> = {};
                    if (record.unitPrice === undefined || record.unitPrice === null) patch.unitPrice = it.unitPrice;
                    if (!record.location && it.location) patch.location = it.location;
                    if (!record.qty) patch.qty = 1;
                    if (Object.keys(patch).length) {
                      editRef.current?.setRowData?.(record.key, patch);
                      setRows((rs) => rs.map((r) => (r.key === record.key ? { ...r, ...patch } : r)));
                    }
                  })
                  .catch(() => undefined);
              }
            },
          }}
        />
        <Typography.Text type="secondary" style={{ fontSize: 12 }}>
          共 {rows.filter((r) => r.itemId).length} 行, 合计 {fmtMoney(rows.reduce((s, r) => s + (Number(r.qty) || 0) * (Number(r.unitPrice) || 0), 0))}
        </Typography.Text>
      </Card>
      <Card size="small" title="入库信息">
        <Form form={form} layout="vertical">
          <Row gutter={16}>
            <Col xs={24} md={8}>
              <Form.Item name="supplierId" label="供应商"><SupplierSelect /></Form.Item>
            </Col>
            <Col xs={24} md={16}>
              <Form.Item name="remark" label="备注"><Input maxLength={200} placeholder="如: 采购合同号 / 到货说明" /></Form.Item>
            </Col>
          </Row>
          <Form.Item name="attachments" label="附件(合同 / 发票)">
            <FileUpload bizType="CONTRACT" max={5} />
          </Form.Item>
        </Form>
        <Button type="primary" size="large" icon={<SendOutlined />} loading={submitting} onClick={submit}>提交入库</Button>
      </Card>

      <ScanModal open={scanOpen} onClose={() => setScanOpen(false)} onDetected={onScan} title="扫码添加入库行"
        tip="扫描材料二维码(CZT:I:...)即可添加一行, 可连续扫描; 同一材料再次扫描数量 +1" />
      <ExcelImportModal<DocDetailVO>
        open={importOpen}
        onClose={() => setImportOpen(false)}
        title="Excel 批量入库"
        uploadUrl="/stock/inbound/import"
        templateUrl="/stock/inbound/import-template"
        templateName="入库导入模板.xlsx"
        description="模板列: 物料编码, 数量, 单价, 生产日期, 有效期, 货位, 供应商。上传后直接生成入库单。"
        renderResult={(d) => <Typography.Text type="success">已生成入库单 {d.docNo}, 共 {d.lines.length} 个批次</Typography.Text>}
        onSuccess={(d) => {
          setImportOpen(false);
          setDoc(d);
        }}
      />
    </PageContainer>
  );
}
