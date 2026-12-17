package com.caizhitong.module.report;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.module.report.dto.FundRow;
import com.caizhitong.module.report.dto.InventoryLine;
import com.caizhitong.module.report.dto.ReportQuery;
import com.caizhitong.module.report.dto.SummaryRow;
import com.caizhitong.module.report.dto.TxnLine;
import com.caizhitong.module.report.excel.ReportTemplateLoader;
import com.caizhitong.module.report.excel.TemplateExcelWriter;
import com.caizhitong.module.report.pdf.PdfFontProvider;
import com.caizhitong.module.report.pdf.PdfSupport;
import com.caizhitong.module.report.pdf.PdfTableWriter;
import com.caizhitong.module.report.pdf.PdfTableWriter.Column;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.caizhitong.module.report.pdf.PdfSupport.money;
import static com.caizhitong.module.report.pdf.PdfSupport.nz;
import static com.caizhitong.module.report.pdf.PdfSupport.qty;

/**
 * 报表导出: xlsx(模板填充, 流式) 与 pdf(PdfTableWriter)。
 * 合计行由程序按与明细相同的数据逐项累加得到, 保证"明细之和 = 合计", 与人工核对零误差。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportExportService {
    /** PDF 最多渲染的明细行数(超出时提示改用 Excel; 合计仍按全量计算)。 */
    public static final int PDF_MAX_ROWS = 20000;

    private final ReportQueryService query;
    private final ReportTemplateLoader templates;
    private final PdfFontProvider fonts;

    public enum Format { XLSX, PDF;
        public static Format of(String s) {
            if (s == null || s.isBlank() || s.equalsIgnoreCase("xlsx")) return XLSX;
            if (s.equalsIgnoreCase("pdf")) return PDF;
            throw BizException.badRequest("format 仅支持 xlsx 或 pdf");
        }
        public String ext() { return name().toLowerCase(); }
        public String contentType() {
            return this == PDF ? "application/pdf" : "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        }
    }

    // ================================================================== 学期耗材汇总
    static final List<String> SUMMARY_FIELDS = List.of("categoryName", "itemCode", "itemName", "spec", "unit",
            "outQty", "returnQty", "scrapQty", "netQty", "outAmount", "returnAmount", "netAmount");

    public void semesterSummary(ReportQuery q, Format f, String operator, OutputStream out) {
        List<SummaryRow> rows = query.semesterSummary(q);
        String title = "学期耗材汇总表" + (q.getSemesterCode() != null ? "（" + q.getSemesterCode() + "）" : "");
        String sub = cond(q, operator);
        BigDecimal outAmt = BigDecimal.ZERO, retAmt = BigDecimal.ZERO, netAmt = BigDecimal.ZERO;
        for (SummaryRow r : rows) {
            outAmt = outAmt.add(r.outAmount());
            retAmt = retAmt.add(r.returnAmount());
            netAmt = netAmt.add(r.netAmount());
        }
        if (f == Format.XLSX) {
            try (InputStream tpl = templates.open("semester-summary.xlsx");
                 TemplateExcelWriter w = new TemplateExcelWriter(tpl, out)) {
                w.fillValues(0, Map.of("title", title, "subtitle", sub));
                List<Map<String, Object>> data = new ArrayList<>(rows.size());
                for (SummaryRow r : rows) {
                    data.add(TemplateExcelWriter.row(SUMMARY_FIELDS, "categoryName", r.categoryName(), "itemCode", r.itemCode(),
                            "itemName", r.itemName(), "spec", r.spec(), "unit", r.unit(), "outQty", r.outQty(),
                            "returnQty", r.returnQty(), "scrapQty", r.scrapQty(), "netQty", r.netQty(),
                            "outAmount", r.outAmount(), "returnAmount", r.returnAmount(), "netAmount", r.netAmount()));
                }
                w.append(0, data);
                w.appendTotal(0, TemplateExcelWriter.row(SUMMARY_FIELDS, "categoryName", "合计（" + rows.size() + " 种材料）",
                        "outAmount", outAmt, "returnAmount", retAmt, "netAmount", netAmt));
            } catch (IOException e) {
                throw exportFailed(e);
            }
            return;
        }
        pdf(out, PdfTableWriter.A4_LANDSCAPE, title, sub, w -> {
            w.beginTable(List.of(Column.left("类目", 1.6f), Column.left("物料编码", 1.1f), Column.left("材料名称", 2f),
                    Column.left("规格", 1.4f), Column.center("单位", 0.6f), Column.right("领用数", 0.9f),
                    Column.right("归还数", 0.9f), Column.right("报废数", 0.9f), Column.right("净耗数", 0.9f),
                    Column.right("领用金额", 1.2f), Column.right("归还金额", 1.2f), Column.right("净耗金额", 1.2f)), 8);
            for (SummaryRow r : rows) {
                w.row(List.of(nz(r.categoryName()), nz(r.itemCode()), nz(r.itemName()), nz(r.spec()), nz(r.unit()),
                        qty(r.outQty()), qty(r.returnQty()), qty(r.scrapQty()), qty(r.netQty()),
                        money(r.outAmount()), money(r.returnAmount()), money(r.netAmount())));
            }
        }, List.of("合计（" + rows.size() + " 种材料）", "", "", "", "", "", "", "", "",
                money(outAmt), money(retAmt), money(netAmt)));
    }

    // ================================================================== 经费对应表
    static final List<String> FUND_FIELDS = List.of("projectNo", "projectName", "projectTypeName", "fundCode", "ownerName",
            "courseCode", "txnCount", "outAmount", "returnAmount", "netAmount", "budgetAmount", "budgetUsedRate");
    static final List<String> DETAIL_FIELDS = List.of("projectNo", "fundCode", "time", "docNo", "userName", "itemCode",
            "itemName", "spec", "unit", "txnTypeName", "qty", "unitPrice", "amount", "usage");

    public void fundMapping(ReportQuery q, Format f, String operator, OutputStream out) {
        List<FundRow> rows = query.fundMapping(q);
        String title = "经费对应表" + (q.getSemesterCode() != null ? "（" + q.getSemesterCode() + "）" : "");
        String sub = cond(q, operator);
        long cnt = 0;
        BigDecimal outAmt = BigDecimal.ZERO, retAmt = BigDecimal.ZERO, netAmt = BigDecimal.ZERO;
        for (FundRow r : rows) {
            cnt += r.txnCount();
            outAmt = outAmt.add(r.outAmount());
            retAmt = retAmt.add(r.returnAmount());
            netAmt = netAmt.add(r.netAmount());
        }
        final long totalCnt = cnt;
        final BigDecimal outTotal = outAmt, retTotal = retAmt, netTotal = netAmt;
        if (f == Format.XLSX) {
            try (InputStream tpl = templates.open("fund-mapping.xlsx");
                 TemplateExcelWriter w = new TemplateExcelWriter(tpl, out)) {
                w.fillValues(0, Map.of("title", title, "subtitle", sub));
                List<Map<String, Object>> data = new ArrayList<>();
                for (FundRow r : rows) {
                    data.add(TemplateExcelWriter.row(FUND_FIELDS, "projectNo", r.projectNo(), "projectName", r.projectName(),
                            "projectTypeName", projectTypeName(r.projectType()), "fundCode", r.fundCode(),
                            "ownerName", r.ownerName(), "courseCode", r.courseCode(), "txnCount", r.txnCount(),
                            "outAmount", r.outAmount(), "returnAmount", r.returnAmount(), "netAmount", r.netAmount(),
                            "budgetAmount", r.budgetAmount(), "budgetUsedRate", r.budgetUsedRate()));
                }
                w.append(0, data);
                w.appendTotal(0, TemplateExcelWriter.row(FUND_FIELDS, "projectNo", "合计", "txnCount", totalCnt,
                        "outAmount", outAmt, "returnAmount", retAmt, "netAmount", netAmt));
                // 明细 sheet: 流式分块写入
                w.fillValues(1, Map.of("title", title + " - 领用明细", "subtitle", sub));
                TemplateExcelWriter.Buffer buf = w.buffer(1);
                BigDecimal[] detailSum = {BigDecimal.ZERO};
                query.streamFundDetails(q, l -> {
                    detailSum[0] = detailSum[0].add(l.amount());
                    buf.add(detailRow(l));
                });
                buf.flush();
                w.appendTotal(1, TemplateExcelWriter.row(DETAIL_FIELDS, "projectNo", "合计（" + buf.count() + " 笔）",
                        "amount", detailSum[0]));
            } catch (IOException e) {
                throw exportFailed(e);
            }
            return;
        }
        pdf(out, PdfTableWriter.A4_LANDSCAPE, title, sub, w -> {
            w.line("一、经费汇总", 11);
            w.beginTable(List.of(Column.left("项目号", 1.2f), Column.left("项目/课程名称", 2f), Column.center("类型", 0.6f),
                    Column.left("经费卡号", 1.3f), Column.left("负责人", 0.8f), Column.right("笔数", 0.6f),
                    Column.right("领用金额", 1.1f), Column.right("归还金额", 1.1f), Column.right("净支出", 1.1f),
                    Column.right("预算", 1.1f), Column.right("使用率", 0.8f)), 8);
            for (FundRow r : rows) {
                w.row(List.of(r.projectNo(), nz(r.projectName()), projectTypeName(r.projectType()), nz(r.fundCode()),
                        nz(r.ownerName()), String.valueOf(r.txnCount()), money(r.outAmount()), money(r.returnAmount()),
                        money(r.netAmount()), money(r.budgetAmount()), rate(r.budgetUsedRate())));
            }
            w.row(List.of("合计", "", "", "", "", String.valueOf(totalCnt), money(outTotal), money(retTotal), money(netTotal), "", ""), true);
            w.endTable();
            w.space(10);
            w.line("二、领用明细（归还以负数冲减）", 11);
            w.beginTable(List.of(Column.left("项目号", 1.1f), Column.left("时间", 1.2f), Column.left("单号", 1.5f),
                    Column.left("领用人", 0.8f), Column.left("材料", 2f), Column.center("类型", 0.5f),
                    Column.right("数量", 0.8f), Column.right("单价", 0.9f), Column.right("金额", 1f), Column.left("用途", 1.4f)), 8);
            int[] n = {0};
            BigDecimal[] sum = {BigDecimal.ZERO};
            query.streamFundDetails(q, l -> {
                sum[0] = sum[0].add(l.amount());
                if (n[0]++ < PDF_MAX_ROWS) {
                    unchecked(() -> w.row(List.of(nz(l.projectNo()), PdfSupport.dateTime(l.time()), nz(l.docNo()), nz(l.userName()),
                            nz(l.itemName()) + (l.spec() != null ? " " + l.spec() : ""), txnTypeName(l.txnType()),
                            qty(l.qty()) + nz(l.unit()), money(l.unitPrice()), money(l.amount()), nz(l.usage()))));
                }
            });
            w.row(List.of("合计（" + n[0] + " 笔）", "", "", "", "", "", "", "", money(sum[0]), ""), true);
            w.endTable();
            if (n[0] > PDF_MAX_ROWS) w.line("明细超过 " + PDF_MAX_ROWS + " 行, PDF 仅列出前 " + PDF_MAX_ROWS + " 行(合计为全量), 完整明细请导出 Excel。", 9);
        }, null);
    }

    private static Map<String, Object> detailRow(TxnLine l) {
        return TemplateExcelWriter.row(DETAIL_FIELDS, "projectNo", l.projectNo(), "fundCode", l.fundCode(),
                "time", PdfSupport.dateTime(l.time()), "docNo", l.docNo(), "userName", l.userName(),
                "itemCode", l.itemCode(), "itemName", l.itemName(), "spec", l.spec(), "unit", l.unit(),
                "txnTypeName", txnTypeName(l.txnType()), "qty", l.qty(), "unitPrice", l.unitPrice(),
                "amount", l.amount(), "usage", l.usage());
    }

    // ================================================================== 个人领用明细
    static final List<String> PERSONAL_FIELDS = List.of("time", "docNo", "txnTypeName", "itemCode", "itemName", "spec",
            "unit", "qty", "unitPrice", "amount", "projectNo", "usage", "returnedQty");

    public void personal(ReportQuery q, Format f, String operator, OutputStream out) {
        String title = "个人领用明细（" + query.userName(q.getUserId()) + "）";
        String sub = cond(q, operator);
        if (f == Format.XLSX) {
            try (InputStream tpl = templates.open("personal.xlsx");
                 TemplateExcelWriter w = new TemplateExcelWriter(tpl, out)) {
                w.fillValues(0, Map.of("title", title, "subtitle", sub));
                TemplateExcelWriter.Buffer buf = w.buffer(0);
                BigDecimal[] sum = {BigDecimal.ZERO};
                query.streamPersonal(q, l -> {
                    sum[0] = sum[0].add(l.amount());
                    buf.add(TemplateExcelWriter.row(PERSONAL_FIELDS, "time", PdfSupport.dateTime(l.time()), "docNo", l.docNo(),
                            "txnTypeName", txnTypeName(l.txnType()), "itemCode", l.itemCode(), "itemName", l.itemName(),
                            "spec", l.spec(), "unit", l.unit(), "qty", l.qty(), "unitPrice", l.unitPrice(),
                            "amount", l.amount(), "projectNo", l.projectNo(), "usage", l.usage(),
                            "returnedQty", "OUT".equals(l.txnType()) ? l.returnedQty() : null));
                });
                buf.flush();
                w.appendTotal(0, TemplateExcelWriter.row(PERSONAL_FIELDS, "time", "合计（" + buf.count() + " 笔，净额）", "amount", sum[0]));
            } catch (IOException e) {
                throw exportFailed(e);
            }
            return;
        }
        pdf(out, PdfTableWriter.A4_LANDSCAPE, title, sub, w -> {
            w.beginTable(List.of(Column.left("时间", 1.2f), Column.left("单号", 1.5f), Column.center("类型", 0.5f),
                    Column.left("材料", 2.2f), Column.right("数量", 0.9f), Column.right("单价", 0.9f), Column.right("金额", 1f),
                    Column.left("项目号", 1.1f), Column.left("用途", 1.6f), Column.right("已归还", 0.7f)), 8);
            int[] n = {0};
            BigDecimal[] sum = {BigDecimal.ZERO};
            query.streamPersonal(q, l -> {
                sum[0] = sum[0].add(l.amount());
                if (n[0]++ < PDF_MAX_ROWS) {
                    unchecked(() -> w.row(List.of(PdfSupport.dateTime(l.time()), nz(l.docNo()), txnTypeName(l.txnType()),
                            nz(l.itemName()) + (l.spec() != null ? " " + l.spec() : ""), qty(l.qty()) + nz(l.unit()),
                            money(l.unitPrice()), money(l.amount()), nz(l.projectNo()), nz(l.usage()),
                            "OUT".equals(l.txnType()) ? qty(l.returnedQty()) : "")));
                }
            });
            w.row(List.of("合计（" + n[0] + " 笔，净额）", "", "", "", "", "", money(sum[0]), "", "", ""), true);
            w.endTable();
        }, null);
    }

    // ================================================================== 库存台账
    static final List<String> INVENTORY_FIELDS = List.of("categoryName", "itemCode", "itemName", "spec", "unit", "batchCode",
            "location", "expireDate", "quantity", "unitPrice", "amount", "totalStock", "safeStock", "flag");

    public void inventory(Long categoryId, Format f, String operator, OutputStream out) {
        String catName = query.categoryName(categoryId);
        String title = "库存台账" + (catName != null ? "（" + catName + "）" : "");
        String sub = "导出时间：" + PdfSupport.nowText() + "    导出人：" + nz(operator);
        if (f == Format.XLSX) {
            try (InputStream tpl = templates.open("inventory.xlsx");
                 TemplateExcelWriter w = new TemplateExcelWriter(tpl, out)) {
                w.fillValues(0, Map.of("title", title, "subtitle", sub));
                TemplateExcelWriter.Buffer buf = w.buffer(0);
                BigDecimal[] sum = {BigDecimal.ZERO};
                query.streamInventory(categoryId, l -> {
                    sum[0] = sum[0].add(l.amount());
                    buf.add(TemplateExcelWriter.row(INVENTORY_FIELDS, "categoryName", l.categoryName(), "itemCode", l.itemCode(),
                            "itemName", l.itemName(), "spec", l.spec(), "unit", l.unit(), "batchCode", l.batchCode(),
                            "location", l.location(), "expireDate", PdfSupport.date(l.expireDate()), "quantity", l.quantity(),
                            "unitPrice", l.unitPrice(), "amount", l.amount(), "totalStock", l.totalStock(),
                            "safeStock", l.safeStock(), "flag", l.flag()));
                });
                buf.flush();
                w.appendTotal(0, TemplateExcelWriter.row(INVENTORY_FIELDS, "categoryName", "合计（" + buf.count() + " 行）", "amount", sum[0]));
            } catch (IOException e) {
                throw exportFailed(e);
            }
            return;
        }
        pdf(out, PdfTableWriter.A4_LANDSCAPE, title, sub, w -> {
            w.beginTable(List.of(Column.left("类目", 1.3f), Column.left("物料编码", 1f), Column.left("材料名称", 1.8f),
                    Column.left("规格", 1.2f), Column.left("批次号", 1.3f), Column.left("货位", 0.8f), Column.center("有效期", 0.9f),
                    Column.right("批次数量", 0.8f), Column.right("单价", 0.8f), Column.right("金额", 1f),
                    Column.right("总库存", 0.8f), Column.right("安全库存", 0.8f), Column.center("状态", 0.9f)), 7.5f);
            int[] n = {0};
            BigDecimal[] sum = {BigDecimal.ZERO};
            query.streamInventory(categoryId, l -> {
                sum[0] = sum[0].add(l.amount());
                if (n[0]++ < PDF_MAX_ROWS) {
                    unchecked(() -> w.row(List.of(nz(l.categoryName()), nz(l.itemCode()), nz(l.itemName()), nz(l.spec()),
                            nz(l.batchCode()), nz(l.location()), PdfSupport.date(l.expireDate()), qty(l.quantity()) + nz(l.unit()),
                            money(l.unitPrice()), money(l.amount()), qty(l.totalStock()), qty(l.safeStock()), l.flag())));
                }
            });
            w.row(List.of("合计（" + n[0] + " 行）", "", "", "", "", "", "", "", "", money(sum[0]), "", "", ""), true);
            w.endTable();
        }, null);
    }

    // ================================================================== 工具
    @FunctionalInterface
    interface PdfBody {
        void write(PdfTableWriter w) throws IOException;
    }

    @FunctionalInterface
    interface IoRunnable {
        void run() throws IOException;
    }

    static void unchecked(IoRunnable r) {
        try {
            r.run();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 生成 PDF: 使用临时文件缓存(大报表不占堆内存)。totalRow 非空时追加高亮合计行并结束表格。 */
    private void pdf(OutputStream out, org.apache.pdfbox.pdmodel.common.PDRectangle size, String title, String sub,
                     PdfBody body, List<String> totalRow) {
        try (PDDocument doc = new PDDocument(IOUtils.createTempFileOnlyStreamCache())) {
            PdfTableWriter w = new PdfTableWriter(doc, fonts, size, title);
            w.title(title, 16);
            w.line(sub, 9);
            w.space(4);
            body.write(w);
            if (totalRow != null) {
                w.row(totalRow, true);
                w.endTable();
            }
            w.finish("材智通智慧材料库 · " + title + " · 导出时间 " + PdfSupport.nowText());
            fonts.save(doc, out);
        } catch (IOException | UncheckedIOException e) {
            throw exportFailed(e);
        }
    }

    private static BizException exportFailed(Exception e) {
        log.error("报表导出失败", e);
        return new BizException(ErrorCode.EXPORT_FAILED, "导出失败: " + e.getMessage());
    }

    private String cond(ReportQuery q, String operator) {
        Map<String, String> m = new LinkedHashMap<>();
        if (q.getSemesterCode() != null) m.put("学期", q.getSemesterCode());
        if (q.getCourseCode() != null) m.put("课程", q.getCourseCode());
        if (q.getProjectNo() != null) m.put("项目号", q.getProjectNo());
        if (q.getCategoryId() != null) m.put("类目", query.categoryName(q.getCategoryId()));
        if (q.getFrom() != null || q.getTo() != null) {
            m.put("日期", (q.getFrom() == null ? "" : PdfSupport.date(q.getFrom())) + " ~ " + (q.getTo() == null ? "" : PdfSupport.date(q.getTo())));
        }
        StringBuilder sb = new StringBuilder();
        m.forEach((k, v) -> sb.append(k).append("：").append(v).append("    "));
        sb.append("导出时间：").append(PdfSupport.nowText()).append("    导出人：").append(nz(operator));
        return sb.toString();
    }

    static String projectTypeName(String t) {
        if (t == null) return "";
        return switch (t) {
            case "TEACHING" -> "教学";
            case "RESEARCH" -> "科研";
            default -> "其他";
        };
    }

    static String txnTypeName(String t) {
        return switch (t) {
            case "OUT" -> "领用";
            case "RETURN" -> "归还";
            case "SCRAP" -> "报废";
            case "IN" -> "入库";
            case "ADJUST" -> "调整";
            default -> t;
        };
    }

    static String rate(BigDecimal r) {
        if (r == null) return "";
        return r.movePointRight(2).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() + "%";
    }
}
