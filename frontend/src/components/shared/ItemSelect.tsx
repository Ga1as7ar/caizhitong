import { useEffect, useMemo, useRef, useState } from 'react';
import { Select, Space, Tag, Typography } from 'antd';
import type { SelectProps } from 'antd';
import { api } from '@/api/request';
import type { ItemVO, PageResult } from '@/api/types';
import { fmtQty } from '@/utils/format';

interface Props extends Omit<SelectProps<number>, 'options' | 'onChange'> {
  value?: number;
  onChange?: (id: number | undefined, item?: ItemVO) => void;
  /** 仅显示有库存的材料 */
  inStockOnly?: boolean;
}

/** 远程搜索材料(名称/编码/品牌/型号), 300ms 防抖 */
export default function ItemSelect({ value, onChange, inStockOnly, ...rest }: Props) {
  const [items, setItems] = useState<ItemVO[]>([]);
  const [loading, setLoading] = useState(false);
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined);
  const seq = useRef(0);

  const search = (keyword?: string) => {
    clearTimeout(timer.current);
    timer.current = setTimeout(async () => {
      const my = ++seq.current;
      setLoading(true);
      try {
        const r = await api.get<PageResult<ItemVO>>('/items', { keyword, size: 30, enabled: true }, { silent: true });
        if (my === seq.current) setItems(inStockOnly ? r.records.filter((i) => i.totalStock > 0) : r.records);
      } finally {
        if (my === seq.current) setLoading(false);
      }
    }, 300);
  };

  useEffect(() => {
    search();
    return () => clearTimeout(timer.current);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // 回显: value 不在当前列表时单独拉取
  useEffect(() => {
    if (value && !items.some((i) => i.id === value)) {
      api.get<ItemVO>(`/items/${value}`, undefined, { silent: true })
        .then((it) => setItems((prev) => (prev.some((p) => p.id === it.id) ? prev : [it, ...prev])))
        .catch(() => undefined);
    }
  }, [value, items]);

  const options = useMemo(
    () =>
      items.map((i) => ({
        value: i.id,
        label: (
          <Space size={4}>
            <span>{i.name}</span>
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              {[i.brand, i.model, i.spec].filter(Boolean).join(' / ')}
            </Typography.Text>
            <Tag color={i.lowStock ? 'red' : 'default'} style={{ marginInlineStart: 4 }}>
              {fmtQty(i.totalStock, i.unit)}
            </Tag>
          </Space>
        ),
        searchText: `${i.code} ${i.name}`,
      })),
    [items],
  );

  return (
    <Select<number>
      showSearch
      allowClear
      placeholder="搜索材料名称/编码/品牌/型号"
      filterOption={false}
      onSearch={search}
      loading={loading}
      value={value}
      options={options}
      optionLabelProp="label"
      onChange={(id) => onChange?.(id, items.find((i) => i.id === id))}
      {...rest}
    />
  );
}
