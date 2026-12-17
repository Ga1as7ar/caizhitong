import { useEffect, useMemo, useState } from 'react';
import {
  ModalForm,
  ProFormDigit,
  ProFormSwitch,
  ProFormText,
  ProFormTextArea,
} from '@ant-design/pro-components';
import { App, Col, Form, Row } from 'antd';
import { api } from '@/api/request';
import type { CategoryNode, ItemReq, ItemVO } from '@/api/types';
import CategoryTreeSelect, { loadCategoryTree } from '@/components/shared/CategoryTreeSelect';
import SupplierSelect from '@/components/shared/SupplierSelect';
import FileUpload from '@/components/shared/FileUpload';

function findNode(nodes: CategoryNode[], id: number): CategoryNode | undefined {
  for (const n of nodes) {
    if (n.id === id) return n;
    const c = findNode(n.children ?? [], id);
    if (c) return c;
  }
  return undefined;
}

type FormVals = Omit<ItemReq, 'ext' | 'manualFileId' | 'imageFileId'> & { manual?: number[]; image?: number[]; extText?: string };

/** 材料新增/编辑(字段对应 ItemReq) */
export default function ItemFormModal({ open, onOpenChange, item, defaultCategoryId, onSaved }: {
  open: boolean;
  onOpenChange: (o: boolean) => void;
  item?: ItemVO;
  defaultCategoryId?: number;
  onSaved: () => void;
}) {
  const { message } = App.useApp();
  const [form] = Form.useForm<FormVals>();
  const [unitHint, setUnitHint] = useState<string>();

  // 弹窗关闭即销毁, 每次打开按 initialValues 重新初始化
  const initialValues = useMemo<Partial<FormVals>>(
    () =>
      item
        ? {
            ...item,
            manual: item.manualFileId ? [item.manualFileId] : [],
            image: item.imageFileId ? [item.imageFileId] : [],
            extText: item.ext ? JSON.stringify(item.ext, null, 2) : undefined,
          }
        : { categoryId: defaultCategoryId, enabled: true, hazardous: false },
    [item, defaultCategoryId],
  );

  // 外部传入的 form 实例在弹窗销毁后仍保留旧值, 打开时显式重置
  useEffect(() => {
    if (!open) return;
    form.resetFields();
    form.setFieldsValue(initialValues);
  }, [open, form, initialValues]);

  useEffect(() => {
    if (open && !item && defaultCategoryId) {
      // 新增时带出默认类目的单位提示
      loadCategoryTree()
        .then((t) => setUnitHint(findNode(t, defaultCategoryId)?.unit))
        .catch(() => undefined);
    }
  }, [open, item, defaultCategoryId]);

  /** 选择类目时带出类目默认单位 */
  const onCategory = async (id?: number) => {
    if (!id) return;
    const node = findNode(await loadCategoryTree().catch(() => []), id);
    setUnitHint(node?.unit);
    if (node?.unit && !form.getFieldValue('unit')) form.setFieldValue('unit', node.unit);
  };

  return (
    <ModalForm<FormVals>
      title={item ? `编辑材料 ${item.code}` : '新增材料'}
      open={open}
      onOpenChange={onOpenChange}
      form={form}
      initialValues={initialValues}
      width={720}
      modalProps={{ destroyOnHidden: true }}
      onFinish={async (v) => {
        let ext: Record<string, unknown> | undefined;
        if (v.extText?.trim()) {
          try {
            ext = JSON.parse(v.extText);
          } catch {
            message.error('扩展属性必须是合法的 JSON');
            return false;
          }
        }
        const { manual, image, extText: _e, ...rest } = v;
        void _e;
        const body: ItemReq = {
          ...rest,
          code: rest.code || undefined,
          manualFileId: manual?.[0],
          imageFileId: image?.[0],
          ext,
        };
        if (item) await api.put(`/items/${item.id}`, body);
        else await api.post('/items', body);
        message.success('保存成功');
        onSaved();
        return true;
      }}
    >
      <Row gutter={16}>
        <Col xs={24} md={12}>
          <Form.Item name="categoryId" label="类目" rules={[{ required: true, message: '请选择类目' }]}>
            <CategoryTreeSelect onChange={(v) => onCategory(v)} />
          </Form.Item>
        </Col>
        <Col xs={24} md={12}>
          <ProFormText name="code" label="编码" placeholder="留空自动生成(M000001)" disabled={!!item} />
        </Col>
        <Col xs={24} md={12}>
          <ProFormText name="name" label="名称" rules={[{ required: true, message: '请输入名称' }]} />
        </Col>
        <Col xs={12} md={6}>
          <ProFormText name="unit" label="单位" rules={[{ required: true, message: '必填' }]} placeholder={unitHint ?? '瓶/g/mL/个'} />
        </Col>
        <Col xs={12} md={6}>
          <ProFormDigit name="unitPrice" label="单价(元)" min={0} fieldProps={{ precision: 4 }} rules={[{ required: true, message: '必填' }]} />
        </Col>
        <Col xs={24} md={8}><ProFormText name="brand" label="品牌" /></Col>
        <Col xs={24} md={8}><ProFormText name="model" label="型号/货号" /></Col>
        <Col xs={24} md={8}><ProFormText name="spec" label="规格" placeholder="如 500mL/瓶, AR" /></Col>
        <Col xs={12} md={8}>
          <ProFormDigit name="safeStock" label="安全库存" min={0} fieldProps={{ precision: 3 }} tooltip="留空则继承类目安全库存" />
        </Col>
        <Col xs={12} md={8}><ProFormText name="location" label="默认货位" placeholder="如 A-01-03" /></Col>
        <Col xs={24} md={8}>
          <Form.Item name="supplierId" label="默认供应商"><SupplierSelect /></Form.Item>
        </Col>
        <Col xs={12} md={6}><ProFormSwitch name="hazardous" label="危化品" /></Col>
        <Col xs={12} md={6}><ProFormSwitch name="enabled" label="启用" /></Col>
        <Col xs={24} md={12}>
          <Form.Item name="manual" label="说明书 / MSDS">
            <FileUpload bizType="ITEM_MANUAL" max={1} accept=".pdf,.doc,.docx,.jpg,.jpeg,.png" />
          </Form.Item>
        </Col>
        <Col xs={24} md={12}>
          <Form.Item name="image" label="图片">
            <FileUpload bizType="ITEM_IMAGE" photo max={1} />
          </Form.Item>
        </Col>
        <Col span={24}>
          <ProFormTextArea name="extText" label="扩展属性(JSON, 可选)" placeholder='{"CAS":"64-17-5","纯度":"99.7%"}' fieldProps={{ rows: 3 }} />
        </Col>
      </Row>
    </ModalForm>
  );
}
