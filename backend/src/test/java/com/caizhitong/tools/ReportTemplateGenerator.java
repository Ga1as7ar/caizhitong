package com.caizhitong.tools;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 报表 Excel 模板生成器(一次性工具, 生成结果已提交到 src/main/resources/templates/report/)。
 * <p>
 * 模板约定(EasyExcel 填充语法):
 * <ul>
 *   <li>第 1 行 {title} 标题(合并单元格), 第 2 行 {subtitle} 查询条件/导出信息;</li>
 *   <li>第 3 行表头(样式、列宽可由财务自由调整);</li>
 *   <li>第 4 行为列表占位 {.字段名}, 导出时逐行向下填充并沿用该行单元格样式(数字格式/边框);</li>
 *   <li>最后一行"合计"由程序作为列表最后一项写入并加粗高亮, 模板中无需单独放置。</li>
 * </ul>
 * 财务模板变更: 用 Excel 修改表头文字/顺序/样式后, 保持 {.字段名} 占位不变, 放到 czt.report.template-dir 下同名即可热替换。
 * <p>
 * 运行: {@code java -cp <test-classpath> com.caizhitong.tools.ReportTemplateGenerator src/main/resources/templates/report}
 */
public class ReportTemplateGenerator {

    enum K { TEXT, QTY, MONEY, RATE }

