package com.caizhitong.module.report.excel;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.ExcelWriter;
import com.alibaba.excel.write.handler.CellWriteHandler;
import com.alibaba.excel.write.handler.context.CellWriteHandlerContext;
import com.alibaba.excel.write.metadata.WriteSheet;
import com.alibaba.excel.write.metadata.fill.FillConfig;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Workbook;

import java.io.Closeable;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 基于 EasyExcel 模板填充的流式写入器。
 * <ul>
 *   <li>{@link #fillValues} 填充单值占位 {title}/{subtitle};</li>
 *   <li>{@link #append} 分块追加列表行(EasyExcel 内部使用 SXSSF, 超出窗口的行落盘, 大数据量不会 OOM);</li>
 *   <li>{@link #appendTotal} 追加合计行(沿用模板样式并加粗、浅黄底色)。</li>
 * </ul>
 * 行数据使用 Map(键 = 模板中的 {.字段名}), 每个字段都必须出现在 Map 中(值可为 null), 否则占位符原样残留。
 */
public class TemplateExcelWriter implements Closeable {
    private final ExcelWriter writer;
    private final TotalRowStyleHandler totalHandler = new TotalRowStyleHandler();
    private final Map<Integer, WriteSheet> sheets = new HashMap<>();
    private final FillConfig fillConfig = FillConfig.builder().forceNewRow(false).build();

    public TemplateExcelWriter(InputStream template, OutputStream out) {
        this.writer = EasyExcel.write(out).withTemplate(template).autoCloseStream(false)
                .registerWriteHandler(totalHandler).build();
    }

    private WriteSheet sheet(int index) {
        return sheets.computeIfAbsent(index, i -> EasyExcel.writerSheet(i).build());
    }

    public void fillValues(int sheetIndex, Map<String, Object> values) {
        writer.fill(values, sheet(sheetIndex));
    }

    public void append(int sheetIndex, List<? extends Map<String, ?>> rows) {
        if (rows.isEmpty()) return;
        writer.fill(rows, fillConfig, sheet(sheetIndex));
    }

    public void appendTotal(int sheetIndex, Map<String, ?> row) {
        totalHandler.active = true;
        try {
            writer.fill(List.of(row), fillConfig, sheet(sheetIndex));
        } finally {
            totalHandler.active = false;
        }
    }

    /** 构造一行: 先放入模板所有字段(值 null), 再覆盖实际值, 保证占位符不残留。 */
    public static Map<String, Object> row(List<String> fields, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (String f : fields) m.put(f, null);
        for (int i = 0; i + 1 < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    /** 分块缓冲: 攒够 chunkSize 行再 fill, 减少 EasyExcel 调用次数。 */
    public class Buffer {
        private final int sheetIndex;
        private final int chunkSize;
        private final List<Map<String, Object>> buf = new ArrayList<>();
        private long count;

        public Buffer(int sheetIndex, int chunkSize) {
            this.sheetIndex = sheetIndex;
            this.chunkSize = chunkSize;
        }

        public void add(Map<String, Object> row) {
            buf.add(row);
            count++;
            if (buf.size() >= chunkSize) flush();
        }

        public void flush() {
            append(sheetIndex, new ArrayList<>(buf));
            buf.clear();
        }

        public long count() {
            return count;
        }
    }

    public Buffer buffer(int sheetIndex) {
        return new Buffer(sheetIndex, 1000);
    }

    @Override
    public void close() {
        writer.finish();
    }

    /** 合计行样式: 在 EasyExcel 套用模板样式之后(order 更大)替换为加粗 + 浅黄底的派生样式。 */
    static class TotalRowStyleHandler implements CellWriteHandler {
        volatile boolean active;
        private final Map<Short, CellStyle> cache = new HashMap<>();

        @Override
        public int order() {
            return 60000;
        }

        @Override
        public void afterCellDispose(CellWriteHandlerContext ctx) {
            if (!active || Boolean.TRUE.equals(ctx.getHead())) return;
            Cell cell = ctx.getCell();
            if (cell == null) return;
            Workbook wb = ctx.getWriteWorkbookHolder().getWorkbook();
            CellStyle origin = cell.getCellStyle();
            CellStyle st = cache.computeIfAbsent(origin.getIndex(), k -> {
                CellStyle s = wb.createCellStyle();
                s.cloneStyleFrom(origin);
                Font f = wb.createFont();
                Font of = wb.getFontAt(origin.getFontIndex());
                f.setFontName(of.getFontName());
                f.setFontHeightInPoints(of.getFontHeightInPoints());
                f.setBold(true);
                s.setFont(f);
                s.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
                s.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                return s;
            });
            cell.setCellStyle(st);
        }
    }
}
