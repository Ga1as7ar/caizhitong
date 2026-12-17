import { useEffect, useState } from 'react';
import { TreeSelect } from 'antd';
import type { TreeSelectProps } from 'antd';
import { api } from '@/api/request';
import type { CategoryNode } from '@/api/types';

interface TreeOpt {
  value: number;
  title: string;
  children?: TreeOpt[];
}
const toOpts = (nodes: CategoryNode[]): TreeOpt[] =>
  nodes.map((n) => ({ value: n.id, title: n.name, children: n.children?.length ? toOpts(n.children) : undefined }));

let cache: { at: number; data: CategoryNode[] } | null = null;

/** 类目树(60 秒内存缓存); 新增/修改类目后调用 invalidateCategoryCache() */
export async function loadCategoryTree(force = false): Promise<CategoryNode[]> {
  if (!force && cache && Date.now() - cache.at < 60000) return cache.data;
  const data = await api.get<CategoryNode[]>('/categories/tree', undefined, { silent: true });
  cache = { at: Date.now(), data };
  return data;
}
export function invalidateCategoryCache() {
  cache = null;
}

export default function CategoryTreeSelect(props: TreeSelectProps<number>) {
  const [tree, setTree] = useState<TreeOpt[]>([]);
  useEffect(() => {
    loadCategoryTree().then((d) => setTree(toOpts(d))).catch(() => undefined);
  }, []);
  return (
    <TreeSelect<number>
      showSearch
      allowClear
      treeDefaultExpandAll
      treeNodeFilterProp="title"
      placeholder="选择类目"
      treeData={tree}
      {...props}
    />
  );
}
