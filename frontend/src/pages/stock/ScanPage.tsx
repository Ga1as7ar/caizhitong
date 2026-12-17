import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageContainer } from '@ant-design/pro-components';
import { Alert, App, Badge, Button, Card, Descriptions, Drawer, Segmented, Space, Spin, Tag, Typography } from 'antd';
import { EyeOutlined, ImportOutlined, SearchOutlined, ShoppingCartOutlined } from '@ant-design/icons';
import QrScanner from '@/components/stock/QrScanner';
import CartList from '@/components/stock/CartList';
import OutboundCheckout, { type OutboundOutcome } from '@/components/stock/OutboundCheckout';
import OutboundResult from '@/components/stock/OutboundResult';
import OfflineQueueButton from '@/components/stock/OfflineQueueDrawer';
import ItemPickerModal from '@/components/stock/ItemPickerModal';
import { useCart } from '@/components/stock/useCart';
import NoviceTip from '@/components/shared/NoviceTip';
import { hasRole, useUser } from '@/stores/auth';
import { useOnline } from '@/hooks/useOnline';
import { resolveScan } from '@/utils/offline/scanCache';
import { useOfflineQueue } from '@/utils/offline/submit';
import { friendlyMessage } from '@/utils/bizError';
import type { ScanResultVO } from '@/api/types';
import { BATCH_STATUS_LABEL, fmtMoney, fmtQty } from '@/utils/format';
import styles from '@/components/stock/stock.module.css';

type Mode = 'OUT' | 'IN' | 'QUERY';

/**
 * 扫码领用(移动端优先, 核心演示页)
 * 三步: ① 扫码(可连续扫多个) → ② 调整数量/批次, 选项目和用途 → ③ 提交领用
 */
