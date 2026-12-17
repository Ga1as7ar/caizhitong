package com.caizhitong.module.report.doc;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.common.util.QrCodeUtils;
import com.caizhitong.module.report.pdf.PdfFontProvider;
import com.caizhitong.module.report.pdf.PdfSupport;
import com.caizhitong.module.report.pdf.PdfTableWriter;
import com.caizhitong.module.report.pdf.PdfTableWriter.Column;
import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.caizhitong.module.report.pdf.PdfSupport.money;
import static com.caizhitong.module.report.pdf.PdfSupport.nz;
import static com.caizhitong.module.report.pdf.PdfSupport.qty;
import static com.caizhitong.module.report.pdf.PdfTableWriter.MM;

/**
 * §17 单据 PDF: 《领用单》《入库单》《归还单》《报废单》《盘点调整单》。
 * 含单号二维码(防伪, 扫码可回查单据)、申请人、项目号、用途、明细表、合计金额(含大写)与签字栏。
 */
@Service
@RequiredArgsConstructor
public class DocumentPdfService {
    private final JdbcTemplate jdbc;
    private final PdfFontProvider fonts;
    private final ObjectMapper objectMapper;

    public static String titleOf(String docType) {
        return switch (docType) {
            case "IN" -> "入库单";
            case "OUT" -> "领用单";
            case "RETURN" -> "归还单";
            case "SCRAP" -> "报废单";
            case "ADJUST" -> "盘点调整单";
            default -> "单据";
        };
    }

    static String statusText(String s) {
        return switch (s) {
            case "PENDING_APPROVAL" -> "待审批";
            case "COMPLETED" -> "已完成";
            case "REJECTED" -> "已驳回";
            case "CANCELLED" -> "已撤回";
            default -> s;
        };
    }

    public record Rendered(String fileName, byte[] pdf) {
    }