    record Col(String header, String field, int width, K kind) {
    }

    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args.length > 0 ? args[0] : "src/main/resources/templates/report");
        Files.createDirectories(dir);

        write(dir.resolve("semester-summary.xlsx"), List.of(new SheetDef("学期耗材汇总", List.of(
                new Col("类目", "categoryName", 16, K.TEXT),
                new Col("物料编码", "itemCode", 12, K.TEXT),
                new Col("材料名称", "itemName", 24, K.TEXT),
                new Col("规格", "spec", 16, K.TEXT),
                new Col("单位", "unit", 6, K.TEXT),
                new Col("领用数量", "outQty", 10, K.QTY),
                new Col("归还数量", "returnQty", 10, K.QTY),
                new Col("报废数量", "scrapQty", 10, K.QTY),
                new Col("净耗数量", "netQty", 10, K.QTY),
                new Col("领用金额(元)", "outAmount", 14, K.MONEY),
                new Col("归还金额(元)", "returnAmount", 14, K.MONEY),
                new Col("净耗金额(元)", "netAmount", 14, K.MONEY)))));

        write(dir.resolve("fund-mapping.xlsx"), List.of(
                new SheetDef("经费汇总", List.of(
                        new Col("项目号", "projectNo", 14, K.TEXT),
                        new Col("项目/课程名称", "projectName", 24, K.TEXT),
                        new Col("类型", "projectTypeName", 8, K.TEXT),
                        new Col("经费卡号", "fundCode", 16, K.TEXT),
                        new Col("负责人", "ownerName", 10, K.TEXT),
                        new Col("课程号", "courseCode", 10, K.TEXT),
                        new Col("笔数", "txnCount", 8, K.QTY),
                        new Col("领用金额(元)", "outAmount", 14, K.MONEY),
                        new Col("归还金额(元)", "returnAmount", 14, K.MONEY),
                        new Col("净支出(元)", "netAmount", 14, K.MONEY),
                        new Col("预算(元)", "budgetAmount", 14, K.MONEY),
                        new Col("预算使用率", "budgetUsedRate", 11, K.RATE))),
                new SheetDef("领用明细", List.of(
                        new Col("项目号", "projectNo", 14, K.TEXT),
                        new Col("经费卡号", "fundCode", 16, K.TEXT),
                        new Col("时间", "time", 17, K.TEXT),
                        new Col("单号", "docNo", 20, K.TEXT),
                        new Col("领用人", "userName", 10, K.TEXT),
                        new Col("物料编码", "itemCode", 12, K.TEXT),
                        new Col("材料名称", "itemName", 22, K.TEXT),
                        new Col("规格", "spec", 14, K.TEXT),
                        new Col("单位", "unit", 6, K.TEXT),
                        new Col("类型", "txnTypeName", 6, K.TEXT),
                        new Col("数量", "qty", 10, K.QTY),
                        new Col("单价(元)", "unitPrice", 11, K.MONEY),
                        new Col("金额(元)", "amount", 13, K.MONEY),
                        new Col("用途", "usage", 20, K.TEXT)))));

        write(dir.resolve("personal.xlsx"), List.of(new SheetDef("个人领用明细", List.of(
                new Col("时间", "time", 17, K.TEXT),
                new Col("单号", "docNo", 20, K.TEXT),
                new Col("类型", "txnTypeName", 6, K.TEXT),
                new Col("物料编码", "itemCode", 12, K.TEXT),
                new Col("材料名称", "itemName", 22, K.TEXT),
                new Col("规格", "spec", 14, K.TEXT),
                new Col("单位", "unit", 6, K.TEXT),
                new Col("数量", "qty", 10, K.QTY),
                new Col("单价(元)", "unitPrice", 11, K.MONEY),
                new Col("金额(元)", "amount", 13, K.MONEY),
                new Col("项目号", "projectNo", 14, K.TEXT),
                new Col("用途", "usage", 20, K.TEXT),
                new Col("已归还", "returnedQty", 9, K.QTY)))));

        write(dir.resolve("inventory.xlsx"), List.of(new SheetDef("库存台账", List.of(
                new Col("类目", "categoryName", 14, K.TEXT),
                new Col("物料编码", "itemCode", 12, K.TEXT),
                new Col("材料名称", "itemName", 22, K.TEXT),
                new Col("规格", "spec", 14, K.TEXT),
                new Col("单位", "unit", 6, K.TEXT),
                new Col("批次号", "batchCode", 16, K.TEXT),
                new Col("货位", "location", 10, K.TEXT),
                new Col("有效期", "expireDate", 11, K.TEXT),
                new Col("批次数量", "quantity", 10, K.QTY),
                new Col("单价(元)", "unitPrice", 11, K.MONEY),
                new Col("金额(元)", "amount", 13, K.MONEY),
                new Col("材料总库存", "totalStock", 10, K.QTY),
                new Col("安全库存", "safeStock", 9, K.QTY),
                new Col("状态", "flag", 10, K.TEXT)))));

        write(dir.resolve("purchase-plan.xlsx"), List.of(new SheetDef("采购计划", List.of(
                new Col("序号", "no", 6, K.QTY),
                new Col("物料编码", "itemCode", 12, K.TEXT),
                new Col("材料名称", "itemName", 24, K.TEXT),
                new Col("规格", "spec", 16, K.TEXT),
                new Col("单位", "unit", 6, K.TEXT),
                new Col("当前库存", "currentStock", 10, K.QTY),
                new Col("安全库存", "safeStock", 10, K.QTY),
                new Col("采购数量", "qty", 10, K.QTY),
                new Col("预估单价(元)", "estPrice", 13, K.MONEY),
                new Col("金额(元)", "amount", 14, K.MONEY),
                new Col("备注", "remark", 24, K.TEXT)))));
        System.out.println("模板已生成: " + dir.toAbsolutePath());
    }

    record SheetDef(String name, List<Col> cols) {
    }

    static void write(Path file, List<SheetDef> sheets) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            Font titleFont = wb.createFont();
            titleFont.setFontName("宋体");
            titleFont.setBold(true);
            titleFont.setFontHeightInPoints((short) 16);
            Font headFont = wb.createFont();
            headFont.setFontName("宋体");
            headFont.setBold(true);
            headFont.setFontHeightInPoints((short) 11);
            Font bodyFont = wb.createFont();
            bodyFont.setFontName("宋体");
            bodyFont.setFontHeightInPoints((short) 10);
            Font subFont = wb.createFont();
            subFont.setFontName("宋体");
            subFont.setFontHeightInPoints((short) 10);
            subFont.setColor(IndexedColors.GREY_50_PERCENT.getIndex());

            CellStyle title = wb.createCellStyle();
            title.setFont(titleFont);
            title.setAlignment(HorizontalAlignment.CENTER);
            title.setVerticalAlignment(VerticalAlignment.CENTER);
            CellStyle sub = wb.createCellStyle();
            sub.setFont(subFont);
            sub.setAlignment(HorizontalAlignment.LEFT);
            CellStyle head = wb.createCellStyle();
            head.setFont(headFont);
            head.setAlignment(HorizontalAlignment.CENTER);
            head.setVerticalAlignment(VerticalAlignment.CENTER);
            head.setFillForegroundColor(IndexedColors.PALE_BLUE.getIndex());
            head.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            head.setWrapText(true);
            border(head);

            for (SheetDef sd : sheets) {
                Sheet sh = wb.createSheet(sd.name());
                int n = sd.cols().size();
                Row r0 = sh.createRow(0);
                r0.setHeightInPoints(30);
                Cell c0 = r0.createCell(0);
                c0.setCellValue("{title}");
                c0.setCellStyle(title);
                sh.addMergedRegion(new CellRangeAddress(0, 0, 0, n - 1));
                Row r1 = sh.createRow(1);
                Cell c1 = r1.createCell(0);
                c1.setCellValue("{subtitle}");
                c1.setCellStyle(sub);
                sh.addMergedRegion(new CellRangeAddress(1, 1, 0, n - 1));
                Row r2 = sh.createRow(2);
                r2.setHeightInPoints(22);
                Row r3 = sh.createRow(3);
                for (int i = 0; i < n; i++) {
                    Col col = sd.cols().get(i);
                    sh.setColumnWidth(i, col.width() * 256 + 200);
                    Cell h = r2.createCell(i);
                    h.setCellValue(col.header());
                    h.setCellStyle(head);
                    Cell b = r3.createCell(i);
                    b.setCellValue("{." + col.field() + "}");
                    CellStyle bs = wb.createCellStyle();
                    bs.setFont(bodyFont);
                    border(bs);
                    switch (col.kind()) {
                        case MONEY -> {
                            bs.setDataFormat(wb.createDataFormat().getFormat("#,##0.00"));
                            bs.setAlignment(HorizontalAlignment.RIGHT);
                        }
                        case RATE -> {
                            bs.setDataFormat(wb.createDataFormat().getFormat("0.00%"));
                            bs.setAlignment(HorizontalAlignment.RIGHT);
                        }
                        case QTY -> bs.setAlignment(HorizontalAlignment.RIGHT);
                        default -> bs.setAlignment(HorizontalAlignment.LEFT);
                    }
                    b.setCellStyle(bs);
                }
                sh.createFreezePane(0, 3);
                sh.getPrintSetup().setLandscape(n > 8);
                sh.getPrintSetup().setPaperSize(org.apache.poi.ss.usermodel.PrintSetup.A4_PAPERSIZE);
                sh.setFitToPage(true);
                sh.getPrintSetup().setFitWidth((short) 1);
                sh.getPrintSetup().setFitHeight((short) 0);
                sh.setRepeatingRows(new CellRangeAddress(2, 2, 0, n - 1));
            }
            wb.write(out);
        }
    }

    private static void border(CellStyle s) {
        s.setBorderTop(BorderStyle.THIN);
        s.setBorderBottom(BorderStyle.THIN);
        s.setBorderLeft(BorderStyle.THIN);
        s.setBorderRight(BorderStyle.THIN);
    }
}
