package com.caizhitong.module.system.support;

/**
 * LIKE/ILIKE 模式构造: 对用户输入中的通配符 % _ 与转义符 \ 进行转义, 防止通配符注入导致全表模糊匹配。
 * PostgreSQL LIKE 默认转义字符为反斜杠。
 */
public final class SqlLike {
    private SqlLike() {
    }

    /** 转义 LIKE 特殊字符。 */
    public static String escape(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** 包含匹配 %kw%; 空白输入返回 null(表示不过滤)。 */
    public static String contains(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        return "%" + escape(keyword.trim()) + "%";
    }

    /** 前缀匹配 prefix%; 空白输入返回 null。 */
    public static String startsWith(String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            return null;
        }
        return escape(prefix) + "%";
    }
}
