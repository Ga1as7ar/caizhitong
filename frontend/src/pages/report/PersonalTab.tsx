import { useState } from 'react';
import { Card, Col, DatePicker, Form, Row, Space, Typography } from 'antd';
import type { Dayjs } from 'dayjs';
import dayjs from 'dayjs';
import { hasRole, useUser } from '@/stores/auth';
import ExportButtons from '@/components/shared/ExportButtons';
import NoviceTip from '@/components/shared/NoviceTip';
import { UserSelect } from './selects';

/** 个人领用明细导出: 学生仅本人; 教师/管理员可选择用户 */
export default function PersonalTab() {
  const user = useUser();
  const canPickUser = hasRole(user, 'TEACHER', 'LAB_ADMIN');
  const [range, setRange] = useState<[Dayjs | null, Dayjs | null] | null>([dayjs().startOf('month'), dayjs()]);
  const [userId, setUserId] = useState<number>();

  const params: Record<string, string | number> = {};
  if (range?.[0]) params.from = range[0].format('YYYY-MM-DD');
  if (range?.[1]) params.to = range[1].format('YYYY-MM-DD');
  if (canPickUser && userId) params.userId = userId;

  return (
    <>
      <NoviceTip title="个人领用明细" steps={['选择时间范围', canPickUser ? '可选择要导出的用户' : '默认导出本人记录', '点击导出 Excel / PDF']} />
      <Card size="small">
        <Form layout="vertical">
          <Row gutter={12} align="bottom">
            <Col xs={24} md={8}>
              <Form.Item label="时间范围">
                <DatePicker.RangePicker
                  style={{ width: '100%' }}
                  value={range}
                  onChange={(v) => setRange(v)}
                  presets={[
                    { label: '本月', value: [dayjs().startOf('month'), dayjs()] },
                    { label: '上月', value: [dayjs().subtract(1, 'month').startOf('month'), dayjs().subtract(1, 'month').endOf('month')] },
                    { label: '近 3 个月', value: [dayjs().subtract(3, 'month'), dayjs()] },
                    { label: '今年', value: [dayjs().startOf('year'), dayjs()] },
                  ]}
                />
              </Form.Item>
            </Col>
            {canPickUser && (
              <Col xs={24} md={8}>
                <Form.Item label="用户">
                  <UserSelect value={userId} onChange={setUserId} />
                </Form.Item>
              </Col>
            )}
            <Col xs={24} md={8}>
              <Form.Item>
                <ExportButtons path="/reports/personal" params={params} name="个人领用明细" />
              </Form.Item>
            </Col>
          </Row>
        </Form>
        <Space>
          <Typography.Text type="secondary">
            导出内容：领用/归还时间、材料、批次、数量、金额、项目号、用途。
            {!canPickUser && '学生仅能导出本人记录。'}
          </Typography.Text>
        </Space>
      </Card>
    </>
  );
}