export default function ScanPage() {
  const user = useUser();
  const navigate = useNavigate();
  const online = useOnline();
  const { message } = App.useApp();
  useOfflineQueue(); // 启动离线自动同步
  const isLab = hasRole(user, 'LAB_ADMIN');
  const canInbound = hasRole(user, 'LAB_ADMIN', 'PURCHASER');
  const [mode, setMode] = useState<Mode>('OUT');
  const cart = useCart();
  const [outcome, setOutcome] = useState<OutboundOutcome>();
  const [pickOpen, setPickOpen] = useState(false);
  const [query, setQuery] = useState<{ data: ScanResultVO; offline: boolean }>();
  const [querying, setQuerying] = useState(false);

  useEffect(() => {
    document.title = '扫码领用 · 材智通';
  }, []);

  const onDetected = async (code: string) => {
    if (mode === 'OUT') return cart.onCode(code);
    if (mode === 'IN') {
      // 入库模式: 跳转入库页并预填该材料
      navigate(`/stock/inbound?code=${encodeURIComponent(code)}`);
      return;
    }
    setQuerying(true);
    try {
      setQuery(await resolveScan(code));
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setQuerying(false);
    }
  };

  if (outcome) {
    return (
      <PageContainer title={false} breadcrumbRender={false}>
        <Card className={styles.mobileCard}>
          <OutboundResult
            outcome={outcome}
            onContinue={() => {
              setOutcome(undefined);
              cart.reset();
            }}
          />
        </Card>
      </PageContainer>
    );
  }

  const modeOptions = [
    { label: '领用', value: 'OUT' },
    ...(canInbound ? [{ label: '入库', value: 'IN' }] : []),
    ...(isLab ? [{ label: '盘点查询', value: 'QUERY' }] : []),
  ];

  return (
    <PageContainer title={false} breadcrumbRender={false}>
    <div className={styles.mobileCard}>
      <NoviceTip
        title="扫码领用 3 步完成"
        steps={['对准材料/批次二维码扫描(可连续扫多个)', '调整数量、选择项目号和用途', '点击“提交领用”, 下载领用单']}
      />
      <Card
        size="small"
        title={
          <Space>
            <span>扫码</span>
            {!online && <Tag color="orange">离线</Tag>}
          </Space>
        }
        extra={
          <Space size={8}>
            <OfflineQueueButton size="small" />
            {modeOptions.length > 1 && (
              <Segmented size="small" value={mode} onChange={(v) => setMode(v as Mode)} options={modeOptions} />
            )}
          </Space>
        }
        style={{ marginBottom: 12 }}
      >
        <Spin spinning={cart.resolving || querying} tip="识别中…">
          <QrScanner
            onDetected={onDetected}
            active={!pickOpen}
            height="min(56vw, 300px)"
            extra={
              <Button size="large" icon={<SearchOutlined />} onClick={() => setPickOpen(true)} aria-label="搜索材料" title="搜索材料" />
            }
          />
        </Spin>
        {mode === 'IN' && (
          <Alert style={{ marginTop: 8 }} type="info" showIcon icon={<ImportOutlined />}
            message="入库模式: 扫材料码后将跳转到入库页并自动添加该材料" />
        )}
        {mode === 'QUERY' && (
          <Alert style={{ marginTop: 8 }} type="info" showIcon icon={<EyeOutlined />}
            message="盘点查询模式: 扫码查看材料/批次的账面库存、货位与有效期" />
        )}
        {cart.failedCode && mode === 'OUT' && (
          <Alert
            style={{ marginTop: 8 }}
            type="warning"
            showIcon
            message={`未能识别: ${cart.failedCode}`}
            action={<Button size="small" onClick={() => setPickOpen(true)}>手动选择材料</Button>}
          />
        )}
      </Card>

      {mode === 'OUT' && (
        <Card
          size="small"
          title={
            <Space>
              <ShoppingCartOutlined />
              <span>领用清单</span>
              <Badge count={cart.lines.length} showZero color="#1677ff" />
            </Space>
          }
          extra={cart.lines.length > 0 && <Button type="link" size="small" onClick={cart.reset}>清空</Button>}
          styles={{ body: { paddingBottom: 0 } }}
        >
          <CartList
            lines={cart.lines}
            onChange={(l) => {
              cart.setLines(l);
              cart.setErrors({});
            }}
            highlightKey={cart.highlight}
            errors={cart.errors}
          />
          <OutboundCheckout
            lines={cart.lines}
            onLinesChange={cart.setLines}
            onErrors={cart.setErrors}
            source="SCAN"
            onDone={setOutcome}
          />
        </Card>
      )}

      <ItemPickerModal
        open={pickOpen}
        onClose={() => setPickOpen(false)}
        inStockOnly={mode === 'OUT'}
        onPick={(item) => {
          if (mode === 'OUT') cart.onPickItem(item);
          else if (mode === 'IN') navigate(`/stock/inbound?itemId=${item.id}`);
          else navigate(`/materials/${item.id}`);
        }}
      />

      <Drawer placement="bottom" height="auto" open={!!query} onClose={() => setQuery(undefined)} title="扫码查询结果">
        {query && (
          <>
            {query.offline && <Alert type="warning" showIcon message="离线缓存数据, 库存可能不是最新" style={{ marginBottom: 8 }} />}
            <Descriptions column={1} size="small" bordered>
              <Descriptions.Item label="材料">{query.data.item.name}（{query.data.item.code}）</Descriptions.Item>
              <Descriptions.Item label="规格">{[query.data.item.brand, query.data.item.model, query.data.item.spec].filter(Boolean).join(' / ') || '-'}</Descriptions.Item>
              <Descriptions.Item label="总库存">
                <Typography.Text type={query.data.item.lowStock ? 'danger' : undefined}>{fmtQty(query.data.item.totalStock, query.data.item.unit)}</Typography.Text>
              </Descriptions.Item>
              {query.data.batch && (
                <>
                  <Descriptions.Item label="批次">{query.data.batch.batchCode} <Tag>{BATCH_STATUS_LABEL[query.data.batch.status]?.text}</Tag></Descriptions.Item>
                  <Descriptions.Item label="批次账面数">{fmtQty(query.data.batch.quantity, query.data.batch.unit)}</Descriptions.Item>
                  <Descriptions.Item label="货位">{query.data.batch.location ?? '-'}</Descriptions.Item>
                  <Descriptions.Item label="有效期">{query.data.batch.expireDate ?? '-'}</Descriptions.Item>
                  <Descriptions.Item label="单价">{fmtMoney(query.data.batch.unitPrice)}</Descriptions.Item>
                </>
              )}
              {!query.data.batch && <Descriptions.Item label="在库批次">{query.data.availableBatches.length} 个</Descriptions.Item>}
            </Descriptions>
            <Space style={{ marginTop: 12, width: '100%' }} styles={{ item: { flex: 1 } }}>
              <Button block size="large" onClick={() => navigate(`/materials/${query.data.item.id}`)}>材料详情</Button>
              <Button block size="large" type="primary" onClick={() => navigate('/stock/stocktakes')}>去盘点</Button>
            </Space>
          </>
        )}
      </Drawer>
    </div>
    </PageContainer>
  );
}
