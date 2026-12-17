import { Modal, Typography } from 'antd';
import QrScanner from './QrScanner';

/** 弹窗式扫码(入库添加行 / 盘点录入等复用); 关闭即释放摄像头 */
export default function ScanModal({ open, onClose, onDetected, title = '扫码', tip, keepOpen = true }: {
  open: boolean;
  onClose: () => void;
  onDetected: (code: string) => void;
  title?: string;
  tip?: string;
  /** 识别后是否保持弹窗(连续扫) */
  keepOpen?: boolean;
}) {
  return (
    <Modal open={open} onCancel={onClose} footer={null} title={title} destroyOnHidden width={480}>
      {tip && <Typography.Paragraph type="secondary">{tip}</Typography.Paragraph>}
      <QrScanner
        active={open}
        onDetected={(c) => {
          onDetected(c);
          if (!keepOpen) onClose();
        }}
      />
    </Modal>
  );
}
