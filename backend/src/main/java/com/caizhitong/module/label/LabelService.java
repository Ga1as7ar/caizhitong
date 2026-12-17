package com.caizhitong.module.label;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.util.QrCodeUtils;
import com.caizhitong.domain.vo.ScanCodes;
import com.caizhitong.module.report.pdf.PdfFontProvider;
import com.caizhitong.module.report.pdf.PdfSupport;
import com.caizhitong.module.report.pdf.PdfTableWriter;
import lombok.RequiredArgsConstructor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.jdbc.core.DataClassRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

import static com.caizhitong.module.report.pdf.PdfTableWriter.MM;

/** 批次二维码标签(PDF 批量 / 单枚 PNG)。二维码内容统一为 {@code CZT:B:<batchCode>}。 */
@Service
@RequiredArgsConstructor
public class LabelService {
    /** 单次最多打印的标签数, 防止误操作生成超大 PDF。 */
    public static final int MAX_LABELS = 1000;

    private final JdbcTemplate jdbc;
    private final PdfFontProvider fonts;

    public List<LabelData> findBatches(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) throw BizException.badRequest("请选择要打印的批次");
        if (ids.size() > MAX_LABELS) throw BizException.badRequest("单次最多打印 " + MAX_LABELS + " 枚标签");
        String arr = toPgArray(ids);
        return jdbc.query("""
                SELECT b.id, b.batch_code, i.code AS item_code, i.name AS item_name, i.spec, i.unit, b.expire_date,
                       COALESCE(b.location, i.location) AS location
                FROM stock_batch b JOIN material_item i ON i.id = b.item_id
                WHERE b.id = ANY(?::bigint[])
                ORDER BY array_position(?::bigint[], b.id)
                """, new DataClassRowMapper<>(LabelData.class), arr, arr);
    }

    /** 某入库单生成的全部批次(按批次 ID 顺序)。 */
    public List<Long> batchIdsOfInbound(Long docId) {
        Integer exists = jdbc.queryForObject("SELECT count(*) FROM stock_document WHERE id = ? AND doc_type = 'IN'", Integer.class, docId);
        if (exists == null || exists == 0) throw BizException.notFound("入库单");
        return jdbc.queryForList("""
                SELECT id FROM (
                  SELECT batch_id AS id FROM stock_transaction WHERE doc_id = ? AND txn_type = 'IN'
                  UNION SELECT id FROM stock_batch WHERE inbound_doc_id = ?
                ) t ORDER BY id
                """, Long.class, docId, docId);
    }

    public byte[] batchPng(Long id, int size) {
        List<String> codes = jdbc.queryForList("SELECT batch_code FROM stock_batch WHERE id = ?", String.class, id);
        if (codes.isEmpty()) throw BizException.notFound("批次");
        return QrCodeUtils.png(ScanCodes.forBatch(codes.getFirst()), size);
    }

    /** 生成标签 PDF。 */
    public byte[] renderPdf(List<LabelData> labels, LabelLayout layout) throws IOException {
        if (labels.isEmpty()) throw BizException.notFound("批次");
        try (PDDocument doc = new PDDocument()) {
            PDFont font = fonts.load(doc);
            int per = layout.perPage();
            PDPageContentStream cs = null;
            float pageH = layout.pageHmm * MM;
            try {
                for (int i = 0; i < labels.size(); i++) {
                    int slot = i % per;
                    if (slot == 0) {
                        if (cs != null) cs.close();
                        PDPage page = new PDPage(layout.pageSize());
                        doc.addPage(page);
                        cs = new PDPageContentStream(doc, page);
                    }
                    int col = slot % layout.cols;
                    int row = slot / layout.cols;
                    float x = (layout.offsetXmm + col * layout.labelWmm) * MM;
                    float top = pageH - (layout.offsetYmm + row * layout.labelHmm) * MM;
                    drawLabel(doc, cs, font, layout, labels.get(i), x, top);
                }
            } finally {
                if (cs != null) cs.close();
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            fonts.save(doc, out);
            return out.toByteArray();
        }
    }

    private void drawLabel(PDDocument doc, PDPageContentStream cs, PDFont font, LabelLayout layout, LabelData d,
                           float x, float top) throws IOException {
        float w = layout.labelWmm * MM;
        float h = layout.labelHmm * MM;
        float pad = 2 * MM;
        float qr = h - 2 * pad;
        PDImageXObject img = LosslessFactory.createFromImage(doc,
                QrCodeUtils.image(ScanCodes.forBatch(d.batchCode()), 240));
        cs.drawImage(img, x + pad, top - pad - qr, qr, qr);

        float tx = x + pad + qr + pad;
        float tw = x + w - pad - tx;
        float base = top - pad - layout.titleSize;
        // 材料名(最多两行)
        for (String ln : wrap(font, d.itemName(), layout.titleSize, tw, 2)) {
            text(cs, font, layout.titleSize, tx, base, ln);
            base -= layout.titleSize * 1.2f;
        }
        base -= layout.textSize * 0.2f;
        List<String> lines = new ArrayList<>();
        if (d.spec() != null && !d.spec().isBlank()) lines.add("规格 " + d.spec());
        lines.add("批次 " + d.batchCode());
        lines.add("有效期 " + (d.expireDate() == null ? "长期" : PdfSupport.date(d.expireDate())));
        if (d.location() != null && !d.location().isBlank()) lines.add("货位 " + d.location());
        float bottom = top - h + pad;
        for (String ln : lines) {
            if (base < bottom) break;
            text(cs, font, layout.textSize, tx, base, ellipsize(font, ln, layout.textSize, tw));
            base -= layout.textSize * 1.25f;
        }
    }

    private void text(PDPageContentStream cs, PDFont font, float size, float x, float y, String s) throws IOException {
        if (s.isEmpty()) return;
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(s);
        cs.endText();
    }

    private float width(PDFont font, String s, float size) throws IOException {
        return font.getStringWidth(s) / 1000f * size;
    }

    private String ellipsize(PDFont font, String s, float size, float max) throws IOException {
        String t = fonts.safe(s);
        if (width(font, t, size) <= max) return t;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length(); ) {
            int cp = t.codePointAt(i);
            String ch = new String(Character.toChars(cp));
            if (width(font, sb + ch + "…", size) > max) break;
            sb.append(ch);
            i += Character.charCount(cp);
        }
        return sb + "…";
    }

    private List<String> wrap(PDFont font, String s, float size, float max, int maxLines) throws IOException {
        String t = fonts.safe(s);
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < t.length(); ) {
            int cp = t.codePointAt(i);
            String ch = new String(Character.toChars(cp));
            if (width(font, cur + ch, size) > max && cur.length() > 0) {
                if (out.size() == maxLines - 1) {
                    out.add(ellipsize(font, cur + t.substring(i), size, max));
                    return out;
                }
                out.add(cur.toString());
                cur.setLength(0);
            }
            cur.append(ch);
            i += Character.charCount(cp);
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    static String toPgArray(Collection<Long> ids) {
        return ids.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
    }
}
