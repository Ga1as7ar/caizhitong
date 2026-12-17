package com.caizhitong.module.stock.support;

import com.caizhitong.common.config.JsonbTypeHandler;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.common.util.DocNoGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;

/** 库存模块无状态工具方法。 */
public final class StockSupport {
    private StockSupport() {
    }

    private static final Set<String> OUT_SOURCES = Set.of(StockConst.SOURCE_MANUAL, StockConst.SOURCE_SCAN);
    private static final Set<String> IN_SOURCES = Set.of(StockConst.SOURCE_MANUAL, StockConst.SOURCE_SCAN, StockConst.SOURCE_IMPORT);

    public static JsonNode attachments(List<Long> ids) {
        ArrayNode arr = JsonbTypeHandler.MAPPER.createArrayNode();
        if (ids != null) {
            ids.stream().filter(java.util.Objects::nonNull).distinct().forEach(arr::add);
        }
        return arr;
    }

    public static String outSource(String s) {
        return normalizeSource(s, OUT_SOURCES);
    }

    public static String inSource(String s) {
        return normalizeSource(s, IN_SOURCES);
    }

    private static String normalizeSource(String s, Set<String> allowed) {
        if (s == null || s.isBlank()) return StockConst.SOURCE_MANUAL;
        String v = s.trim().toUpperCase();
        if (!allowed.contains(v)) throw BizException.badRequest("source 取值非法: " + s);
        return v;
    }

    /** 数量最多 3 位小数(NUMERIC(14,3)), 超出直接拒绝, 避免数据库静默四舍五入导致对账差异。 */
    public static void checkQtyScale(BigDecimal qty) {
        if (qty == null || qty.signum() <= 0) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "数量必须大于 0");
        }
        if (qty.stripTrailingZeros().scale() > 3) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "数量最多 3 位小数");
        }
        if (qty.compareTo(new BigDecimal("99999999999")) > 0) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "数量过大");
        }
    }

    /** 实盘数: 允许 0, 最多 3 位小数。 */
    public static void checkQtyScaleAllowZero(BigDecimal qty) {
        if (qty == null || qty.signum() < 0) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "实盘数不能为负");
        }
        if (qty.stripTrailingZeros().scale() > 3) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "数量最多 3 位小数");
        }
    }

    public static void checkIdempotencyKey(String key) {
        if (key != null && key.length() > 64) {
            throw BizException.badRequest("Idempotency-Key 长度不能超过 64");
        }
    }

    /** 当月 1 日 00:00(Asia/Shanghai)。 */
    public static OffsetDateTime monthStart() {
        return LocalDate.now(DocNoGenerator.ZONE).withDayOfMonth(1).atStartOfDay(DocNoGenerator.ZONE).toOffsetDateTime();
    }

    /** 解析查询起始时间: yyyy-MM-dd 取当日 00:00, 否则按 ISO-8601 带时区。 */
    public static OffsetDateTime parseFrom(String s) {
        if (s == null || s.isBlank()) return null;
        return parse(s, false);
    }

    /** 解析查询结束时间(开区间): yyyy-MM-dd 取次日 00:00, 否则按 ISO-8601 带时区。 */
    public static OffsetDateTime parseTo(String s) {
        if (s == null || s.isBlank()) return null;
        return parse(s, true);
    }

    private static OffsetDateTime parse(String s, boolean endExclusive) {
        String v = s.trim();
        try {
            if (v.length() == 10) {
                LocalDate d = LocalDate.parse(v);
                return (endExclusive ? d.plusDays(1) : d).atStartOfDay(DocNoGenerator.ZONE).toOffsetDateTime();
            }
            return OffsetDateTime.parse(v);
        } catch (DateTimeParseException e) {
            throw BizException.badRequest("时间格式错误: " + s + " (应为 yyyy-MM-dd 或 ISO-8601)");
        }
    }

    public static String like(String keyword) {
        if (keyword == null || keyword.isBlank()) return null;
        String k = keyword.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + k + "%";
    }
}
