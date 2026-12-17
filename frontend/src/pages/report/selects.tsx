import { useEffect, useState } from 'react';
import { Select, Tag } from 'antd';
import type { SelectProps } from 'antd';
import { api } from '@/api/request';
import type { SemesterVO, UserOption } from '@/api/types';
import { ROLE_LABEL } from '@/utils/format';

let semesterCache: Promise<SemesterVO[]> | null = null;
/** 学期列表(会话内缓存) */
export function loadSemesters(): Promise<SemesterVO[]> {
  semesterCache ??= api.get<SemesterVO[]>('/semesters', undefined, { silent: true }).catch((e) => {
    semesterCache = null;
    throw e;
  });
  return semesterCache;
}

/** 当前学期: 优先 /semesters/current, 失败时从列表中找 isCurrent */
export async function loadCurrentSemester(): Promise<SemesterVO | undefined> {
  try {
    return await api.get<SemesterVO>('/semesters/current', undefined, { silent: true });
  } catch {
    const list = await loadSemesters().catch(() => [] as SemesterVO[]);
    return list.find((s) => s.isCurrent) ?? list[0];
  }
}

/** 学期选择(value 为学期 code) */
export function SemesterSelect(props: Omit<SelectProps<string>, 'options'>) {
  const [list, setList] = useState<SemesterVO[]>([]);
  useEffect(() => {
    loadSemesters().then(setList).catch(() => undefined);
  }, []);
  return (
    <Select<string>
      placeholder="选择学期"
      showSearch
      optionFilterProp="title"
      options={list.map((s) => ({
        value: s.code,
        title: s.name,
        label: (
          <span>
            {s.name}
            {s.isCurrent && <Tag color="blue" style={{ marginInlineStart: 6 }}>当前</Tag>}
          </span>
        ),
      }))}
      {...props}
    />
  );
}

/** 用户选择(/users/options, 远程搜索) */
export function UserSelect(props: Omit<SelectProps<number>, 'options'>) {
  const [list, setList] = useState<UserOption[]>([]);
  const load = (keyword?: string) =>
    api.get<UserOption[]>('/users/options', { keyword }, { silent: true }).then(setList).catch(() => undefined);
  useEffect(() => {
    load();
  }, []);
  return (
    <Select<number>
      showSearch
      allowClear
      filterOption={false}
      onSearch={load}
      placeholder="选择用户(默认本人)"
      options={list.map((u) => ({ value: u.id, label: `${u.name}（${u.username} · ${ROLE_LABEL[u.role] ?? u.role}）` }))}
      {...props}
    />
  );
}
