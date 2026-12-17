import { useEffect, useState } from 'react';
import { Select } from 'antd';
import type { SelectProps } from 'antd';
import { api } from '@/api/request';
import type { ProjectOption } from '@/api/types';

interface Props extends Omit<SelectProps<string>, 'options' | 'onChange'> {
  value?: string;
  onChange?: (projectNo: string | undefined, p?: ProjectOption) => void;
}

/** 项目号/课程选择 */
export default function ProjectSelect({ value, onChange, ...rest }: Props) {
  const [list, setList] = useState<ProjectOption[]>([]);
  const load = (keyword?: string) =>
    api.get<ProjectOption[]>('/projects/options', { keyword }, { silent: true }).then(setList).catch(() => undefined);
  useEffect(() => {
    load();
  }, []);
  return (
    <Select<string>
      showSearch
      allowClear
      placeholder="选择项目号 / 课程"
      filterOption={false}
      onSearch={load}
      value={value}
      onChange={(v) => onChange?.(v, list.find((p) => p.projectNo === v))}
      options={list.map((p) => ({ value: p.projectNo, label: `${p.projectNo} · ${p.name}` }))}
      {...rest}
    />
  );
}
