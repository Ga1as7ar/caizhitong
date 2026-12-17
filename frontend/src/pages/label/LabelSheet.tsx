import { QRCodeSVG } from 'qrcode.react';
import type { BatchVO } from '@/api/types';
import { fmtDate } from '@/utils/format';
import { batchQrContent, type LayoutSpec } from './labelLogic';

/** 单枚批次标签(尺寸 mm, 内容: 二维码 + 名称/批次号/有效期/货位) */
export function BatchLabel({ batch, spec }: { batch: BatchVO; spec: LayoutSpec }) {
  const qr = Math.min(spec.height - 4, spec.width * 0.42);
  const big = spec.height >= 50;
  const fs = big ? 3.6 : spec.height <= 30 ? 2.4 : 2.7; // mm
  return (
    <div className="czt-label" style={{ width: `${spec.width}mm`, height: `${spec.height}mm`, fontSize: `${fs}mm` }}>
      <div className="czt-label__qr" style={{ width: `${qr}mm`, height: `${qr}mm` }}>
        <QRCodeSVG value={batchQrContent(batch.batchCode)} level="M" marginSize={0} size={256} />
      </div>
      <div className="czt-label__text">
        <div className="czt-label__name" style={{ fontSize: `${fs * 1.2}mm` }}>{batch.itemName}</div>
        <div className="czt-label__line czt-label__brand">{batch.itemCode} · {batch.unit}</div>
        <div className="czt-label__line">批次 {batch.batchCode}</div>
        <div className="czt-label__line">有效期 {fmtDate(batch.expireDate)}</div>
        {batch.location && <div className="czt-label__line">货位 {batch.location}</div>}
        {big && batch.supplierName && <div className="czt-label__line czt-label__brand">{batch.supplierName}</div>}
      </div>
    </div>
  );
}

/** 一页标签网格(打印/预览共用), 按版式列数排布 */
export function LabelPage({ batches, spec, className, style }: {
  batches: BatchVO[]; spec: LayoutSpec; className?: string; style?: React.CSSProperties;
}) {
  const colGap = spec.cols > 1 ? (spec.pageWidth - spec.cols * spec.width) / (spec.cols + 1) : 0;
  const rowGap = spec.rows > 1 ? (spec.pageHeight - spec.rows * spec.height) / (spec.rows + 1) : 0;
  return (
    <div
      className={className}
      style={{
        width: `${spec.pageWidth}mm`,
        height: `${spec.pageHeight}mm`,
        gridTemplateColumns: `repeat(${spec.cols}, ${spec.width}mm)`,
        gridAutoRows: `${spec.height}mm`,
        columnGap: `${Math.max(0, colGap)}mm`,
        rowGap: `${Math.max(0, rowGap)}mm`,
        padding: `${Math.max(0, rowGap)}mm ${Math.max(0, colGap)}mm`,
        boxSizing: 'border-box',
        alignContent: 'start',
        ...style,
      }}
    >
      {batches.map((b, i) => <BatchLabel key={`${b.id}-${i}`} batch={b} spec={spec} />)}
    </div>
  );
}

/** 版式示意图(缩略网格) */
export function LayoutThumb({ spec }: { spec: LayoutSpec }) {
  const w = spec.value === 'THERMAL_50x30' ? 50 : 42;
  const h = spec.value === 'THERMAL_50x30' ? 30 : 60;
  return (
    <div
      className="czt-layout-thumb"
      style={{ width: w, height: h, gridTemplateColumns: `repeat(${spec.cols}, 1fr)`, gridTemplateRows: `repeat(${spec.rows}, 1fr)` }}
    >
      {Array.from({ length: spec.cols * spec.rows }, (_, i) => <i key={i} />)}
    </div>
  );
}
