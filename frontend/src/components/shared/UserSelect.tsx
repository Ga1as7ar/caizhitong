import { useEffect, useRef, useState } from 'react';
import { Select } from 'antd';
import type { SelectProps } from 'antd';
import { api } from '@/api/request';
import type { Role, UserOption } from '@/api/types';
import { ROLE_LABEL } from '@/utils/format';

interface Props extends Omit<SelectProps<number>, 'options'> {
  /** 只列出某角色 */
  role?: Role;
}

/** 用户远程搜索选择(/users/options, 最多 50 条) */
export default function UserSelect({ role, ...rest }: Props) {
  const [list, setList] = useState<UserOption[]>([]);
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined);
  const load = (keyword?: string) => {
    clearTimeout(timer.current);
    timer.current = setTimeout(() => {
      api.get<UserOption[]>('/users/options', { role, keyword }, { silent: true }).then(setList).catch(() => undefined);
    }, 250);
  };
  useEffect(() => {
    load();
    return () => clearTimeout(timer.current);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [role]);
  return (
    <Select<number>
      showSearch
      allowClear
      filterOption={false}
      onSearch={load}
      placeholder="搜索姓名/用户名"
      options={list.map((u) => ({ value: u.id, label: `${u.name}（${u.username} · ${ROLE_LABEL[u.role] ?? u.role}）` }))}
      {...rest}
    />
  );
}
