package com.caizhitong.module.catalog.service;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.write.style.column.SimpleColumnWidthStyleStrategy;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.domain.vo.ImportResult;
import com.caizhitong.module.catalog.dto.CategoryDtos.CategoryNode;
import com.caizhitong.module.catalog.mapper.ItemQueryMapper;
import com.caizhitong.module.system.support.ExcelSheet;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 材料 Excel 导入与模板。
 * 列: 类目(编码或名称路径 "化学试剂/有机溶剂"), 名称, 品牌, 型号, 规格, 单位, 单价, 安全库存, 货位 (+ 可选 物料编码)。
 * 逐行校验, 错误行跳过并报告行号; 合法行一次性批量写入, 物料编码为空的行一次 SQL 预留连续编码。
 */
@Service
@RequiredArgsConstructor
public class ItemImportService {
    static final List<String> TEMPLATE_HEADERS = List.of(
            "类目编码或类目名称路径", "名称", "品牌", "型号", "规格", "单位", "单价", "安全库存", "货位", "物料编码(可空)");

    private final CategoryService categoryService;
    private final ItemQueryMapper itemQueryMapper;
    private final JdbcTemplate jdbc;

    /** 生成导入模板(含一行示例)。 */
    public byte[] template() {
        List<List<String>> head = TEMPLATE_HEADERS.stream().map(List::of).toList();
        List<List<Object>> sample = List.of(List.of(
                "化学试剂/有机溶剂", "无水乙醇", "国药", "AR500ml", "500ml/瓶, 分析纯", "瓶", "25.50", "10", "A-01-02", ""));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        EasyExcel.write(out).head(head).registerWriteHandler(new SimpleColumnWidthStyleStrategy(20))
                .sheet("材料导入").doWrite(sample);
        return out.toByteArray();
    }

    private record Parsed(int rowNum, Long categoryId, String code, String name, String brand, String model,
                          String spec, String unit, BigDecimal unitPrice, BigDecimal safeStock, String location) {
    }

