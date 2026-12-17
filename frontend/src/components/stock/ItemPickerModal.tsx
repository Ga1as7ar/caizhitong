import { useState } from 'react';
import { Modal, Typography } from 'antd';
import ItemSelect from '@/components/shared/ItemSelect';
import type { ItemVO } from '@/api/types';

/** 扫码失败时的回退: 搜索选择材料 */
export default function ItemPickerModal({ open, onClose, onPick, title = '搜索材料', inStockOnly = true }: {
  open: boolean;
  onClose: () => void;
  onPick: (item: ItemVO) => void;
  title?: string;
  inStockOnly?: boolean;
}) {
  const [value, setValue] = useState<number>();
  return (
    <Modal
      title={title}
      open={open}
      onCancel={onClose}
      footer={null}
      destroyOnHidden
      afterOpenChange={(o) => !o && setValue(undefined)}
    >
      <Typography.Paragraph type="secondary">输入名称、编码、品牌或型号, 选中即加入</Typography.Paragraph>
      <ItemSelect
        size="large"
        style={{ width: '100%' }}
        autoFocus
        open={open ? undefined : false}
        inStockOnly={inStockOnly}
        value={value}
        onChange={(id, item) => {
          setValue(id);
          if (item) {
            onPick(item);
            onClose();
          }
        }}
      />
    </Modal>
  );
}
