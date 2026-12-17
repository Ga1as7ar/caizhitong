package com.caizhitong.module.report.pdf;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.awt.Color;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 轻量 PDF 版式/表格工具(PDFBox 3), 供报表、单据复用:
 * 标题、键值信息区、表格(列宽按权重分配、数字右对齐、单元格自动换行)、自动分页并在新页重复表头、
 * 页眉(续页标题)与页脚(左侧说明 + "第 x / y 页")。
 * <p>用法: new → title/line/keyValues → beginTable → row... → endTable → finish → fonts.save(doc, out)。
 */
public class PdfTableWriter {

    public enum Align { LEFT, CENTER, RIGHT }

    /** 表格列: header 表头, weight 宽度权重, align 对齐方式(数字列用 RIGHT)。 */
    public record Column(String header, float weight, Align align) {
        public static Column left(String h, float w) { return new Column(h, w, Align.LEFT); }
        public static Column right(String h, float w) { return new Column(h, w, Align.RIGHT); }
        public static Column center(String h, float w) { return new Column(h, w, Align.CENTER); }
    }

    public static final float MM = 72f / 25.4f;
    public static final PDRectangle A4_PORTRAIT = PDRectangle.A4;
    public static final PDRectangle A4_LANDSCAPE = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth());
    private static final Color HEADER_BG = new Color(230, 234, 242);
    private static final Color HIGHLIGHT_BG = new Color(255, 248, 220);
    private static final Color BORDER = new Color(150, 150, 150);
    private static final Color GRAY_TEXT = new Color(110, 110, 110);
    private static final int MAX_CELL_LINES = 3;

    private final PDDocument doc;
    private final PdfFontProvider fonts;
    private final PDFont font;
    private final PDRectangle pageSize;
    private final float margin;
    private final String runningTitle;
    private final List<PDPage> pages = new ArrayList<>();
    private PDPageContentStream cs;
    private float y;

    private List<Column> columns;
    private float[] widths;
    private float tableFontSize = 9f;
    private final float pad = 3f;
    private boolean tableActive;

    public PdfTableWriter(PDDocument doc, PdfFontProvider fonts, PDRectangle pageSize, String runningTitle) throws IOException {
        this(doc, fonts, pageSize, 15 * MM, runningTitle);
    }

    public PdfTableWriter(PDDocument doc, PdfFontProvider fonts, PDRectangle pageSize, float margin, String runningTitle) throws IOException {
        this.doc = doc;
        this.fonts = fonts;
        this.font = fonts.load(doc);
        this.pageSize = pageSize;
        this.margin = margin;
        this.runningTitle = runningTitle;
        newPage();
    }

    // ------------------------------------------------------------------ 基础访问
    public PDDocument document() { return doc; }
    public PDFont font() { return font; }
    public PDPageContentStream content() { return cs; }
    public float y() { return y; }
    public float left() { return margin; }
    public float right() { return pageSize.getWidth() - margin; }
    public float contentWidth() { return pageSize.getWidth() - 2 * margin; }
    public int pageCount() { return pages.size(); }

    private float bottom() { return margin + 14; }

    // ------------------------------------------------------------------ 文本工具
    /**
     * 字形宽度缓存(1/1000 em)。折行/截断需要逐字测宽, 每次都调用 PDType0Font.getStringWidth
     * 会对 2400 万字节的 CJK 字体反复做 cmap/hmtx 查找, 大报表(数万行)生成耗时数十秒。
     * 宽度只与码点有关, 缓存后测宽变为一次 HashMap 查找。
     */
    private final java.util.Map<Integer, Float> glyphWidth = new java.util.HashMap<>();

    private float codePointWidth(int cp) throws IOException {
        Float w = glyphWidth.get(cp);
        if (w == null) {
            w = font.getStringWidth(new String(Character.toChars(cp)));
            glyphWidth.put(cp, w);
        }
        return w;
    }

    /** 已经过 fonts.safe 处理的文本宽度。 */
    private float safeTextWidth(String t, float size) throws IOException {
        float units = 0;
        for (int i = 0; i < t.length(); ) {
            int cp = t.codePointAt(i);
            units += codePointWidth(cp);
            i += Character.charCount(cp);
        }
        return units / 1000f * size;
    }

    public float textWidth(String s, float size) throws IOException {
        return safeTextWidth(fonts.safe(s), size);
    }

    public void drawText(String s, float size, float x, float baseline, Color color) throws IOException {
        String t = fonts.safe(s);
        if (t.isEmpty()) return;
        cs.beginText();
        cs.setFont(font, size);
        cs.setNonStrokingColor(color == null ? Color.BLACK : color);
        cs.newLineAtOffset(x, baseline);
        cs.showText(t);
        cs.endText();
        cs.setNonStrokingColor(Color.BLACK);
    }

    /** 截断到指定宽度(超出以 … 结尾)。 */
    public String ellipsize(String s, float size, float maxWidth) throws IOException {
        String t = fonts.safe(s);
        if (safeTextWidth(t, size) <= maxWidth) return t;
        StringBuilder sb = new StringBuilder();
        float w = safeTextWidth("…", size);
        for (int i = 0; i < t.length(); ) {
            int cp = t.codePointAt(i);
            float cw = codePointWidth(cp) / 1000f * size;
            if (w + cw > maxWidth) break;
            sb.appendCodePoint(cp);
            w += cw;
            i += Character.charCount(cp);
        }
        return sb + "…";
    }

    /** 按宽度逐字折行(兼容中英文混排), 最多 maxLines 行, 超出部分省略。 */
    public List<String> wrap(String s, float size, float maxWidth, int maxLines) throws IOException {
        List<String> lines = new ArrayList<>();
        String t = fonts.safe(s);
        if (t.isEmpty()) {
            lines.add("");
            return lines;
        }
        StringBuilder cur = new StringBuilder();
        float w = 0;
        int i = 0;
        while (i < t.length()) {
            int cp = t.codePointAt(i);
            float cw = codePointWidth(cp) / 1000f * size;
            if (w + cw > maxWidth && cur.length() > 0) {
                lines.add(cur.toString());
                if (lines.size() == maxLines) {
                    String last = lines.removeLast();
                    lines.add(ellipsize(last + t.substring(i), size, maxWidth));
                    return lines;
                }
                cur.setLength(0);
                w = 0;
            }
            cur.appendCodePoint(cp);
            w += cw;
            i += Character.charCount(cp);
        }
        lines.add(cur.toString());
        return lines;
    }

    // ------------------------------------------------------------------ 版式
    private void newPage() throws IOException {
        if (cs != null) cs.close();
        PDPage p = new PDPage(pageSize);
        doc.addPage(p);
        pages.add(p);
        cs = new PDPageContentStream(doc, p);
        y = pageSize.getHeight() - margin;
        if (pages.size() > 1 && runningTitle != null) {
            drawText(runningTitle + "（续）", 8, margin, y - 8, GRAY_TEXT);
            y -= 14;
        }
        if (tableActive) drawHeader();
    }

    /** 剩余空间不足 h 时换页。 */
    public void ensureSpace(float h) throws IOException {
        if (y - h < bottom()) newPage();
    }

    public void space(float h) {
        y -= h;
    }

    /** 居中标题。 */
    public void title(String text, float size) throws IOException {
        ensureSpace(size + 10);
        float w = textWidth(text, size);
        drawText(text, size, (pageSize.getWidth() - w) / 2, y - size, null);
        y -= size + 10;
    }

    /** 左对齐单行文本(过长截断)。 */
    public void line(String text, float size, Color color) throws IOException {
        ensureSpace(size + 5);
        drawText(ellipsize(text, size, contentWidth()), size, margin, y - size, color);
        y -= size + 5;
    }

    public void line(String text, float size) throws IOException {
        line(text, size, null);
    }

    /** 键值信息区: 每行 perRow 组 "键：值", 宽度平分。 */
    public void keyValues(List<String[]> kvs, int perRow, float size, float maxWidth) throws IOException {
        float cellW = maxWidth / perRow;
        for (int i = 0; i < kvs.size(); i += perRow) {
            ensureSpace(size + 6);
            for (int j = 0; j < perRow && i + j < kvs.size(); j++) {
                String[] kv = kvs.get(i + j);
                String text = kv[0] + "：" + (kv[1] == null ? "" : kv[1]);
                drawText(ellipsize(text, size, cellW - 6), size, margin + j * cellW, y - size, null);
            }
            y -= size + 6;
        }
    }

    /** 在当前页绝对位置绘制图片(左上角坐标)。 */
    public void image(PDImageXObject img, float x, float top, float w, float h) throws IOException {
        cs.drawImage(img, x, top - h, w, h);
    }

    public void hline(float x1, float x2, float yy) throws IOException {
        cs.setStrokingColor(BORDER);
        cs.setLineWidth(0.5f);
        cs.moveTo(x1, yy);
        cs.lineTo(x2, yy);
        cs.stroke();
    }

    // ------------------------------------------------------------------ 表格
    public void beginTable(List<Column> cols, float fontSize) throws IOException {
        this.columns = cols;
        this.tableFontSize = fontSize;
        float total = 0;
        for (Column c : cols) total += c.weight();
        widths = new float[cols.size()];
        for (int i = 0; i < cols.size(); i++) widths[i] = contentWidth() * cols.get(i).weight() / total;
        ensureSpace(lineHeight() * 2 + 4 * pad);
        tableActive = true;
        drawHeader();
    }

    public void endTable() {
        tableActive = false;
    }

    private float lineHeight() {
        return tableFontSize * 1.3f;
    }

    private void drawHeader() throws IOException {
        List<String> hs = columns.stream().map(Column::header).toList();
        drawRow(hs, HEADER_BG, true);
    }

    public void row(List<String> cells) throws IOException {
        row(cells, false);
    }

    /** 输出一行; highlight=true 时底色高亮(用于合计行)。 */
    public void row(List<String> cells, boolean highlight) throws IOException {
        drawRow(cells, highlight ? HIGHLIGHT_BG : null, false);
    }

    private void drawRow(List<String> cells, Color bg, boolean header) throws IOException {
        List<List<String>> wrapped = new ArrayList<>(columns.size());
        int maxLines = 1;
        for (int i = 0; i < columns.size(); i++) {
            String v = i < cells.size() && cells.get(i) != null ? cells.get(i) : "";
            List<String> ls = wrap(v, tableFontSize, widths[i] - 2 * pad, MAX_CELL_LINES);
            wrapped.add(ls);
            maxLines = Math.max(maxLines, ls.size());
        }
        float h = maxLines * lineHeight() + 2 * pad;
        if (!header && y - h < bottom()) {
            newPage(); // newPage 会在 tableActive 时重绘表头
        }
        float x = margin;
        float top = y;
        if (bg != null) {
            cs.setNonStrokingColor(bg);
            cs.addRect(margin, top - h, contentWidth(), h);
            cs.fill();
            cs.setNonStrokingColor(Color.BLACK);
        }
        for (int i = 0; i < columns.size(); i++) {
            Align al = header ? Align.CENTER : columns.get(i).align();
            float base = top - pad - tableFontSize;
            for (String ln : wrapped.get(i)) {
                float tw = textWidth(ln, tableFontSize);
                float tx = switch (al) {
                    case LEFT -> x + pad;
                    case RIGHT -> x + widths[i] - pad - tw;
                    case CENTER -> x + (widths[i] - tw) / 2;
                };
                drawText(ln, tableFontSize, tx, base, null);
                base -= lineHeight();
            }
            x += widths[i];
        }
        // 边框
        cs.setStrokingColor(BORDER);
        cs.setLineWidth(0.5f);
        cs.addRect(margin, top - h, contentWidth(), h);
        float vx = margin;
        for (int i = 0; i < widths.length - 1; i++) {
            vx += widths[i];
            cs.moveTo(vx, top);
            cs.lineTo(vx, top - h);
        }
        cs.stroke();
        y -= h;
    }

    // ------------------------------------------------------------------ 结束
    /** 关闭内容流并为每页加页脚。footerLeft 例如 "材智通 · 导出时间 2026-11-10 09:30"。 */
    public void finish(String footerLeft) throws IOException {
        if (cs != null) {
            cs.close();
            cs = null;
        }
        int n = pages.size();
        for (int i = 0; i < n; i++) {
            try (PDPageContentStream c = new PDPageContentStream(doc, pages.get(i), PDPageContentStream.AppendMode.APPEND, true, true)) {
                this.cs = c;
                String pageText = "第 " + (i + 1) + " / " + n + " 页";
                float w = textWidth(pageText, 8);
                drawText(pageText, 8, pageSize.getWidth() - margin - w, margin / 2, GRAY_TEXT);
                if (footerLeft != null) {
                    drawText(ellipsize(footerLeft, 8, contentWidth() - w - 20), 8, margin, margin / 2, GRAY_TEXT);
                }
            }
        }
        this.cs = null;
    }
}
