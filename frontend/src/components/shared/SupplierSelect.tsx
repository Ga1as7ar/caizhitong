import { useEffect, useState } from 'react';
import { Select } from 'antd';
import type { SelectProps } from 'antd';
import { api } from '@/api/request';

export default function SupplierSelect(props: SelectProps<number>) {
  const [list, setList] = useState<{ id: number; name: string }[]>([]);
  useEffect(() => {
    api.get<{ id: number; name: string }[]>('/suppliers/options', undefined, { silent: true }).then(setList).catch(() => undefined);
  }, []);
  return (
    <Select<number>
      showSearch
      allowClear
      optionFilterProp="label"
      placeholder="选择供应商"
      options={list.map((s) => ({ value: s.id, label: s.name }))}
      {...props}
    />
  );
}
