import { useEffect, useMemo, useState } from 'react';
import { App, Button, Form, Input, Modal, Space, Tag, Typography } from 'antd';
import { SendOutlined } from '@ant-design/icons';
import { api, ApiError } from '@/api/request';
import type { DocDetailVO, OutboundCheckVO, ProjectOption } from '@/api/types';
import ProjectSelect from '@/components/shared/ProjectSelect';
import { friendlyMessage, isNetworkError } from '@/utils/bizError';
import { fmtMoney } from '@/utils/format';
import { submitWithOffline } from '@/utils/offline/submit';
import type { OfflineTask } from '@/utils/offline/queue';
import { uuid } from '@/utils/uuid';
import {
  applyProblems,
  cartSummary,
  cartTotals,
  loadLastProject,
  loadLastUsage,
  loadUsages,
  markByMessage,
  saveLastProject,
  saveUsage,
  toOutboundReq,
  validateCart,
  type CartLine,
} from './cart';
import styles from './stock.module.css';

export type OutboundOutcome = { queued: false; doc: DocDetailVO } | { queued: true; task: OfflineTask };

interface Props {
  lines: CartLine[];
  onLinesChange: (l: CartLine[]) => void;
  /** 本地校验错误回传给 CartList 高亮 */
  onErrors: (e: Record<string, string>) => void;
  source: 'SCAN' | 'MANUAL';
  onDone: (r: OutboundOutcome) => void;
  /** 是否使用吸底样式(移动端) */
  sticky?: boolean;
}

interface FormVals {
  projectNo?: string;
  usage?: string;
  remark?: string;
}

