package om.dftr;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Budget-cycle date maths and short date formatting. */
public final class Dates {
    private Dates() {}

    public static ZoneId zone() {
        return ZoneId.systemDefault();
    }

    public static int clamp(int day, LocalDate month) {
        return Math.max(1, Math.min(day, month.lengthOfMonth()));
    }

    public static long startOfCycle(int startDay, long nowMillis) {
        LocalDate today = Instant.ofEpochMilli(nowMillis).atZone(zone()).toLocalDate();
        int d = clamp(startDay, today);
        if (today.getDayOfMonth() >= d) {
            return today.withDayOfMonth(d).atStartOfDay(zone()).toInstant().toEpochMilli();
        }
        LocalDate prev = today.minusMonths(1);
        return prev.withDayOfMonth(clamp(startDay, prev)).atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    public static long endOfCycle(int startDay, long nowMillis) {
        LocalDate start = Instant.ofEpochMilli(startOfCycle(startDay, nowMillis)).atZone(zone()).toLocalDate();
        LocalDate next = start.plusMonths(1);
        next = next.withDayOfMonth(clamp(startDay, next));
        return next.atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    public static long startOfMonth(long nowMillis) {
        LocalDate d = Instant.ofEpochMilli(nowMillis).atZone(zone()).toLocalDate().withDayOfMonth(1);
        return d.atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    public static long startOfMonth(int year, int month) {
        return YearMonth.of(year, month).atDay(1).atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    public static long shiftMonth(long millis, int months) {
        LocalDate d = Instant.ofEpochMilli(millis).atZone(zone()).toLocalDate().withDayOfMonth(1);
        return d.plusMonths(months).atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    public static long startOfDate(int year, int month, int day) {
        return LocalDate.of(year, month, day).atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    public static long startOfNextDate(int year, int month, int day) {
        return LocalDate.of(year, month, day).plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    public static String monthLabel(long millis, boolean arabic) {
        Locale l = arabic ? new Locale("ar", "OM") : Locale.ENGLISH;
        return DateTimeFormatter.ofPattern("LLLL yyyy", l)
                .format(Instant.ofEpochMilli(millis).atZone(zone()));
    }

    public static long startOfLastMonth(long nowMillis) {
        LocalDate d = Instant.ofEpochMilli(nowMillis).atZone(zone()).toLocalDate().minusMonths(1).withDayOfMonth(1);
        return d.atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    public static String dayMonth(long millis, boolean arabic) {
        Locale l = arabic ? new Locale("ar", "OM") : Locale.ENGLISH;
        return DateTimeFormatter.ofPattern("d MMM", l)
                .format(Instant.ofEpochMilli(millis).atZone(zone()));
    }

    public static String full(long millis, boolean arabic) {
        Locale l = arabic ? new Locale("ar", "OM") : Locale.ENGLISH;
        return DateTimeFormatter.ofPattern("d MMM yyyy", l)
                .format(Instant.ofEpochMilli(millis).atZone(zone()));
    }

    public static String range(long from, long to, boolean arabic) {
        return full(from, arabic) + " \u2013 " + full(Math.max(from, to - 1), arabic);
    }

    public static long atDate(int year, int month, int day) {
        return LocalDate.of(year, month, day).atTime(12, 0)
                .atZone(zone()).toInstant().toEpochMilli();
    }

    public static int year(long millis) {
        return Instant.ofEpochMilli(millis).atZone(zone()).getYear();
    }

    public static int month(long millis) {
        return Instant.ofEpochMilli(millis).atZone(zone()).getMonthValue();
    }

    public static int day(long millis) {
        return Instant.ofEpochMilli(millis).atZone(zone()).getDayOfMonth();
    }
}