    public Rendered render(Long docId, LoginUser user) throws IOException {
        List<Map<String, Object>> heads = jdbc.queryForList("""
                SELECT d.*, u.name AS applicant_name, u.dept AS applicant_dept, u.student_no,
                       a.name AS approver_name, s.name AS supplier_name, p.name AS project_name, p.fund_code,
                       rd.doc_no AS ref_doc_no
                FROM stock_document d
                JOIN sys_user u ON u.id = d.applicant_id
                LEFT JOIN sys_user a ON a.id = d.approver_id
                LEFT JOIN supplier s ON s.id = d.supplier_id
                LEFT JOIN project p ON p.project_no = d.project_no AND p.deleted = 0
                LEFT JOIN stock_document rd ON rd.id = d.ref_doc_id
                WHERE d.id = ?
                """, docId);
        if (heads.isEmpty()) throw BizException.notFound("单据");
        Map<String, Object> h = heads.getFirst();
        Long applicantId = ((Number) h.get("applicant_id")).longValue();
        // 学生(及游客)只能下载自己的单据
        if ((user.role() == Role.STUDENT || user.role() == Role.GUEST) && !applicantId.equals(user.id())) {
            throw new BizException(ErrorCode.FORBIDDEN, "只能下载本人的单据");
        }
        String docType = (String) h.get("doc_type");
        String docNo = (String) h.get("doc_no");
        List<Line> lines = loadLines(docId, h);

        try (PDDocument doc = new PDDocument()) {
            String title = titleOf(docType);
            PdfTableWriter w = new PdfTableWriter(doc, fonts, PdfTableWriter.A4_PORTRAIT, title + " " + docNo);
            float top = w.y();
            // 右上角二维码: 内容为单号
            float qrSize = 26 * MM;
            PDImageXObject qr = LosslessFactory.createFromImage(doc, QrCodeUtils.image(docNo, 260));
            w.image(qr, w.right() - qrSize, top, qrSize, qrSize);
            w.drawText(docNo, 7, w.right() - qrSize, top - qrSize - 8, null);

            w.title("材智通 · " + title, 18);
            w.line("单号：" + docNo + "    状态：" + statusText((String) h.get("status")), 10);
            List<String[]> kv = new ArrayList<>();
            kv.add(new String[]{"IN".equals(docType) || "SCRAP".equals(docType) || "ADJUST".equals(docType) ? "经办人" : "申请人",
                    nz((String) h.get("applicant_name")) + (h.get("student_no") != null ? "（" + h.get("student_no") + "）" : "")});
            kv.add(new String[]{"院系", nz((String) h.get("applicant_dept"))});
            kv.add(new String[]{"日期", PdfSupport.dateTime(toOdt(h.get("created_at")))});
            if ("OUT".equals(docType) || "RETURN".equals(docType)) {
                kv.add(new String[]{"项目号", nz((String) h.get("project_no"))
                        + (h.get("project_name") != null ? " " + h.get("project_name") : "")});
                kv.add(new String[]{"课程号", nz((String) h.get("course_code"))});
                kv.add(new String[]{"学期", nz((String) h.get("semester_code"))});
                kv.add(new String[]{"经费卡", nz((String) h.get("fund_code"))});
            }
            if ("IN".equals(docType)) kv.add(new String[]{"供应商", nz((String) h.get("supplier_name"))});
            if (h.get("ref_doc_no") != null) kv.add(new String[]{"原单号", (String) h.get("ref_doc_no")});
            if (h.get("approver_name") != null) {
                kv.add(new String[]{"审批人", h.get("approver_name") + " " + PdfSupport.dateTime(toOdt(h.get("approved_at")))});
            }
            w.keyValues(kv, 2, 10, w.contentWidth() - qrSize - 4 * MM);
            String usageLabel = "SCRAP".equals(docType) ? "报废原因" : "用途";
            String usage = h.get("usage") != null ? (String) h.get("usage") : ("SCRAP".equals(docType) ? (String) h.get("remark") : null);
            if (usage != null) w.line(usageLabel + "：" + usage, 10);
            if (h.get("remark") != null && !"SCRAP".equals(docType)) w.line("备注：" + h.get("remark"), 10);
            float minY = top - qrSize - 14;
            if (w.y() > minY) w.space(w.y() - minY);
            w.space(4);

            w.beginTable(List.of(
                    Column.center("序号", 0.6f), Column.left("物料编码", 1.3f), Column.left("名称", 2.4f),
                    Column.left("规格", 1.8f), Column.left("批次号", 1.6f), Column.center("单位", 0.7f),
                    Column.right("数量", 1.0f), Column.right("单价", 1.1f), Column.right("金额", 1.3f)), 9);
            BigDecimal totalQty = BigDecimal.ZERO;
            BigDecimal totalAmount = BigDecimal.ZERO;
            int i = 1;
            for (Line l : lines) {
                w.row(List.of(String.valueOf(i++), nz(l.itemCode), nz(l.itemName), nz(l.spec), nz(l.batchCode), nz(l.unit),
                        qty(l.qty), money(l.unitPrice), money(l.amount)));
                totalQty = totalQty.add(l.qty == null ? BigDecimal.ZERO : l.qty);
                totalAmount = totalAmount.add(l.amount == null ? BigDecimal.ZERO : l.amount);
            }
            totalAmount = totalAmount.setScale(2, RoundingMode.HALF_UP);
            w.row(List.of("", "合计", "", "", "", "", qty(totalQty), "", money(totalAmount)), true);
            w.endTable();
            w.space(6);
            w.line("合计金额（大写）：" + PdfSupport.rmbUpper(totalAmount) + "    （小写）¥" + money(totalAmount), 10);
            w.space(18);
            // 签字栏
            w.ensureSpace(40);
            String[] signs = switch (docType) {
                case "IN" -> new String[]{"采购/经办人", "验收人", "库管员"};
                case "OUT" -> new String[]{"领用人", "项目负责人", "库管员"};
                case "RETURN" -> new String[]{"归还人", "验收人", "库管员"};
                case "SCRAP" -> new String[]{"经办人", "审核人", "负责人"};
                default -> new String[]{"盘点人", "复核人", "负责人"};
            };
            float colW = w.contentWidth() / signs.length;
            float base = w.y() - 12;
            for (int k = 0; k < signs.length; k++) {
                float x = w.left() + k * colW;
                w.drawText(signs[k] + "（签字）：", 10, x, base, null);
                w.hline(x + 70, x + colW - 10, base - 2);
                w.drawText("日期：", 10, x, base - 22, null);
                w.hline(x + 34, x + colW - 10, base - 24);
            }
            w.space(40);
            w.finish("材智通智慧材料库 · 扫描右上角二维码可核验单据真伪 · 打印时间 " + PdfSupport.nowText());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            fonts.save(doc, out);
            return new Rendered(title + "-" + docNo + ".pdf", out.toByteArray());
        }
    }

