import type { ReactNode } from 'react';
import { Alert, Steps } from 'antd';
import { useAppStore } from '@/stores/app';

/** 新手模式下显示的页面操作引导(关闭新手模式后不显示) */
export default function NoviceTip({ title, steps, children }: { title?: string; steps?: string[]; children?: ReactNode }) {
  const novice = useAppStore((s) => s.noviceMode);
  if (!novice) return null;
  return (
    <Alert
      type="info"
      showIcon
      closable
      style={{ marginBottom: 16 }}
      message={title ?? '操作指引'}
      description={
        <>
          {steps && (
            <Steps size="small" direction="horizontal" responsive current={-1}
              items={steps.map((s) => ({ title: s }))} style={{ marginTop: 8 }} />
          )}
          {children}
        </>
      }
    />
  );
}
