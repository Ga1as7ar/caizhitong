import { useEffect, useRef } from 'react';
import { Button, Empty, InputNumber, Select, Space, Tag, Typography } from 'antd';
import { DeleteOutlined, MinusOutlined, PlusOutlined, WarningFilled } from '@ant-design/icons';
import dayjs from 'dayjs';
import { fmtMoney, fmtQty } from '@/utils/format';
import { availableQty, lineAmount, removeLine, roundQty, updateLine, type CartLine } from './cart';
import styles from './stock.module.css';

interface Props {
  lines: CartLine[];
  onChange: (lines: CartLine[]) => void;
  /** 刚扫入/合并的行, 高亮并滚动到可见 */
  highlightKey?: string;
  /** 本地校验错误 key → message */
  errors?: Record<string, string>;
  emptyText?: string;
}

function expireTag(date?: string) {
  if (!date) return null;
  const days = dayjs(date).diff(dayjs().startOf('day'), 'day');
  if (days < 0) return <Tag color="red">已过期</Tag>;
  if (days <= 30) return <Tag color="orange">{days} 天后到期</Tag>;
  return null;
}

/** 领用购物车行列表(移动端卡片式, 大按钮步进器) */
export default function CartList({ lines, onChange, highlightKey, errors = {}, emptyText = '还没有材料, 请扫码或搜索添加' }: Props) {
  const refs = useRef<Record<string, HTMLDivElement | null>>({});
  useEffect(() => {
    if (highlightKey) refs.current[highlightKey]?.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
  }, [highlightKey, lines]);

  if (lines.length === 0) return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={emptyText} />;

  return (
    <div>
      {lines.map((l) => {
        const avail = availableQty(l);
        const err = errors[l.key] ?? l.problem;
        const step = 1;
        const cls = [styles.cartLine, err ? styles.cartLineError : l.key === highlightKey ? styles.cartLineHit : ''].join(' ');
        return (
          <div key={l.key} ref={(el) => { refs.current[l.key] = el; }} className={cls}>
            <div className={styles.cartHead}>
              <div>
                <div className={styles.cartName}>
                  {l.item.name}
                  {l.item.hazardous && <Tag color="volcano" style={{ marginInlineStart: 6 }}>危化品</Tag>}
                </div>
                <Typography.Text type="secondary" style={{ fontSize: 12 }}>
                  {[l.item.code, l.item.brand, l.item.model, l.item.spec].filter(Boolean).join(' · ')}
                </Typography.Text>
              </div>
              <Button type="text" danger icon={<DeleteOutlined />} aria-label="移除" onClick={() => onChange(removeLine(lines, l.key))} />
            </div>

            <div className={styles.cartRow}>
              {l.batches.length > 0 ? (
                <Select<number | 'AUTO'>
                  style={{ minWidth: 200, flex: '1 1 200px' }}
                  value={l.batchId ?? 'AUTO'}
                  onChange={(v) => onChange(updateLine(lines, l.key, { batchId: v === 'AUTO' ? undefined : v }))}
                  options={[
                    { value: 'AUTO', label: '自动分配(先到期先出)' },
                    ...l.batches.map((b, i) => ({
                      value: b.id,
                      disabled: b.quantity <= 0,
                      label: (
                        <span>
                          {i === 0 && <Tag color="blue" style={{ marginInlineEnd: 4 }}>推荐</Tag>}
                          {b.batchCode} · 余 {fmtQty(b.quantity, b.unit)}
                          {b.expireDate ? ` · 至 ${b.expireDate}` : ''}
                          {b.location ? ` · ${b.location}` : ''}
                        </span>
                      ),
                    })),
                  ]}
                />
              ) : (
                <Typography.Text type="secondary">批次: 自动分配</Typography.Text>
              )}
              {expireTag(l.batches.find((b) => b.id === l.batchId)?.expireDate)}
            </div>

            <div className={styles.cartRow} style={{ justifyContent: 'space-between' }}>
              <Space.Compact>
                <Button
                  size="large"
                  icon={<MinusOutlined />}
                  aria-label="减少"
                  disabled={l.qty <= step}
                  onClick={() => onChange(updateLine(lines, l.key, { qty: roundQty(Math.max(step, l.qty - step)) }))}
                />
                <InputNumber
                  size="large"
                  min={0.001}
                  step={1}
                  value={l.qty}
                  inputMode="decimal"
                  controls={false}
                  style={{ width: 90, textAlign: 'center' }}
                  onChange={(v) => onChange(updateLine(lines, l.key, { qty: roundQty(Number(v ?? 0)) }))}
                />
                <Button
                  size="large"
                  icon={<PlusOutlined />}
                  aria-label="增加"
                  disabled={l.qty + step > avail}
                  onClick={() => onChange(updateLine(lines, l.key, { qty: roundQty(l.qty + step) }))}
                />
              </Space.Compact>
              <div style={{ textAlign: 'right' }}>
                <div>
                  <Typography.Text type={avail < l.qty ? 'danger' : 'secondary'} style={{ fontSize: 12 }}>
                    可用 {fmtQty(avail, l.item.unit)}
                  </Typography.Text>
                </div>
                <Typography.Text strong>{fmtMoney(lineAmount(l))}</Typography.Text>
              </div>
            </div>
            {err && (
              <Typography.Text type="danger" style={{ display: 'block', marginTop: 6 }}>
                <WarningFilled /> {err}
              </Typography.Text>
            )}
          </div>
        );
      })}
    </div>
  );
}