    record Line(String itemCode, String itemName, String spec, String unit, String batchCode,
                BigDecimal qty, BigDecimal unitPrice, BigDecimal amount) {
    }

    private List<Line> loadLines(Long docId, Map<String, Object> head) {
        List<Line> lines = jdbc.query("""
                SELECT i.code, i.name, i.spec, i.unit, b.batch_code, t.qty, t.unit_price, t.amount
                FROM stock_transaction t
                JOIN material_item i ON i.id = t.item_id
                JOIN stock_batch b ON b.id = t.batch_id
                WHERE t.doc_id = ? ORDER BY t.id
                """, (rs, n) -> new Line(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getBigDecimal(6), rs.getBigDecimal(7), rs.getBigDecimal(8)), docId);
        if (!lines.isEmpty() || head.get("payload") == null) return lines;
        // 待审批领用单尚未生成事务, 明细取自 payload(兼容 [..] 或 {lines:[..]} 两种结构)
        try {
            JsonNode p = objectMapper.readTree(String.valueOf(head.get("payload")));
            JsonNode arr = p.isArray() ? p : p.path("lines");
            if (!arr.isArray()) return lines;
            List<Long> itemIds = new ArrayList<>();
            arr.forEach(n -> { if (n.hasNonNull("itemId")) itemIds.add(n.get("itemId").asLong()); });
            Map<Long, String[]> items = new HashMap<>();
            if (!itemIds.isEmpty()) {
                jdbc.query("SELECT id, code, name, spec, unit, unit_price FROM material_item WHERE id = ANY(?::bigint[])",
                        rs -> {
                            items.put(rs.getLong(1), new String[]{rs.getString(2), rs.getString(3), rs.getString(4),
                                    rs.getString(5), rs.getBigDecimal(6).toPlainString()});
                        }, itemIds.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(",", "{", "}")));
            }
            List<Line> out = new ArrayList<>();
            for (JsonNode n : arr) {
                String[] it = items.getOrDefault(n.path("itemId").asLong(), new String[]{"", n.path("itemName").asText(""), "", "", "0"});
                BigDecimal q = n.hasNonNull("qty") ? n.get("qty").decimalValue() : BigDecimal.ZERO;
                BigDecimal price = n.hasNonNull("unitPrice") ? n.get("unitPrice").decimalValue() : new BigDecimal(it[4]);
                BigDecimal amt = n.hasNonNull("amount") ? n.get("amount").decimalValue() : q.multiply(price).setScale(2, RoundingMode.HALF_UP);
                out.add(new Line(it[0], it[1], it[2], it[3], "（待分配）", q, price, amt));
            }
            return out;
        } catch (Exception e) {
            return lines;
        }
    }

    static OffsetDateTime toOdt(Object o) {
        if (o == null) return null;
        if (o instanceof OffsetDateTime odt) return odt;
        if (o instanceof Timestamp ts) return ts.toInstant().atZone(PdfSupport.ZONE).toOffsetDateTime();
        return null;
    }
}
