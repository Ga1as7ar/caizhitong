import { Button, Image, Modal, Space, Typography } from 'antd';
import { PrinterOutlined } from '@ant-design/icons';

/** 二维码图片预览 + 打印(新窗口仅含二维码与说明, 调用浏览器打印) */
export default function QrImageModal({ open, onClose, src, title, lines = [] }: {
  open: boolean;
  onClose: () => void;
  src?: string;
  title: string;
  /** 打印时附在二维码下方的文字 */
  lines?: string[];
}) {
  const print = () => {
    if (!src) return;
    const w = window.open('', '_blank', 'width=420,height=560');
    if (!w) return;
    const esc = (s: string) => s.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]!);
    w.document.write(`<!doctype html><html><head><meta charset="utf-8"><title>${esc(title)}</title>
      <style>body{font-family:sans-serif;text-align:center;margin:16px}img{width:240px;height:240px}p{margin:4px 0;font-size:13px}</style>
      </head><body><img src="${esc(new URL(src, location.href).href)}" onload="setTimeout(function(){window.print();},200)"/>
      ${[title, ...lines].map((l) => `<p>${esc(l)}</p>`).join('')}</body></html>`);
    w.document.close();
  };
  return (
    <Modal open={open} onCancel={onClose} title={title} footer={null} width={360} destroyOnHidden>
      <Space direction="vertical" align="center" style={{ width: '100%' }}>
        {src && <Image src={src} width={240} height={240} preview={false} alt="二维码" />}
        {lines.map((l) => (
          <Typography.Text key={l} type="secondary">{l}</Typography.Text>
        ))}
        <Button type="primary" icon={<PrinterOutlined />} onClick={print}>打印</Button>
      </Space>
    </Modal>
  );
}
