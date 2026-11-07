package com.timeplanner.plan.chat;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 日期确定性解析器（《B1 方案》§2.2 —— DEADLINE 阶段唯一真相源，LLM 完全退出）
 *
 * 规则（按序尝试，首个命中）：
 * 1. 绝对日期：yyyy-MM-dd / yyyy/M/d / yyyy年M月d日 / yyyy.M.d
 * 2. 明年 M 月 / M 月底   → 该月最后一日
 * 3. yyyy 年 M 月          → 该月最后一日
 * 4. 明年年底 / 明年年末   → 次年 12-31
 * 5. 年底 / 年末           → 当年 12-31（已过则判为无效，要求重填）
 * 6. M 月（无年份）        → 本月最后一日；已过则顺延到明年同月
 *
 * 不支持：下个月 / 半年后 / 尽快 / 年初 —— 返回 null，由模板要求具体日期。
 * 基准日期固定 Asia/Shanghai；"必须晚于今天"在解析时刻判定，generate 前再复验一次。
 */
public final class ChatDateParser {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private static final Pattern ABSOLUTE =
            Pattern.compile("(\\d{4})\\s*[-/.年]\\s*(\\d{1,2})\\s*[-/.月]\\s*(\\d{1,2})\\s*日?");
    private static final Pattern NEXT_YEAR_MONTH = Pattern.compile("明年\\s*(\\d{1,2})\\s*月");
    private static final Pattern YEAR_MONTH = Pattern.compile("(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月");
    private static final Pattern MONTH_END = Pattern.compile("(\\d{1,2})\\s*月\\s*(?:底|末)");
    private static final Pattern MONTH_ONLY = Pattern.compile("(\\d{1,2})\\s*月");

    private static final DateTimeFormatter CN = DateTimeFormatter.ofPattern("yyyy年M月d日");

    private ChatDateParser() {
    }

    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    /** 解析并校验必须晚于今天；不可解析 / 已过期一律 null */
    public static LocalDate parseFuture(String text, LocalDate base) {
        LocalDate d = parse(text, base);
        if (d == null || base == null || !d.isAfter(base)) {
            return null;
        }
        return d;
    }

    /** 纯解析（不判未来），供单测覆盖语义 */
    public static LocalDate parse(String text, LocalDate base) {
        if (text == null || base == null) {
            return null;
        }
        String t = text.trim();
        if (t.isEmpty()) {
            return null;
        }

        Matcher m = ABSOLUTE.matcher(t);
        if (m.find()) {
            return of(m.group(1), m.group(2), m.group(3));
        }

        m = NEXT_YEAR_MONTH.matcher(t);
        if (m.find()) {
            return endOfMonth(base.getYear() + 1, Integer.parseInt(m.group(1)));
        }

        m = YEAR_MONTH.matcher(t);
        if (m.find()) {
            return endOfMonth(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
        }

        if (t.contains("明年年底") || t.contains("明年年末")) {
            return endOfMonth(base.getYear() + 1, 12);
        }

        if (t.contains("年底") || t.contains("年末")) {
            return LocalDate.of(base.getYear(), 12, 31);
        }

        m = MONTH_END.matcher(t);
        if (m.find()) {
            return nearestFutureMonthEnd(base, Integer.parseInt(m.group(1)));
        }

        m = MONTH_ONLY.matcher(t);
        if (m.find()) {
            return nearestFutureMonthEnd(base, Integer.parseInt(m.group(1)));
        }

        return null;
    }

    /** 无年份的月份：本年该月最后一日，已过则顺延明年同月（避免一开口就填到过去） */
    private static LocalDate nearestFutureMonthEnd(LocalDate base, int month) {
        LocalDate thisYear = endOfMonth(base.getYear(), month);
        if (thisYear == null) {
            return null;
        }
        return thisYear.isAfter(base) ? thisYear : endOfMonth(base.getYear() + 1, month);
    }

    private static LocalDate endOfMonth(int year, int month) {
        if (month < 1 || month > 12 || year < 1970) {
            return null;
        }
        return LocalDate.of(year, month, 1).withDayOfMonth(LocalDate.of(year, month, 1).lengthOfMonth());
    }

    private static LocalDate of(String y, String m, String d) {
        try {
            int year = Integer.parseInt(y);
            int month = Integer.parseInt(m);
            int day = Integer.parseInt(d);
            if (month < 1 || month > 12 || day < 1) {
                return null;
            }
            return LocalDate.of(year, month, day);
        } catch (Exception e) {
            return null;
        }
    }

    public static String formatCn(LocalDate date) {
        return date == null ? "" : date.format(CN);
    }
}
