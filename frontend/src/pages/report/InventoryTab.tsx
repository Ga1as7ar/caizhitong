import { useState } from 'react';
import { Card, Col, Form, Row, Typography } from 'antd';
import CategoryTreeSelect from '@/components/shared/CategoryTreeSelect';
import ExportButtons from '@/components/shared/ExportButtons';
import NoviceTip from '@/components/shared/NoviceTip';

/** 当前库存台账导出(含批次、有效期、低库存标记) */
export default function InventoryTab() {
  const [categoryId, setCategoryId] = useState<number>();
  return (
    <>
      <NoviceTip title="库存台账" steps={['可选择类目（含子类目）', '点击导出 Excel / PDF', '用于盘点前核对或上报']} />
      <Card size="small">
        <Form layout="vertical">
          <Row gutter={12} align="bottom">
            <Col xs={24} md={10}>
              <Form.Item label="类目（不选为全部）">
                <CategoryTreeSelect value={categoryId} onChange={(v) => setCategoryId(v)} />
              </Form.Item>
            </Col>
            <Col xs={24} md={14}>
              <Form.Item>
                <ExportButtons path="/reports/inventory" params={categoryId ? { categoryId } : {}} name="库存台账" />
              </Form.Item>
            </Col>
          </Row>
        </Form>
        <Typography.Text type="secondary">台账按当前实时库存生成，包含批次号、数量、单价、金额、有效期、货位和低库存标记。</Typography.Text>
      </Card>
    </>
  );
}