    @Transactional
    public ImportResult importExcel(MultipartFile file) {
        ExcelSheet sheet = ExcelSheet.read(file);
        if (sheet.rows().isEmpty()) throw new BizException(ErrorCode.IMPORT_FAILED, "文件中没有数据行");
        int cCat = sheet.column(0, TEMPLATE_HEADERS.get(0), "类目", "类目编码", "类目名称路径", "类目路径");
        int cName = sheet.column(1, "名称", "材料名称");
        int cBrand = sheet.column(2, "品牌");
        int cModel = sheet.column(3, "型号");
        int cSpec = sheet.column(4, "规格");
        int cUnit = sheet.column(5, "单位");
        int cPrice = sheet.column(6, "单价");
        int cSafe = sheet.column(7, "安全库存");
        int cLoc = sheet.column(8, "货位");
        int cCode = sheet.column(9, TEMPLATE_HEADERS.get(9), "物料编码", "编码");

        // 类目索引: 编码 -> 节点, 名称路径 -> 节点(来自缓存快照, 不额外查库)
        Map<String, CategoryNode> byCode = new HashMap<>();
        Map<String, CategoryNode> byPath = new HashMap<>();
        for (CategoryNode n : categoryService.snapshot().byId().values()) {
            if (n.getCode() != null) byCode.put(n.getCode(), n);
            byPath.put(n.getFullName(), n);
        }
        // 已存在的编码: 一次查询
        Set<String> codes = new HashSet<>();
        sheet.rows().forEach(r -> {
            String c = r.get(cCode);
            if (c != null) codes.add(c);
        });
        Set<String> existing = new HashSet<>();
        if (!codes.isEmpty()) {
            existing.addAll(jdbc.queryForList("SELECT code FROM material_item WHERE deleted = 0 AND code = ANY(?)",
                    String.class, (Object) codes.toArray(String[]::new)));
        }

        List<ImportResult.RowError> errors = new ArrayList<>();
        List<Parsed> ok = new ArrayList<>();
        Map<String, Integer> seenCodes = new HashMap<>();
        for (ExcelSheet.Row r : sheet.rows()) {
            List<String> msgs = new ArrayList<>();
            String catText = r.get(cCat);
            CategoryNode cat = null;
            if (catText == null) {
                msgs.add("类目不能为空");
            } else {
                cat = byCode.get(catText);
                if (cat == null) cat = byPath.get(normalizePath(catText));
                if (cat == null) msgs.add("类目不存在: " + catText);
            }
            String name = r.get(cName);
            if (name == null) msgs.add("名称不能为空");
            else if (name.length() > 128) msgs.add("名称过长(最多 128 字)");
            String unit = r.get(cUnit);
            if (unit == null && cat != null && cat.getUnit() != null) unit = cat.getUnit();
            if (unit == null) msgs.add("单位不能为空");
            else if (unit.length() > 16) msgs.add("单位过长");
            BigDecimal price = decimal(r.get(cPrice), "单价", 2, msgs);
            if (price == null && r.get(cPrice) == null) price = BigDecimal.ZERO;
            BigDecimal safe = decimal(r.get(cSafe), "安全库存", 3, msgs);
            String code = r.get(cCode);
            if (code != null) {
                if (!code.matches("^[A-Za-z0-9_\\-.]{1,32}$")) msgs.add("物料编码格式错误: " + code);
                else if (existing.contains(code)) msgs.add("物料编码已存在: " + code);
                else if (seenCodes.containsKey(code)) msgs.add("物料编码与第 " + seenCodes.get(code) + " 行重复: " + code);
                else seenCodes.put(code, r.rowNum());
            }
            String brand = r.get(cBrand);
            String model = r.get(cModel);
            String spec = r.get(cSpec);
            String loc = r.get(cLoc);
            if (brand != null && brand.length() > 64) msgs.add("品牌过长");
            if (model != null && model.length() > 128) msgs.add("型号过长");
            if (spec != null && spec.length() > 256) msgs.add("规格过长");
            if (loc != null && loc.length() > 64) msgs.add("货位过长");
            if (!msgs.isEmpty()) {
                errors.add(new ImportResult.RowError(r.rowNum(), String.join("; ", msgs)));
                continue;
            }
            ok.add(new Parsed(r.rowNum(), cat.getId(), code, name, brand, model, spec, unit, price, safe, loc));
        }

        if (!ok.isEmpty()) {
            long needCodes = ok.stream().filter(p -> p.code() == null).count();
            long next = needCodes == 0 ? 0 : itemQueryMapper.reserveItemCodes((int) needCodes) - needCodes + 1;
            List<Object[]> args = new ArrayList<>(ok.size());
            for (Parsed p : ok) {
                String code = p.code() != null ? p.code() : "M" + String.format("%06d", next++);
                args.add(new Object[]{p.categoryId(), code, p.name(), p.brand(), p.model(), p.spec(), p.unit(),
                        p.unitPrice(), p.safeStock(), p.location()});
            }
            try {
                jdbc.batchUpdate("""
                        INSERT INTO material_item (category_id, code, name, brand, model, spec, unit, unit_price,
                                                   safe_stock, location)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, args);
            } catch (DuplicateKeyException e) {
                throw new BizException(ErrorCode.DUPLICATE, "物料编码冲突(可能与手工编码重复), 请检查后重新导入");
            }
            categoryService.evictCache();
        }
        return ImportResult.of(ok.size(), errors);
    }

    /** 规范化名称路径: 支持 "/" 或 ">" 分隔, 去掉首尾分隔符与两侧空白。 */
    static String normalizePath(String text) {
        String[] parts = text.replace('>', '/').replace('＞', '/').replace('／', '/').split("/");
        List<String> l = new ArrayList<>();
        for (String p : parts) {
            if (!p.isBlank()) l.add(p.trim());
        }
        return String.join("/", l);
    }

    private static BigDecimal decimal(String text, String label, int scale, List<String> msgs) {
        if (text == null) return null;
        try {
            BigDecimal v = new BigDecimal(text.replace(",", ""));
            if (v.signum() < 0) {
                msgs.add(label + "不能为负");
                return null;
            }
            if (v.stripTrailingZeros().scale() > scale) {
                msgs.add(label + "最多 " + scale + " 位小数");
                return null;
            }
            if (v.precision() - v.scale() > 11) {
                msgs.add(label + "数值过大");
                return null;
            }
            return v;
        } catch (NumberFormatException e) {
            msgs.add(label + "不是有效数字: " + text);
            return null;
        }
    }
}
