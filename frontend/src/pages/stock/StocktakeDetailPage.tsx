import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { PageContainer } from '@ant-design/pro-components';
import {
  App, Badge, Button, Card, Descriptions, Input, InputNumber, Modal, Popconfirm, Progress, Result, Segmented, Space, Spin, Table, Typography,
} from 'antd';
import type { GetRef } from 'antd';
import { CheckOutlined, ScanOutlined, StopOutlined } from '@ant-design/icons';
import { api, ApiError } from '@/api/request';
import type { StocktakeDetailVO, StocktakeLineVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import QrScanner from '@/components/stock/QrScanner';
import { friendlyMessage } from '@/utils/bizError';
import { fmtQty, fmtTime } from '@/utils/format';
import { STOCKTAKE_STATUS_ENUM } from './enums';

type Filter = 'ALL' | 'UNCHECKED' | 'DIFF';

/** 从扫码内容提取批次号(CZT:B:xxx 或裸码), 用于本地定位行 */
const batchCodeOf = (code: string) => (code.startsWith('CZT:B:') ? code.slice(6) : code);

/** 盘点详情: 逐行录入实盘数 / 扫码录入, 进度条, 差异高亮, 完成/作废 */
export default function StocktakeDetailPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const { message } = App.useApp();
  const [data, setData] = useState<StocktakeDetailVO>();
  const [loading, setLoading] = useState(true);
  const [err, setErr] = useState<string>();
  const [filter, setFilter] = useState<Filter>('ALL');
  const [keyword, setKeyword] = useState('');
  const [saving, setSaving] = useState<number>();
  const [drafts, setDrafts] = useState<Record<number, number | null>>({});
  const [scanOpen, setScanOpen] = useState(false);
  const [scanCode, setScanCode] = useState<string>();
  const [scanQty, setScanQty] = useState<number | null>(null);
  const [scanSaving, setScanSaving] = useState(false);
  const [acting, setActing] = useState(false);
  const qtyRef = useRef<GetRef<typeof InputNumber>>(null);

  const load = useCallback(async () => {
    try {
      setData(await api.get<StocktakeDetailVO>(`/stocktakes/${id}`, undefined, { silent: true }));
      setErr(undefined);
    } catch (e) {
      setErr(e instanceof ApiError ? e.message : '加载失败');
    } finally {
      setLoading(false);
    }
  }, [id]);

  useEffect(() => {
    load();
  }, [load]);

  const patchLine = (line: StocktakeLineVO) =>
    setData((d) => {
      if (!d) return d;
      const lines = d.lines.map((l) => (l.id === line.id ? line : l));
      return {
        ...d,
        lines,
        checkedLines: lines.filter((l) => l.actualQty !== undefined && l.actualQty !== null).length,
        diffLines: lines.filter((l) => l.diffQty !== undefined && l.diffQty !== null && l.diffQty !== 0).length,
      };
    });

  const saveLine = async (line: StocktakeLineVO, qty: number | null | undefined) => {
    if (qty === null || qty === undefined || qty < 0) return;
    if (qty === line.actualQty) return;
    setSaving(line.id);
    try {
      const r = await api.put<StocktakeLineVO | undefined>(`/stocktakes/${id}/lines/${line.id}`, { actualQty: qty, remark: line.remark }, { silent: true });
      patchLine(r && typeof r === 'object' && 'id' in r ? r : { ...line, actualQty: qty, diffQty: qty - line.bookQty });
      setDrafts((d) => {
        const n = { ...d };
        delete n[line.id];
        return n;
      });
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setSaving(undefined);
    }
  };

  const onScanned = (code: string) => {
    setScanCode(code);
    const bc = batchCodeOf(code);
    const line = data?.lines.find((l) => l.batchCode === bc);
    setScanQty(line ? line.actualQty ?? line.bookQty : null);
    setTimeout(() => qtyRef.current?.focus(), 100);
  };

  const submitScan = async () => {
    if (!scanCode || scanQty === null || scanQty < 0) return;
    setScanSaving(true);
    try {
      const line = await api.post<StocktakeLineVO>(`/stocktakes/${id}/scan`, { code: scanCode, actualQty: scanQty }, { silent: true });
      patchLine(line);
      message.success(`${line.itemName} (${line.batchCode}) 已录入 ${fmtQty(scanQty, line.unit)}`);
      setScanCode(undefined);
      setScanQty(null);
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setScanSaving(false);
    }
  };

  const complete = async () => {
    setActing(true);
    try {
      await api.post(`/stocktakes/${id}/complete`, undefined, { silent: true });
      message.success('盘点已完成, 差异已生成调整单');
      load();
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setActing(false);
    }
  };

  const cancel = async () => {
    setActing(true);
    try {
      await api.post(`/stocktakes/${id}/cancel`, undefined, { silent: true });
      message.success('盘点单已作废');
      load();
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setActing(false);
    }
  };

  const lines = useMemo(() => {
    const kw = keyword.trim().toLowerCase();
    return (data?.lines ?? []).filter((l) => {
      if (filter === 'UNCHECKED' && l.actualQty !== undefined && l.actualQty !== null) return false;
      if (filter === 'DIFF' && !l.diffQty) return false;
      if (kw && ![l.itemName, l.itemCode, l.batchCode, l.location ?? ''].some((s) => s.toLowerCase().includes(kw))) return false;
      return true;
    });
  }, [data, filter, keyword]);

  if (loading) return <Spin style={{ display: 'block', padding: 80 }} />;
  if (err || !data) return <Result status="404" title="盘点单不存在" subTitle={err} extra={<Button onClick={() => navigate('/stock/stocktakes')}>返回列表</Button>} />;

  const editable = data.status === 'IN_PROGRESS';
  const percent = data.totalLines ? Math.round((data.checkedLines / data.totalLines) * 100) : 0;
  const st = STOCKTAKE_STATUS_ENUM[data.status];
  const scanLine = scanCode ? data.lines.find((l) => l.batchCode === batchCodeOf(scanCode)) : undefined;

  return (
    <PageContainer
      title={`${data.title}`}
      subTitle={data.stocktakeNo}
      onBack={() => navigate('/stock/stocktakes')}
      extra={
        editable && (
          <Space wrap>
            <Button icon={<ScanOutlined />} type="primary" ghost onClick={() => setScanOpen(true)}>扫码录入</Button>
            <Popconfirm title="确认作废该盘点单?" onConfirm={cancel}>
              <Button danger icon={<StopOutlined />} loading={acting}>作废</Button>
            </Popconfirm>
            <Popconfirm
              title="完成盘点"
              description={
                data.checkedLines < data.totalLines
                  ? `还有 ${data.totalLines - data.checkedLines} 行未盘点(未盘点行不调整), 确认完成?`
                  : `共 ${data.diffLines} 行差异, 将生成盘点调整单并修改库存, 确认?`
              }
              onConfirm={complete}
            >
              <Button type="primary" icon={<CheckOutlined />} loading={acting}>完成盘点</Button>
            </Popconfirm>
          </Space>
        )
      }
    >
      <NoviceTip steps={['点“扫码录入”扫批次标签后输入实盘数', '或在表格“实盘数”列直接录入(回车/失焦保存)', '红色=盘亏, 绿色=盘盈', '全部核对后点“完成盘点”']} />
      <Card size="small" style={{ marginBottom: 12 }}>
        <Descriptions size="small" column={{ xs: 1, sm: 2, lg: 4 }}>
          <Descriptions.Item label="状态"><Badge status={st.status.toLowerCase() as 'processing'} text={st.text} /></Descriptions.Item>
          <Descriptions.Item label="范围">{data.categoryName ?? '全部'}</Descriptions.Item>
          <Descriptions.Item label="创建">{data.creatorName} · {fmtTime(data.createdAt)}</Descriptions.Item>
          {data.finishedAt && <Descriptions.Item label="完成时间">{fmtTime(data.finishedAt)}</Descriptions.Item>}
          {data.adjustDocId && (
            <Descriptions.Item label="调整单"><a onClick={() => navigate(`/stock/documents/${data.adjustDocId}`)}>查看调整单</a></Descriptions.Item>
          )}
        </Descriptions>
        <Progress percent={percent} format={() => `已盘 ${data.checkedLines}/${data.totalLines}`} status={editable ? 'active' : undefined} />
        <Typography.Text type={data.diffLines ? 'warning' : 'secondary'}>差异 {data.diffLines} 行</Typography.Text>
      </Card>
      <Card size="small">
        <Space wrap style={{ marginBottom: 12 }}>
          <Segmented<Filter>
            value={filter}
            onChange={setFilter}
            options={[
              { label: `全部 ${data.totalLines}`, value: 'ALL' },
              { label: `未盘 ${data.totalLines - data.checkedLines}`, value: 'UNCHECKED' },
              { label: `差异 ${data.diffLines}`, value: 'DIFF' },
            ]}
          />
          <Input.Search allowClear placeholder="材料/批次/货位" onSearch={setKeyword} onChange={(e) => !e.target.value && setKeyword('')} style={{ width: 240 }} />
        </Space>
        <Table<StocktakeLineVO>
          rowKey="id"
          size="small"
          dataSource={lines}
          pagination={{ defaultPageSize: 50, showSizeChanger: true }}
          scroll={{ x: 1000 }}
          rowClassName={(l) => (l.diffQty ? (l.diffQty < 0 ? 'czt-diff-loss' : 'czt-diff-gain') : '')}
          columns={[
            { title: '材料', render: (_, l) => <span>{l.itemName} <Typography.Text type="secondary" style={{ fontSize: 12 }}>{l.itemCode}</Typography.Text></span> },
            { title: '批次', dataIndex: 'batchCode' },
            { title: '货位', dataIndex: 'location', render: (v?: string) => v ?? '-' },
            { title: '账面数', dataIndex: 'bookQty', align: 'right', render: (v: number, l) => fmtQty(v, l.unit) },
            {
              title: '实盘数',
              width: 150,
              render: (_, l) =>
                editable ? (
                  <InputNumber
                    min={0}
                    precision={3}
                    style={{ width: 130 }}
                    placeholder="录入"
                    value={l.id in drafts ? drafts[l.id] : l.actualQty}
                    disabled={saving === l.id}
                    onChange={(v) => setDrafts((d) => ({ ...d, [l.id]: v }))}
                    onPressEnter={() => saveLine(l, drafts[l.id])}
                    onBlur={() => l.id in drafts && saveLine(l, drafts[l.id])}
                  />
                ) : (
                  fmtQty(l.actualQty, l.unit)
                ),
            },
            {
              title: '差异',
              dataIndex: 'diffQty',
              align: 'right',
              render: (v: number | undefined, l) =>
                v === undefined || v === null ? '-' : (
                  <Typography.Text strong type={v < 0 ? 'danger' : v > 0 ? 'success' : undefined}>
                    {v > 0 ? '+' : ''}{fmtQty(v, l.unit)}
                  </Typography.Text>
                ),
            },
            { title: '盘点人', dataIndex: 'checkedByName', render: (v?: string, l?: StocktakeLineVO) => (v ? `${v} ${fmtTime(l?.checkedAt)}` : '-') },
          ]}
        />
        <style>{'.czt-diff-loss > td { background: #fff1f0 !important; } .czt-diff-gain > td { background: #f6ffed !important; }'}</style>
      </Card>

      <Modal open={scanOpen} title="扫码录入实盘数" footer={null} onCancel={() => { setScanOpen(false); setScanCode(undefined); }} destroyOnHidden width={480}>
        <QrScanner active={scanOpen && !scanCode} onDetected={onScanned} height={220} manualPlaceholder="扫批次标签或输入批次号" />
        {scanCode && (
          <Card size="small" style={{ marginTop: 12 }}>
            {scanLine ? (
              <Descriptions size="small" column={1}>
                <Descriptions.Item label="材料">{scanLine.itemName}</Descriptions.Item>
                <Descriptions.Item label="批次">{scanLine.batchCode}</Descriptions.Item>
                <Descriptions.Item label="账面数">{fmtQty(scanLine.bookQty, scanLine.unit)}</Descriptions.Item>
              </Descriptions>
            ) : (
              <Typography.Text type="warning">码 {scanCode} 不在本地明细中, 提交后由服务器识别</Typography.Text>
            )}
            <Space.Compact style={{ width: '100%', marginTop: 8 }}>
              <InputNumber
                ref={qtyRef}
                size="large"
                min={0}
                precision={3}
                inputMode="decimal"
                style={{ flex: 1 }}
                placeholder="实盘数量"
                value={scanQty}
                onChange={setScanQty}
                onPressEnter={submitScan}
                addonAfter={scanLine?.unit}
              />
              <Button size="large" type="primary" loading={scanSaving} onClick={submitScan} disabled={scanQty === null}>保存并继续</Button>
            </Space.Compact>
            <Button type="link" onClick={() => setScanCode(undefined)}>重新扫码</Button>
          </Card>
        )}
      </Modal>
    </PageContainer>
  );
}