/** 领用结算栏: 项目号(记住上次) + 用途快捷标签 + 预检 + 幂等提交(离线自动暂存) */
export default function OutboundCheckout({ lines, onLinesChange, onErrors, source, onDone, sticky = true }: Props) {
  const [form] = Form.useForm<FormVals>();
  const { message } = App.useApp();
  const [courseCode, setCourseCode] = useState<string>();
  const [submitting, setSubmitting] = useState(false);
  const usages = useMemo(loadUsages, []);
  const usage = Form.useWatch('usage', form);
  const totals = cartTotals(lines);
  // 同一购物车内容重复点击提交时沿用同一幂等键, 防止网络抖动造成重复单
  const [idemKey, setIdemKey] = useState(uuid);
  useEffect(() => setIdemKey(uuid()), [lines]);

  useEffect(() => {
    const last = loadLastProject();
    if (last) form.setFieldValue('projectNo', last);
    const lastUsage = loadLastUsage();
    if (lastUsage) form.setFieldValue('usage', lastUsage);
  }, [form]);

  const doSubmit = async (vals: Required<Pick<FormVals, 'projectNo' | 'usage'>> & FormVals) => {
    const req = toOutboundReq(lines, { ...vals, courseCode, source });
    try {
      const r = await submitWithOffline<DocDetailVO>({
        kind: 'OUTBOUND',
        url: '/stock/outbound',
        body: req,
        summary: cartSummary(lines, vals.projectNo),
        idempotencyKey: idemKey,
      });
      saveLastProject(vals.projectNo);
      saveUsage(vals.usage);
      if (r.queued) {
        message.info('网络不可用, 已暂存本机, 联网后自动提交');
        onDone({ queued: true, task: r.task });
      } else {
        onDone({ queued: false, doc: r.data });
      }
    } catch (e) {
      handleBizError(e);
    }
  };

  const handleBizError = (e: unknown) => {
    if (e instanceof ApiError && [4001, 4003].includes(e.code)) {
      onLinesChange(markByMessage(lines, e.message, e.code === 4001 ? '库存不足, 请减少数量或切换批次' : '批次不可用, 请切换批次'));
    }
    message.error(friendlyMessage(e));
  };

  const onSubmit = async () => {
    if (lines.length === 0) {
      message.warning('请先扫码或搜索添加材料');
      return;
    }
    const errs = validateCart(lines);
    onErrors(errs);
    if (Object.keys(errs).length) {
      message.error('有材料数量超出可用库存, 请调整标红的行');
      return;
    }
    let vals: FormVals;
    try {
      vals = await form.validateFields();
    } catch {
      return;
    }
    const full = { ...vals, projectNo: vals.projectNo!, usage: vals.usage!.trim() };
    setSubmitting(true);
    try {
      // 1) 预检: 库存/限额/是否需审批(离线时跳过, 由后端在重放时校验)
      let check: OutboundCheckVO | undefined;
      try {
        check = await api.post<OutboundCheckVO>('/stock/outbound/check', toOutboundReq(lines, { ...full, courseCode, source }), { silent: true });
      } catch (e) {
        if (!isNetworkError(e)) {
          handleBizError(e);
          return;
        }
      }
      if (check && (!check.ok || check.problems?.length)) {
        onLinesChange(applyProblems(lines, check.problems ?? []));
        const quota = check.monthlyQuota ? check.monthUsedAmount + check.totalAmount > check.monthlyQuota : false;
        Modal.warning({
          title: '暂时无法提交',
          content: (
            <div>
              {check.problems?.map((p) => (
                <div key={`${p.itemId}-${p.message}`}>· {p.itemName}: {p.message}</div>
              ))}
              {quota && (
                <div style={{ marginTop: 8 }}>
                  本月已领 {fmtMoney(check.monthUsedAmount)} + 本次 {fmtMoney(check.totalAmount)}, 超出限额 {fmtMoney(check.monthlyQuota)}
                </div>
              )}
            </div>
          ),
        });
        return;
      }
      // 2) 需审批时二次确认, 否则直接提交(省一步)
      if (check?.needApproval) {
        const go = await new Promise<boolean>((resolve) =>
          Modal.confirm({
            title: '本单需要老师审批',
            content: (
              <div>
                本单金额 <b>{fmtMoney(check!.totalAmount)}</b> 超过审批阈值, 提交后需项目负责老师审批通过才会出库。
                <br />
                本月已领 {fmtMoney(check!.monthUsedAmount)} / 限额 {fmtMoney(check!.monthlyQuota)}
              </div>
            ),
            okText: '提交审批',
            cancelText: '再想想',
            onOk: () => resolve(true),
            onCancel: () => resolve(false),
          }),
        );
        if (!go) return;
      }
      await doSubmit(full);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className={sticky ? styles.bottomBar : undefined}>
      <Form form={form} layout="vertical" requiredMark={false}>
        <Form.Item name="projectNo" rules={[{ required: true, message: '请选择项目号' }]} style={{ marginBottom: 8 }}>
          <ProjectSelect size="large" placeholder="项目号 / 课程(必选)" onChange={(_v: string | undefined, p?: ProjectOption) => setCourseCode(p?.courseCode)} />
        </Form.Item>
        <Form.Item style={{ marginBottom: 4 }}>
          <div className={styles.usageTags}>
            {usages.map((u) => (
              <Tag.CheckableTag key={u} checked={usage === u} onChange={() => form.setFieldValue('usage', u)}>
                {u}
              </Tag.CheckableTag>
            ))}
          </div>
          <Form.Item name="usage" noStyle rules={[{ required: true, whitespace: true, message: '请选择或填写用途' }]}>
            <Input placeholder="用途: 点上方标签或直接输入" maxLength={100} allowClear />
          </Form.Item>
        </Form.Item>
      </Form>
      <Space style={{ width: '100%', justifyContent: 'space-between', marginTop: 4 }} align="center">
        <div>
          <Typography.Text type="secondary">共 {totals.count} 项</Typography.Text>
          <div>
            <Typography.Text strong style={{ fontSize: 18, color: '#1677ff' }}>{fmtMoney(totals.totalAmount)}</Typography.Text>
          </div>
        </div>
        <Button
          type="primary"
          size="large"
          icon={<SendOutlined />}
          loading={submitting}
          disabled={lines.length === 0}
          onClick={onSubmit}
          style={{ minWidth: 140, height: 48, fontSize: 16 }}
        >
          提交领用
        </Button>
      </Space>
    </div>
  );
}
