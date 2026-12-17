package com.caizhitong.module.system.support;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.context.AnalysisContext;
import com.alibaba.excel.exception.ExcelAnalysisStopException;
import com.alibaba.excel.metadata.data.ReadCellData;
import com.alibaba.excel.read.listener.ReadListener;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 导入用 Excel 读取结果: 读取第一个 sheet, 第 1 行为表头, 其余为数据行(空行自动跳过)。
 * 列定位优先按表头名称(支持别名), 找不到时回退到模板默认位置, 兼容用户调整列顺序。
 *
 * @param headers 表头名称(去空白) -> 列下标
 * @param rows    数据行, rowNum 为 Excel 中的行号(从 1 开始, 表头为第 1 行), 便于错误定位
 */
public record ExcelSheet(Map<String, Integer> headers, List<Row> rows) {

    /** 单次导入最大数据行数, 防止超大文件拖垮内存/数据库。 */
    public static final int MAX_ROWS = 5000;

    public record Row(int rowNum, Map<Integer, String> cells) {
        /** 取单元格文本(已 trim), 空串返回 null。 */
        public String get(int col) {
            if (col < 0) return null;
            String v = cells.get(col);
            if (v == null) return null;
            v = v.trim();
            return v.isEmpty() ? null : v;
        }

        public boolean isBlank() {
            return cells.values().stream().allMatch(v -> v == null || v.isBlank());
        }
    }

    /** 按表头别名定位列, 找不到则返回默认列下标。 */
    public int column(int defaultIndex, String... names) {
        for (String n : names) {
            Integer idx = headers.get(normalize(n));
            if (idx != null) return idx;
        }
        return defaultIndex;
    }

    private static String normalize(String h) {
        return h == null ? "" : h.replaceAll("\\s+", "").replace("*", "").toLowerCase(Locale.ROOT);
    }

    /** 读取上传的 xlsx/xls 文件。文件为空、格式错误或超出行数上限时抛 5004。 */
    public static ExcelSheet read(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.IMPORT_FAILED, "请上传 Excel 文件");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!name.isEmpty() && !name.endsWith(".xlsx") && !name.endsWith(".xls")) {
            throw new BizException(ErrorCode.IMPORT_FAILED, "仅支持 .xlsx / .xls 文件");
        }
        try (InputStream in = file.getInputStream()) {
            return read(in);
        } catch (IOException e) {
            throw new BizException(ErrorCode.IMPORT_FAILED, "读取文件失败");
        }
    }

    public static ExcelSheet read(InputStream in) {
        Map<String, Integer> headers = new HashMap<>();
        List<Row> rows = new ArrayList<>();
        boolean[] tooMany = {false};
        try {
            EasyExcel.read(in, new ReadListener<Map<Integer, String>>() {
                @Override
                public void invokeHead(Map<Integer, ReadCellData<?>> headMap, AnalysisContext context) {
                    headMap.forEach((idx, cell) -> {
                        String v = cell == null ? null : cell.getStringValue();
                        if (v != null && !v.isBlank()) headers.putIfAbsent(normalize(v), idx);
                    });
                }

                @Override
                public void invoke(Map<Integer, String> data, AnalysisContext context) {
                    Row r = new Row(context.readRowHolder().getRowIndex() + 1, new HashMap<>(data));
                    if (r.isBlank()) return;
                    if (rows.size() >= MAX_ROWS) {
                        tooMany[0] = true;
                        throw new ExcelAnalysisStopException();
                    }
                    rows.add(r);
                }

                @Override
                public void doAfterAllAnalysed(AnalysisContext context) {
                }
            }).sheet(0).headRowNumber(1).doRead();
        } catch (ExcelAnalysisStopException ignored) {
            // 由行数上限触发, 下面统一处理
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(ErrorCode.IMPORT_FAILED, "Excel 解析失败, 请使用下载的模板");
        }
        if (tooMany[0]) {
            throw new BizException(ErrorCode.IMPORT_FAILED, "单次最多导入 " + MAX_ROWS + " 行");
        }
        return new ExcelSheet(headers, rows);
    }
}
