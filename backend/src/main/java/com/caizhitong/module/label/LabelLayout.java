package com.caizhitong.module.label;

import org.apache.pdfbox.pdmodel.common.PDRectangle;

import static com.caizhitong.module.report.pdf.PdfTableWriter.MM;

/**
 * 标签版式(单位 mm)。
 * <ul>
 *   <li>A4_3x8: A4 不干胶 3 列 × 8 行, 每枚 70×37mm, 每页 24 枚(默认)。</li>
 *   <li>A4_2x5: A4 大标签 2 列 × 5 行, 每枚 100×57mm, 每页 10 枚。</li>
 *   <li>THERMAL_50x30: 热敏打印机单列, 页面即标签 50×30mm, 每页 1 枚。</li>
 * </ul>
 */
public enum LabelLayout {
    A4_3x8(210, 297, 3, 8, 70, 37, 0, 0.5f, 9f, 7f),
    A4_2x5(210, 297, 2, 5, 100, 57, 5, 6, 12f, 9f),
    THERMAL_50x30(50, 30, 1, 1, 50, 30, 0, 0, 7f, 6f);

    public final float pageWmm, pageHmm, labelWmm, labelHmm, offsetXmm, offsetYmm;
    public final int cols, rows;
    public final float titleSize, textSize;

    LabelLayout(float pageWmm, float pageHmm, int cols, int rows, float labelWmm, float labelHmm,
                float offsetXmm, float offsetYmm, float titleSize, float textSize) {
        this.pageWmm = pageWmm;
        this.pageHmm = pageHmm;
        this.cols = cols;
        this.rows = rows;
        this.labelWmm = labelWmm;
        this.labelHmm = labelHmm;
        this.offsetXmm = offsetXmm;
        this.offsetYmm = offsetYmm;
        this.titleSize = titleSize;
        this.textSize = textSize;
    }

    public int perPage() {
        return cols * rows;
    }

    public PDRectangle pageSize() {
        return new PDRectangle(pageWmm * MM, pageHmm * MM);
    }

    public static LabelLayout parse(String s) {
        if (s == null || s.isBlank()) return A4_3x8;
        for (LabelLayout l : values()) {
            if (l.name().equalsIgnoreCase(s.trim())) return l;
        }
        throw new com.caizhitong.common.exception.BizException(
                com.caizhitong.common.exception.ErrorCode.BAD_REQUEST, "不支持的标签版式: " + s);
    }
}
