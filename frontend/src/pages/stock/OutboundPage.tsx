import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageContainer } from '@ant-design/pro-components';
import { Button, Card, Col, Row, Space } from 'antd';
import { ScanOutlined } from '@ant-design/icons';
import NoviceTip from '@/components/shared/NoviceTip';
import ItemSelect from '@/components/shared/ItemSelect';
import CartList from '@/components/stock/CartList';
import OutboundCheckout, { type OutboundOutcome } from '@/components/stock/OutboundCheckout';
import OutboundResult from '@/components/stock/OutboundResult';
import OfflineQueueButton from '@/components/stock/OfflineQueueDrawer';
import { useCart } from '@/components/stock/useCart';
import { useOfflineQueue } from '@/utils/offline/submit';

/** 领用(PC 表单版), 与扫码页共用购物车组件 */
export default function OutboundPage() {
  const navigate = useNavigate();
  useOfflineQueue();
  const cart = useCart();
  const [outcome, setOutcome] = useState<OutboundOutcome>();
  const [picker, setPicker] = useState<number>();

  if (outcome) {
    return (
      <PageContainer title="领用">
        <Card>
          <OutboundResult
            outcome={outcome}
            continueText="继续领用"
            onContinue={() => {
              setOutcome(undefined);
              cart.reset();
            }}
          />
        </Card>
      </PageContainer>
    );
  }

  return (
    <PageContainer
      title="领用"
      extra={
        <Space>
          <OfflineQueueButton />
          <Button icon={<ScanOutlined />} onClick={() => navigate('/scan')}>扫码领用</Button>
        </Space>
      }
    >
      <NoviceTip steps={['搜索并选择要领用的材料(可多次添加)', '调整数量/批次', '选择项目号与用途后提交']} />
      <Row gutter={16}>
        <Col xs={24} lg={15}>
          <Card title="领用清单" size="small" style={{ marginBottom: 16 }}>
            <ItemSelect
              size="large"
              style={{ width: '100%', marginBottom: 12 }}
              placeholder="搜索材料名称/编码/品牌/型号, 选中即加入清单"
              inStockOnly
              value={picker}
              onChange={(_id, item) => {
                setPicker(undefined);
                if (item) cart.onPickItem(item);
              }}
            />
            <CartList
              lines={cart.lines}
              onChange={(l) => {
                cart.setLines(l);
                cart.setErrors({});
              }}
              highlightKey={cart.highlight}
              errors={cart.errors}
              emptyText="还没有材料, 请在上方搜索添加"
            />
          </Card>
        </Col>
        <Col xs={24} lg={9}>
          <Card title="领用信息" size="small">
            <OutboundCheckout
              lines={cart.lines}
              onLinesChange={cart.setLines}
              onErrors={cart.setErrors}
              source="MANUAL"
              onDone={setOutcome}
              sticky={false}
            />
          </Card>
        </Col>
      </Row>
    </PageContainer>
  );
}
