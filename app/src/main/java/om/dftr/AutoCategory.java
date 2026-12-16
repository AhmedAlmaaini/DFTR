package om.dftr;

import java.time.Instant;
import java.util.Locale;

/** Decides category, kind and review status for a parsed alert. Same rules run in the CSV check. */
public final class AutoCategory {
    private AutoCategory() {}

    public static final class Result {
        public String categoryId = "misc";
        public String kind;
        public String status = "POSTED";
        public boolean skip;
    }

    public static Result resolve(String kind, String merchant, String sender, long atMillis,
                                 long amountMinor, String currency) {
        Result r = new Result();
        String m = merchant == null ? "" : merchant.trim();
        String low = m.toLowerCase(Locale.ROOT);
        boolean income = "INCOME".equals(kind);

        if (MerchantMap.normalize(m).contains("visa provisioning")) {
            r.skip = true;
            return r;
        }
        if ("TRANSFER".equals(kind)) {
            r.kind = "TRANSFER";
            r.categoryId = "transfers";
            return r;
        }
        if (income && isMonthlySalary(sender, atMillis, amountMinor, currency)) {
            return pending(r, "salary");
        }
        if (income && low.contains("central bank")) {
            return pending(r, "salary");
        }

        String cat = MerchantMap.guess(m);
        if (cat != null && (!income || Cats.isIncome(cat) || Cats.isTransfer(cat))) {
            if (Cats.isTransfer(cat)) r.kind = "TRANSFER";
            r.categoryId = cat;
            if ("mobile_transfer".equals(cat)) r.status = "PENDING";
            return r;
        }
        if (income) {
            r.categoryId = "other_income";
            return r;
        }
        if (low.contains("central bank")) {
            r.categoryId = "bank_fees";
            return r;
        }
        if (m.isEmpty()) {
            return pending(r, "mobile_transfer");
        }
        return pending(r, "misc");
    }

    private static Result pending(Result r, String categoryId) {
        r.categoryId = categoryId;
        r.status = "PENDING";
        return r;
    }

    /** A credit from the main bank in the salary window with a typical salary amount, suggested as Salary for review. */
    private static boolean isMonthlySalary(String sender, long atMillis, long amountMinor, String currency) {
        if (sender == null || !sender.toLowerCase(Locale.ROOT).contains("dhofar")) return false;
        if (!"OMR".equals(currency) || amountMinor < 500_000 || amountMinor > 1_000_000) return false;
        int day = Instant.ofEpochMilli(atMillis).atZone(Dates.zone()).getDayOfMonth();
        return day >= 20 && day <= 24;
    }
}
