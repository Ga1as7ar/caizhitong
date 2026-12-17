import { useCallback, useEffect, useMemo, useState } from 'react';
import { PageContainer } from '@ant-design/pro-components';
import { App, Button, Card, Checkbox, Empty, Form, Input, InputNumber, Pagination, Result, Space, Spin, Tag, Typography } from 'antd';
import { FilePdfOutlined, RollbackOutlined, SearchOutlined } from '@ant-design/icons';
import { api, ApiError, authUrl } from '@/api/request';
import type { DocDetailVO, PageResult, ReturnReq, TxnVO } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import FileUpload from '@/components/shared/FileUpload';
import OfflineQueueButton from '@/components/stock/OfflineQueueDrawer';
import { friendlyMessage } from '@/utils/bizError';
import { fmtMoney, fmtQty, fmtTime } from '@/utils/format';
import { submitWithOffline, useOfflineQueue } from '@/utils/offline/submit';
import type { OfflineTask } from '@/utils/offline/queue';
import { uuid } from '@/utils/uuid';
import styles from '@/components/stock/stock.module.css';

type Outcome = { queued: false; doc: DocDetailVO } | { queued: true; task: OfflineTask };

/** 归还: 勾选可归还记录 → 填写数量(≤ 可归还) → 拍照说明 → 提交(带幂等键, 离线自动暂存) */
export default function ReturnPage() {
  const { message } = App.useApp();
  useOfflineQueue();
  const [list, setList] = useState<TxnVO[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(1);
  const [keyword, setKeyword] = useState<string>();
  const [loading, setLoading] = useState(false);
  /** 选中的记录 id → 归还数量 */
  const [picked, setPicked] = useState<Record<number, { txn: TxnVO; qty: number }>>({});
  const [errorIds, setErrorIds] = useState<number[]>([]);
  const [remark, setRemark] = useState<string>();
  const [photos, setPhotos] = useState<number[]>([]);
  const [submitting, setSubmitting] = useState(false);
  const [idemKey, setIdemKey] = useState(uuid);
  const [outcome, setOutcome] = useState<Outcome>();

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const r = await api.get<PageResult<TxnVO>>('/stock/returnable', { keyword: keyword || undefined, page, size: 20 });
      setList(r.records);
      setTotal(r.total);
    } catch {
      /* request 已提示 */
    } finally {
      setLoading(false);
    }
  }, [keyword, page]);

  useEffect(() => {
    load();
  }, [load]);

  useEffect(() => setIdemKey(uuid()), [picked, remark, photos]);

  const pickedList = useMemo(() => Object.values(picked), [picked]);
  const amount = pickedList.reduce((s, p) => s + p.qty * p.txn.unitPrice, 0);

  const toggle = (t: TxnVO, on: boolean) => {
    setPicked((prev) => {
      const next = { ...prev };
      if (on) next[t.id] = { txn: t, qty: t.returnableQty ?? t.qty - t.returnedQty };
      else delete next[t.id];
      return next;
    });
  };

  const submit = async () => {
    if (pickedList.length === 0) {
      message.warning('请先勾选要归还的记录');
      return;
    }
    const bad = pickedList.filter((p) => !(p.qty > 0) || p.qty > (p.txn.returnableQty ?? p.txn.qty - p.txn.returnedQty));
    if (bad.length) {
      setErrorIds(bad.map((b) => b.txn.id));
      message.error('归还数量需大于 0 且不超过可归还数量');
      return;
    }
    const body: ReturnReq = {
      remark: remark || undefined,
      attachments: photos.length ? photos : undefined,
      lines: pickedList.map((p) => ({ outTxnId: p.txn.id, qty: p.qty })),
    };
    setSubmitting(true);
    try {
      const first = pickedList[0].txn;
      const r = await submitWithOffline<DocDetailVO>({
        kind: 'RETURN',
        url: '/stock/return',
        body,
        idempotencyKey: idemKey,
        summary: `归还 ${first.itemName} ×${pickedList[0].qty}${first.unit}${pickedList.length > 1 ? ` 等 ${pickedList.length} 项` : ''}`,
      });
      if (r.queued) {
        message.info('网络不可用, 已暂存本机, 联网后自动提交');
        setOutcome({ queued: true, task: r.task });
      } else setOutcome({ queued: false, doc: r.data });
    } catch (e) {
      if (e instanceof ApiError && e.code === 4004) {
        setErrorIds(pickedList.filter((p) => e.message.includes(p.txn.itemName)).map((p) => p.txn.id));
        load();
      }
      message.error(friendlyMessage(e));
    } finally {
      setSubmitting(false);
    }
  };

  const reset = () => {
    setOutcome(undefined);
    setPicked({});
    setPhotos([]);
    setRemark(undefined);
    setErrorIds([]);
    load();
  };

  if (outcome) {
    return (
      <PageContainer title="归还">
        <Card className={styles.mobileCard}>
          {outcome.queued ? (
            <Result status="info" title="已暂存, 联网后自动提交" subTitle={outcome.task.summary}
              extra={<Button type="primary" size="large" onClick={reset}>继续归还</Button>} />
          ) : (
            <Result
              status="success"
              title="归还成功"
              subTitle={`单号 ${outcome.doc.docNo} · 退回金额 ${fmtMoney(outcome.doc.totalAmount)}`}
              extra={
                <Space direction="vertical" style={{ width: '100%', maxWidth: 400 }}>
                  <Button type="primary" size="large" block icon={<FilePdfOutlined />} href={authUrl(`/documents/${outcome.doc.id}/pdf`)} target="_blank">
                    下载归还单 PDF
                  </Button>
                  <Button size="large" block onClick={reset}>继续归还</Button>
                </Space>
              }
            />
          )}
        </Card>
      </PageContainer>
    );
  }

  return (
    <PageContainer title="归还" extra={<OfflineQueueButton />}>
      <div className={styles.mobileCard}>
        <NoviceTip steps={['勾选要归还的领用记录', '修改归还数量(可部分归还)', '可拍照说明, 点击“提交归还”']} />
        <Card size="small" styles={{ body: { paddingBottom: 0 } }}>
          <Input.Search
            size="large"
            allowClear
            placeholder="搜索材料名称/编码/单号"
            enterButton={<SearchOutlined />}
            onSearch={(v) => {
              setPage(1);
              setKeyword(v);
            }}
            style={{ marginBottom: 12 }}
          />
          <Spin spinning={loading}>
            {list.length === 0 && !loading ? (
              <Empty description="没有可归还的领用记录" style={{ padding: 24 }} />
            ) : (
              list.map((t) => {
                const max = t.returnableQty ?? t.qty - t.returnedQty;
                const p = picked[t.id];
                const err = errorIds.includes(t.id);
                return (
                  <div key={t.id} className={`${styles.cartLine} ${err ? styles.cartLineError : p ? styles.cartLineHit : ''}`}>
                    <Checkbox checked={!!p} onChange={(e) => toggle(t, e.target.checked)} style={{ width: '100%' }}>
                      <div className={styles.cartName}>{t.itemName}</div>
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                        {t.docNo} · {fmtTime(t.createTime)} · 批次 {t.batchCode}
                        {t.projectNo ? ` · ${t.projectNo}` : ''}
                      </Typography.Text>
                    </Checkbox>
                    <div className={styles.cartRow} style={{ justifyContent: 'space-between' }}>
                      <Space size={4} wrap>
                        <Tag>领用 {fmtQty(t.qty, t.unit)}</Tag>
                        {t.returnedQty > 0 && <Tag color="cyan">已还 {fmtQty(t.returnedQty, t.unit)}</Tag>}
                        <Tag color="blue">可还 {fmtQty(max, t.unit)}</Tag>
                      </Space>
                      {p && (
                        <Space>
                          <span>归还</span>
                          <InputNumber
                            size="large"
                            min={0.001}
                            max={max}
                            inputMode="decimal"
                            value={p.qty}
                            status={err ? 'error' : undefined}
                            style={{ width: 110 }}
                            addonAfter={t.unit}
                            onChange={(v) => {
                              setErrorIds((ids) => ids.filter((i) => i !== t.id));
                              setPicked((prev) => ({ ...prev, [t.id]: { txn: t, qty: Number(v ?? 0) } }));
                            }}
                          />
                        </Space>
                      )}
                    </div>
                  </div>
                );
              })
            )}
          </Spin>
          {total > 20 && (
            <Pagination simple current={page} total={total} pageSize={20} onChange={setPage} style={{ textAlign: 'center', margin: '8px 0' }} />
          )}
          <div className={styles.bottomBar}>
            <Form layout="vertical">
              <Form.Item label="拍照说明(可选)" style={{ marginBottom: 8 }}>
                <FileUpload bizType="RETURN_PHOTO" photo max={3} value={photos} onChange={setPhotos} />
              </Form.Item>
              <Form.Item label="备注(可选)" style={{ marginBottom: 8 }}>
                <Input value={remark} onChange={(e) => setRemark(e.target.value)} maxLength={200} placeholder="如: 未开封 / 剩余半瓶" />
              </Form.Item>
            </Form>
            <Space style={{ width: '100%', justifyContent: 'space-between' }}>
              <div>
                <Typography.Text type="secondary">已选 {pickedList.length} 项</Typography.Text>
                <div><Typography.Text strong style={{ fontSize: 16 }}>{fmtMoney(amount)}</Typography.Text></div>
              </div>
              <Button type="primary" size="large" icon={<RollbackOutlined />} loading={submitting} disabled={!pickedList.length}
                onClick={submit} style={{ minWidth: 140, height: 48 }}>
                提交归还
              </Button>
            </Space>
          </div>
        </Card>
      </div>
    </PageContainer>
  );
}
