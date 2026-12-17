import { useEffect, useState } from 'react';
import { AutoComplete } from 'antd';
import { api } from '@/api/request';
import type { ProjectOption } from '@/api/types';

/** 课程代码: 可从项目/课程选项中选择, 也可手动输入 */
export default function CourseCodeInput({ value, onChange, placeholder = '课程代码(可选)', style }: {
  value?: string;
  onChange?: (v?: string) => void;
  placeholder?: string;
  style?: React.CSSProperties;
}) {
  const [opts, setOpts] = useState<{ value: string; label: string }[]>([]);
  const load = (keyword?: string) =>
    api.get<ProjectOption[]>('/projects/options', { keyword }, { silent: true })
      .then((list) => {
        const seen = new Set<string>();
        setOpts(
          list
            .filter((p) => p.courseCode && !seen.has(p.courseCode) && seen.add(p.courseCode))
            .map((p) => ({ value: p.courseCode!, label: `${p.courseCode} · ${p.name}` })),
        );
      })
      .catch(() => undefined);
  useEffect(() => {
    load();
  }, []);
  return (
    <AutoComplete
      allowClear
      value={value}
      options={opts}
      onSearch={load}
      onChange={(v) => onChange?.(v ? String(v) : undefined)}
      placeholder={placeholder}
      style={style}
    />
  );
}
