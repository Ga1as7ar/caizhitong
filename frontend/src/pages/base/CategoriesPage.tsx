import { useCallback, useEffect, useMemo, useState } from 'react';
import { PageContainer } from '@ant-design/pro-components';
import { App, Button, Card, Col, Empty, Form, Input, InputNumber, Popconfirm, Row, Space, Spin, Tree, TreeSelect, Typography } from 'antd';
import type { TreeDataNode, TreeProps } from 'antd';
import { DeleteOutlined, PlusOutlined, SaveOutlined } from '@ant-design/icons';
import { api } from '@/api/request';
import type { CategoryNode } from '@/api/types';
import NoviceTip from '@/components/shared/NoviceTip';
import { invalidateCategoryCache, loadCategoryTree } from '@/components/shared/CategoryTreeSelect';
import { friendlyMessage } from '@/utils/bizError';

interface CategoryForm {
  parentId: number;
  name: string;
  code?: string;
  unit?: string;
  safeStock?: number;
  sort?: number;
}

interface ParentOpt {
  value: number;
  title: string;
  disabled?: boolean;
  children?: ParentOpt[];
}

function findNode(nodes: CategoryNode[], id: number): CategoryNode | undefined {
  for (const n of nodes) {
    if (n.id === id) return n;
    const c = findNode(n.children ?? [], id);
    if (c) return c;
  }
  return undefined;
}
function subtreeIds(n: CategoryNode): Set<number> {
  const s = new Set<number>([n.id]);
  (n.children ?? []).forEach((c) => subtreeIds(c).forEach((x) => s.add(x)));
  return s;
}

