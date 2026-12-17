package com.caizhitong.module.stock.inbound;

import com.alibaba.excel.EasyExcel;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.domain.entity.MaterialItem;
import com.caizhitong.domain.entity.Supplier;
import com.caizhitong.domain.vo.ImportResult;
import com.caizhitong.module.stock.dto.DocDetailVO;
import com.caizhitong.module.stock.dto.InboundReq;
import com.caizhitong.module.stock.support.StockConst;
import com.caizhitong.module.stock.support.StockRefMapper;
import com.caizhitong.security.LoginUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 入库 Excel 导入。列顺序: 物料编码, 数量, 单价, 生产日期, 有效期, 货位, 供应商名称。
 * 整单校验: 任一行有错则整体失败, 返回 5004 且 data 为 {@link ImportResult}(含行号明细, 行号即 Excel 行号)。
 */
@Service
@RequiredArgsConstructor
public class InboundImportService {
    public static final List<String> HEADERS = List.of("物料编码", "数量", "单价", "生产日期", "有效期", "货位", "供应商名称");
    private static final int MAX_ROWS = 2000;

    private final StockRefMapper refMapper;
    private final InboundService inboundService;

    public DocDetailVO importXlsx(MultipartFile file, LoginUser user) {
        if (file == null || file.isEmpty()) throw new BizException(ErrorCode.IMPORT_FAILED, "请上传 xlsx 文件");
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (!name.endsWith(".xlsx") && !name.endsWith(".xls")) {
            throw new BizException(ErrorCode.FILE_TYPE_NOT_ALLOWED, "仅支持 xlsx/xls 文件");
        }
        List<Map<Integer, String>> rows;
        try (InputStream in = file.getInputStream()) {
            rows = EasyExcel.read(in).sheet(0).headRowNumber(1).doReadSync();
        } catch (IOException | RuntimeException e) {
            throw new BizException(ErrorCode.IMPORT_FAILED, "文件解析失败, 请使用导入模板: " + e.getMessage());
        }
        return importRows(rows, user);
    }

    /** 解析后的行(第 0 行为表头之后的第一行, Excel 行号 = 下标 + 2)。 */
    DocDetailVO importRows(List<Map<Integer, String>> rows, LoginUser user) {
        List<ImportResult.RowError> errors = new ArrayList<>();
        List<Map<Integer, String>> data = new ArrayList<>();
        List<Integer> rowNos = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Map<Integer, String> r = rows.get(i);
            if (r == null || r.values().stream().allMatch(v -> v == null || v.isBlank())) continue;
            data.add(r);
            rowNos.add(i + 2);
        }
        if (data.isEmpty()) throw new BizException(ErrorCode.IMPORT_FAILED, "文件中没有数据行", ImportResult.of(0, errors));
        if (data.size() > MAX_ROWS) throw new BizException(ErrorCode.IMPORT_FAILED, "单次最多导入 " + MAX_ROWS + " 行");

        Set<String> codes = new HashSet<>();
        Set<String> supplierNames = new HashSet<>();
        for (Map<Integer, String> r : data) {
            String c = cell(r, 0);
            if (c != null) codes.add(c);
            String s = cell(r, 6);
            if (s != null) supplierNames.add(s);
        }
        Map<String, MaterialItem> itemsByCode = new HashMap<>();
        if (!codes.isEmpty()) refMapper.selectItemsByCodes(codes).forEach(it -> itemsByCode.put(it.getCode(), it));
        Map<String, Long> suppliers = new HashMap<>();
        if (!supplierNames.isEmpty()) {
            for (Supplier s : refMapper.selectSuppliersByNames(supplierNames)) suppliers.putIfAbsent(s.getName(), s.getId());
        }

