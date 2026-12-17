package com.caizhitong.module.report.pdf;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** PDF/Excel 输出用的格式化小工具。 */
public final class PdfSupport {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    public static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    public static final DateTimeFormatter D = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private PdfSupport() {
    }

    /** 金额: 两位小数、千分位。 */
    public static String money(BigDecimal v) {
        if (v == null) return "";
        return String.format("%,.2f", v.setScale(2, RoundingMode.HALF_UP));
    }

    /** 数量: 去掉多余的 0。 */
    public static String qty(BigDecimal v) {
        if (v == null) return "";
        BigDecimal s = v.stripTrailingZeros();
        return (s.scale() < 0 ? s.setScale(0) : s).toPlainString();
    }

    public static String date(LocalDate d) {
        return d == null ? "" : d.format(D);
    }

    public static String dateTime(OffsetDateTime t) {
        return t == null ? "" : t.atZoneSameInstant(ZONE).format(DT);
    }

    public static String nowText() {
        return OffsetDateTime.now(ZONE).format(DT);
    }

    public static String nz(String s) {
        return s == null ? "" : s;
    }

    private static final String[] DIGITS = {"零", "壹", "贰", "叁", "肆", "伍", "陆", "柒", "捌", "玖"};
    private static final String[] UNITS = {"", "拾", "佰", "仟"};
    private static final String[] SECTIONS = {"", "万", "亿", "万亿"};

    /** 人民币金额大写(财务单据用), 例如 1234.50 → 壹仟贰佰叁拾肆元伍角。 */
    public static String rmbUpper(BigDecimal amount) {
        if (amount == null) return "";
        BigDecimal v = amount.setScale(2, RoundingMode.HALF_UP);
        boolean neg = v.signum() < 0;
        v = v.abs();
        long yuan = v.longValue();
        int cents = v.subtract(BigDecimal.valueOf(yuan)).movePointRight(2).intValue();
        StringBuilder sb = new StringBuilder();
        if (yuan == 0) {
            sb.append("零");
        } else {
            int sec = 0;
            boolean needZero = false;
            StringBuilder out = new StringBuilder();
            while (yuan > 0) {
                int part = (int) (yuan % 10000);
                if (part != 0) {
                    String ps = section(part);
                    if (needZero) out.insert(0, "零");
                    out.insert(0, ps + SECTIONS[sec]);
                    needZero = part < 1000;
                } else if (out.length() > 0) {
                    needZero = true;
                }
                yuan /= 10000;
                sec++;
            }
            String r = out.toString();
            if (r.startsWith("零")) r = r.substring(1);
            sb.append(r);
        }
        sb.append("元");
        int jiao = cents / 10, fen = cents % 10;
        if (jiao == 0 && fen == 0) {
            sb.append("整");
        } else {
            if (jiao > 0) sb.append(DIGITS[jiao]).append("角");
            else sb.append("零");
            if (fen > 0) sb.append(DIGITS[fen]).append("分");
        }
        return (neg ? "负" : "") + sb;
    }

    private static String section(int n) {
        StringBuilder sb = new StringBuilder();
        boolean zero = false;
        for (int i = 3; i >= 0; i--) {
            int d = (n / (int) Math.pow(10, i)) % 10;
            if (d == 0) {
                if (sb.length() > 0) zero = true;
            } else {
                if (zero) sb.append("零");
                zero = false;
                sb.append(DIGITS[d]).append(UNITS[i]);
            }
        }
        return sb.toString();
    }
}