/** 类目管理: 左侧树(可拖拽移动) + 右侧表单(新增子类/编辑/删除/移动) */
export default function CategoriesPage() {
  const { message } = App.useApp();
  const [tree, setTree] = useState<CategoryNode[]>([]);
  const [loading, setLoading] = useState(true);
  const [selected, setSelected] = useState<CategoryNode>();
  /** 'edit' 编辑选中; 'new' 新增(parentId 已预填) */
  const [mode, setMode] = useState<'edit' | 'new'>();
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm<CategoryForm>();

  const reload = useCallback(async (keepId?: number) => {
    setLoading(true);
    invalidateCategoryCache();
    try {
      const t = await loadCategoryTree(true);
      setTree(t);
      if (keepId) setSelected(findNode(t, keepId));
    } catch {
      message.error('类目树加载失败');
    } finally {
      setLoading(false);
    }
  }, [message]);

  useEffect(() => {
    reload();
  }, [reload]);

  const treeData = useMemo(() => {
    const conv = (nodes: CategoryNode[]): TreeDataNode[] =>
      nodes.map((n) => ({
        key: n.id,
        title: (
          <span>
            {n.name}
            {n.code && <Typography.Text type="secondary" style={{ fontSize: 12 }}> [{n.code}]</Typography.Text>}
            <Typography.Text type="secondary" style={{ fontSize: 12 }}> · {n.itemCount} 种</Typography.Text>
          </span>
        ),
        children: n.children?.length ? conv(n.children) : undefined,
      }));
    return conv(tree);
  }, [tree]);

  /** 父类选择树: 编辑时禁止选择自身及子树 */
  const parentOptions = useMemo(() => {
    const banned = mode === 'edit' && selected ? subtreeIds(selected) : new Set<number>();
    const conv = (nodes: CategoryNode[]): ParentOpt[] =>
      nodes.map((n) => ({ value: n.id, title: n.name, disabled: banned.has(n.id), children: n.children?.length ? conv(n.children) : undefined }));
    return [{ value: 0, title: '（根类目）', children: conv(tree) }];
  }, [tree, selected, mode]);

  const startEdit = (n: CategoryNode) => {
    setSelected(n);
    setMode('edit');
    form.setFieldsValue({ parentId: n.parentId ?? 0, name: n.name, code: n.code, unit: n.unit, safeStock: n.safeStock, sort: n.sort });
  };

  const startNew = (parent?: CategoryNode) => {
    setMode('new');
    form.resetFields();
    form.setFieldsValue({ parentId: parent?.id ?? 0, unit: parent?.unit, sort: 0 });
  };

  const save = async () => {
    const v = await form.validateFields();
    setSaving(true);
    try {
      if (mode === 'edit' && selected) {
        await api.put(`/categories/${selected.id}`, v, { silent: true });
        message.success('已保存');
        await reload(selected.id);
      } else {
        await api.post('/categories', v, { silent: true });
        message.success('已新增');
        setMode(undefined);
        await reload();
      }
    } catch (e) {
      message.error(friendlyMessage(e));
    } finally {
      setSaving(false);
    }
  };

  const remove = async () => {
    if (!selected) return;
    try {
      await api.del(`/categories/${selected.id}`, { silent: true });
      message.success('已删除');
      setSelected(undefined);
      setMode(undefined);
      reload();
    } catch (e) {
      message.error(friendlyMessage(e));
    }
  };

  /** 拖拽移动: 放到节点上=成为其子类; 放到节点间=与目标同级 */
  const onDrop: TreeProps['onDrop'] = async (info) => {
    const dragId = Number(info.dragNode.key);
    const dropId = Number(info.node.key);
    const drag = findNode(tree, dragId);
    const drop = findNode(tree, dropId);
    if (!drag || !drop) return;
    const parentId = info.dropToGap ? drop.parentId ?? 0 : drop.id;
    if (subtreeIds(drag).has(parentId)) {
      message.warning('不能移动到自身或其子类目下');
      return;
    }
    if (parentId === (drag.parentId ?? 0)) return;
    try {
      await api.put(
        `/categories/${drag.id}`,
        { parentId, name: drag.name, code: drag.code, unit: drag.unit, safeStock: drag.safeStock, sort: drag.sort },
        { silent: true },
      );
      message.success(`已将「${drag.name}」移动到「${parentId ? drop.name : '根类目'}」${info.dropToGap ? '同级' : '下'}`);
      reload(drag.id);
    } catch (e) {
      message.error(friendlyMessage(e));
    }
  };

  return (
    <PageContainer title="类目管理">
      <NoviceTip steps={['左侧点击类目进行编辑', '“新增子类”在选中类目下建子类', '拖拽或修改“上级类目”即可移动', '单位/安全库存会被材料继承']} />
      <Row gutter={16}>
        <Col xs={24} md={10}>
          <Card
            size="small"
            title="类目树"
            extra={<Button size="small" icon={<PlusOutlined />} onClick={() => startNew()}>新增根类目</Button>}
            style={{ marginBottom: 16 }}
          >
            <Spin spinning={loading}>
              {tree.length ? (
                <Tree
                  draggable={{ icon: false }}
                  blockNode
                  defaultExpandAll
                  treeData={treeData}
                  selectedKeys={selected ? [selected.id] : []}
                  onSelect={(keys) => {
                    const n = keys[0] !== undefined ? findNode(tree, Number(keys[0])) : undefined;
                    if (n) startEdit(n);
                  }}
                  onDrop={onDrop}
                />
              ) : (
                <Empty description="暂无类目" />
              )}
            </Spin>
          </Card>
        </Col>
        <Col xs={24} md={14}>
          <Card
            size="small"
            title={mode === 'new' ? '新增类目' : selected ? `编辑: ${selected.name}` : '类目信息'}
            extra={
              mode === 'edit' && selected && (
                <Space>
                  <Button size="small" icon={<PlusOutlined />} onClick={() => startNew(selected)}>新增子类</Button>
                  <Popconfirm title={`删除「${selected.name}」?`} description="有子类目或材料时无法删除" onConfirm={remove}>
                    <Button size="small" danger icon={<DeleteOutlined />}>删除</Button>
                  </Popconfirm>
                </Space>
              )
            }
          >
            {mode ? (
              <Form form={form} layout="vertical" style={{ maxWidth: 520 }}>
                <Form.Item name="parentId" label="上级类目" rules={[{ required: true }]}>
                  <TreeSelect treeData={parentOptions} treeDefaultExpandAll showSearch treeNodeFilterProp="title" />
                </Form.Item>
                <Form.Item name="name" label="名称" rules={[{ required: true, whitespace: true, message: '请输入名称' }]}>
                  <Input maxLength={64} />
                </Form.Item>
                <Form.Item name="code" label="编码">
                  <Input maxLength={32} placeholder="可选, 如 CHEM-ORG" />
                </Form.Item>
                <Row gutter={12}>
                  <Col span={8}>
                    <Form.Item name="unit" label="默认单位"><Input maxLength={16} placeholder="瓶/g/mL" /></Form.Item>
                  </Col>
                  <Col span={8}>
                    <Form.Item name="safeStock" label="安全库存"><InputNumber min={0} precision={3} style={{ width: '100%' }} /></Form.Item>
                  </Col>
                  <Col span={8}>
                    <Form.Item name="sort" label="排序"><InputNumber min={0} style={{ width: '100%' }} /></Form.Item>
                  </Col>
                </Row>
                <Space>
                  <Button type="primary" icon={<SaveOutlined />} loading={saving} onClick={save}>保存</Button>
                  <Button onClick={() => (mode === 'new' && selected ? startEdit(selected) : setMode(undefined))}>取消</Button>
                </Space>
              </Form>
            ) : (
              <Empty description="请在左侧选择类目, 或新增根类目" />
            )}
          </Card>
        </Col>
      </Row>
    </PageContainer>
  );
}