        InboundReq req = new InboundReq();
        req.setSource(StockConst.SOURCE_IMPORT);
        req.setRemark("Excel 导入");
        for (int i = 0; i < data.size(); i++) {
            Map<Integer, String> r = data.get(i);
            int rowNo = rowNos.get(i);
            List<String> rowErrs = new ArrayList<>();
            InboundReq.Line l = new InboundReq.Line();
            String code = cell(r, 0);
            if (code == null) rowErrs.add("物料编码不能为空");
            else if (!itemsByCode.containsKey(code)) rowErrs.add("物料编码 " + code + " 不存在");
            else l.setItemId(itemsByCode.get(code).getId());
            l.setQty(decimal(cell(r, 1), "数量", true, rowErrs));
            l.setUnitPrice(decimal(cell(r, 2), "单价", false, rowErrs));
            l.setProductionDate(date(cell(r, 3), "生产日期", rowErrs));
            l.setExpireDate(date(cell(r, 4), "有效期", rowErrs));
            String loc = cell(r, 5);
            if (loc != null && loc.length() > 64) rowErrs.add("货位过长(≤64)");
            l.setLocation(loc);
            String sup = cell(r, 6);
            if (sup != null) {
                Long sid = suppliers.get(sup);
                if (sid == null) rowErrs.add("供应商 " + sup + " 不存在");
                l.setSupplierId(sid);
            }
            rowErrs.forEach(m -> errors.add(new ImportResult.RowError(rowNo, m)));
            req.getLines().add(l);
        }
        if (errors.isEmpty()) {
            // 业务规则校验(数量精度/日期先后等), 行号映射回 Excel 行号
            inboundService.validate(req, rowNos).forEach(e -> errors.add(new ImportResult.RowError(e.row(), e.message())));
        }
        if (!errors.isEmpty()) {
            long badRows = errors.stream().map(ImportResult.RowError::row).distinct().count();
            ImportResult result = new ImportResult(0, (int) badRows, errors);
            throw new BizException(ErrorCode.IMPORT_FAILED, "导入失败: " + badRows + " 行数据有误, 整单未入库", result);
        }
        return inboundService.inbound(req, user, StockConst.SOURCE_IMPORT);
    }

    /** 导入模板(表头 + 1 行示例)。 */
    public byte[] template() {
        List<List<String>> head = HEADERS.stream().map(List::of).toList();
        List<List<Object>> sample = List.of(List.of("M000001", 10, 12.5, "2026-01-01", "2027-12-31", "A-01-02", "示例供应商(可空)"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        EasyExcel.write(out).head(head).sheet("入库导入").doWrite(sample);
        return out.toByteArray();
    }

    private static String cell(Map<Integer, String> r, int i) {
        String v = r.get(i);
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static BigDecimal decimal(String v, String field, boolean required, List<String> errs) {
        if (v == null) {
            if (required) errs.add(field + "不能为空");
            return null;
        }
        try {
            return new BigDecimal(v.replace(",", ""));
        } catch (NumberFormatException e) {
            errs.add(field + "格式错误: " + v);
            return null;
        }
    }

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ofPattern("yyyy-M-d"), DateTimeFormatter.ofPattern("yyyy/M/d"),
            DateTimeFormatter.ofPattern("yyyy.M.d"), DateTimeFormatter.ofPattern("yyyyMMdd"));

    /** 兼容 yyyy-MM-dd / yyyy/M/d / yyyyMMdd / "yyyy-MM-dd HH:mm:ss"(日期单元格) / Excel 序列号。 */
    static LocalDate date(String v, String field, List<String> errs) {
        if (v == null) return null;
        String s = v.length() > 10 && v.charAt(10) == ' ' ? v.substring(0, 10) : v;
        for (DateTimeFormatter f : DATE_FORMATS) {
            try {
                return LocalDate.parse(s, f);
            } catch (DateTimeParseException ignored) {
                // 尝试下一种格式
            }
        }
        try {
            double serial = Double.parseDouble(s);
            if (serial > 20000 && serial < 80000) return LocalDate.of(1899, 12, 30).plusDays((long) serial);
        } catch (NumberFormatException ignored) {
            // 落到错误
        }
        errs.add(field + "格式错误: " + v + " (应为 yyyy-MM-dd)");
        return null;
    }
}
