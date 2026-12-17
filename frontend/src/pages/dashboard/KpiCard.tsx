import type { ReactNode } from 'react';
import { Card, Statistic, Typography } from 'antd';
import { RightOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';

interface Props {
  title: string;
  value?: number | string;
  icon?: ReactNode;
  color?: string;
  /** 自定义显示(如金额格式化) */
  formatter?: (v: number) => ReactNode;
  suffix?: ReactNode;
  /** 点击跳转路径 */
  to?: string;
  loading?: boolean;
  /** 数值 > 0 时高亮(如低库存、预警) */
  warnWhenPositive?: boolean;
}

/** 仪表盘 KPI 卡片: 可点击跳转到对应业务页面 */
export default function KpiCard({ title, value, icon, color = '#1677ff', formatter, suffix, to, loading, warnWhenPositive }: Props) {
  const navigate = useNavigate();
  const warn = warnWhenPositive && Number(value ?? 0) > 0;
  return (
    <Card
      size="small"
      hoverable={!!to}
      loading={loading}
      onClick={to ? () => navigate(to) : undefined}
      style={{ height: '100%', cursor: to ? 'pointer' : 'default', borderColor: warn ? '#ffccc7' : undefined }}
      styles={{ body: { padding: '14px 16px' } }}
    >
      <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
        <div
          style={{
            width: 40, height: 40, borderRadius: 10, flex: 'none',
            display: 'flex', alignItems: 'center', justifyContent: 'center',
            fontSize: 20, color: warn ? '#ff4d4f' : color, background: warn ? '#fff1f0' : `${color}14`,
          }}
        >
          {icon}
        </div>
        <div style={{ flex: 1, minWidth: 0 }}>
          <Typography.Text type="secondary" style={{ fontSize: 12 }} ellipsis>
            {title}
            {to && <RightOutlined style={{ fontSize: 10, marginInlineStart: 4 }} />}
          </Typography.Text>
          <Statistic
            value={value ?? 0}
            suffix={suffix}
            formatter={formatter ? (v) => formatter(Number(v)) : undefined}
            valueStyle={{ fontSize: 20, fontWeight: 600, color: warn ? '#cf1322' : undefined, lineHeight: 1.3 }}
          />
        </div>
      </div>
    </Card>
  );
}
