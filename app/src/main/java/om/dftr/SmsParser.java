package om.dftr;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads amount, direction, merchant and card last-4 from a bank SMS (English or Arabic). Rules only. */
public final class SmsParser {
    private SmsParser() {}

    private static final Pattern AMOUNT_AFTER =
            Pattern.compile("(?i)(?:omr|r\\.?o\\.?|usd|aed|sar|qar|kwd|bhd|eur|gbp|inr|egp|jod|" +
                    "\u0631\u064A\u0627\u0644|\u062F\u0631\u0647\u0645|\u062F\u064A\u0646\u0627\u0631|\u062F\u0648\u0644\u0627\u0631|" +
                    "\\$|\u20AC|\u00A3)\\s*[:\\-]?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,3})?)");
    private static final Pattern AMOUNT_BEFORE =
            Pattern.compile("(?i)([0-9][0-9,]*(?:\\.[0-9]{1,3})?)\\s*(?:omr|r\\.?o\\.?|usd|aed|sar|" +
                    "qar|kwd|bhd|eur|gbp|inr|egp|jod|\u0631\u064A\u0627\u0644|\u062F\u0631\u0647\u0645|\u062F\u064A\u0646\u0627\u0631|\u062F\u0648\u0644\u0627\u0631)");
    private static final Pattern AMOUNT_LABEL =
            Pattern.compile("(?i)(?:amount|amt|\u0645\u0628\u0644\u063A)\\s*[:\\-]?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,3})?)");

    private static final Pattern AT = Pattern.compile(
            "\\bat\\s+([A-Za-z][A-Za-z0-9&'._\\-]*(?:\\s+[A-Za-z0-9&'._\\-]+){0,4})");
    private static final Pattern FOR = Pattern.compile(
            "\\bfor\\s+([A-Za-z][A-Za-z0-9&'._\\-]*(?:\\s+[A-Za-z0-9&'._\\-]+){0,4})");
    private static final Pattern FROM = Pattern.compile(
            "\\bfrom\\s+([A-Za-z][A-Za-z0-9&'._\\-]*(?:\\s+[A-Za-z0-9&'._\\-]+){0,4})");
    private static final Pattern TO = Pattern.compile(
            "\\bto\\s+([A-Za-z][A-Za-z0-9&'._\\-]*(?:\\s+[A-Za-z0-9&'._\\-]+){0,4})");
    private static final Pattern BY = Pattern.compile(
            "\\bby\\s+([A-Za-z][A-Za-z0-9&'._\\-]*(?:\\s+[A-Za-z0-9&'._\\-]+){0,4})");
    private static final Pattern AR_AT = Pattern.compile(
            "(?:\u0644\u062F\u0649|\u0641\u064A|\u0625\u0644\u0649|\u0645\u0646)\\s+([\\p{L}][\\p{L}&'._\\-]*(?:\\s+[\\p{L}][\\p{L}&'._\\-]*){0,3})");

    private static final Pattern LAST_MASK =
            Pattern.compile("(?:\\*+|\u2022+|x{2,}|X{2,})\\s*(\\d{3,4})");
    private static final Pattern LAST_END =
            Pattern.compile("(?i)(?:ending|ends|\u064A\u0646\u062A\u0647\u064A|\u0627\u0644\u0645\u0646\u062A\u0647\u064A\u0629|\u0645\u0646\u062A\u0647\u064A\u0629|\u0631\u0642\u0645)\\s*(?:with\\s*|\u0628\u0640?\\s*)?(\\d{3,4})");
    private static final Pattern LAST_CARD =
            Pattern.compile("(?i)(?:card|account|\u062D\u0633\u0627\u0628|\u0628\u0637\u0627\u0642\u0629|\u0628\u0637\u0627\u0642\u062A\u0643)[^0-9]{0,20}(\\d{3,4})");

    private static final Pattern CARD_CREDIT = Pattern.compile("credit[\\s-]*(card|limit)");
    private static final Pattern NOTICE = Pattern.compile("\\b(?:pin|limit|disabled|blocked)\\b");

    public static Model.Txn parse(String body, String sender, long receivedMillis) {
        if (body == null) return null;
        String text = Money.normalize(body);
        String low = text.toLowerCase(Locale.ROOT);

        if (low.contains("otp") || low.contains("one time password") || low.contains("\u0631\u0645\u0632"))
            return null;
        if (sender != null && sender.toUpperCase(Locale.ROOT).startsWith("AD-")) return null;
        if (low.contains("enter this code") || low.contains("to get authenticated")
                || low.contains("verification code") || low.contains("passcode")
                || low.contains("the code to use")) return null;
        if (low.contains("declined") || low.contains("failed") || low.contains("\u0645\u0631\u0641\u0648\u0636"))
            return null;

        BigDecimal amount = findAmount(text);
        if (amount == null || amount.signum() <= 0) return null;

        String currency = findCurrency(low);
        long minor = amount.movePointRight(Money.scale(currency))
                .setScale(0, RoundingMode.HALF_UP).longValue();
        if (minor <= 0) return null;

        String directionText = CARD_CREDIT.matcher(low).replaceAll("$1");
        int dir = direction(directionText);
        if (dir == 0 && NOTICE.matcher(low).find()) return null;
        String kind = kindFor(low, dir);
        String merchant = merchant(text);
        String last4 = last4(text);
        long at = receivedMillis > 0 ? receivedMillis : System.currentTimeMillis();
        AutoCategory.Result auto = AutoCategory.resolve(kind, merchant, sender, at, minor, currency);
        if (auto.skip) return null;
        if (auto.kind != null) kind = auto.kind;
        String cat = auto.categoryId;
        if ("INCOME".equals(kind) && has(low, "salary", "payroll", "راتب", "معاش")) cat = "salary";

        Model.Txn t = new Model.Txn();
        t.currency = currency;
        t.kind = kind;
        t.categoryId = cat;
        t.merchant = merchant;
        t.atMillis = at;
        t.smsBody = body;
        t.smsKey = sha256((sender == null ? "" : sender) + "|" + body);
        t.last4 = last4;

        if ("TRANSFER".equals(kind)) {
            t.amountMinor = dir > 0 ? minor : -minor;
        } else {
            t.amountMinor = minor;
        }

        t.status = dir == 0 ? "PENDING" : auto.status;

        return t;
    }

    private static BigDecimal findAmount(String text) {
        for (Pattern p : new Pattern[]{AMOUNT_AFTER, AMOUNT_BEFORE, AMOUNT_LABEL}) {
            Matcher m = p.matcher(text);
            while (m.find()) {
                try {
                    String raw = m.group(1).replace(",", "");
                    BigDecimal d = new BigDecimal(raw);
                    if (d.signum() > 0) return d;
                } catch (Exception ignored) {
                    // keep looking
                }
            }
        }
        return null;
    }

    private static String findCurrency(String low) {
        if (low.contains("usd") || low.contains("dollar") || low.contains("$") || low.contains("\u062F\u0648\u0644\u0627\u0631")) return "USD";
        if (low.contains("aed") || low.contains("\u062F\u0631\u0647\u0645")) return "AED";
        if (low.contains("sar")) return "SAR";
        if (low.contains("qar")) return "QAR";
        if (low.contains("kwd")) return "KWD";
        if (low.contains("bhd")) return "BHD";
        if (low.contains("eur") || low.contains("\u20AC")) return "EUR";
        if (low.contains("gbp") || low.contains("\u00A3")) return "GBP";
        if (low.contains("inr")) return "INR";
        if (low.contains("egp")) return "EGP";
        if (low.contains("jod")) return "JOD";
        return "OMR";
    }

    private static int direction(String low) {
        String[] out = {"debited", "debit", "purchase", "used", "withdrawn", "withdraw", "paid", "payment",
                "spent", "deducted", "\u062E\u0635\u0645", "\u0633\u062D\u0628", "\u062F\u0641\u0639", "\u0645\u0634\u062A\u0631\u064A\u0627\u062A", "\u0645\u062F\u064A\u0646"};
        String[] in = {"credited", "credit", "received", "deposited", "refund", "\u0625\u064A\u062F\u0627\u0639", "\u0623\u0636\u064A\u0641", "\u0627\u0633\u062A\u0644\u0645", "\u0631\u0627\u062A\u0628", "\u062F\u0627\u0626\u0646"};
        int oi = first(low, out);
        int ii = first(low, in);
        if (oi < 0 && ii < 0) return 0;
        if (oi < 0) return 1;
        if (ii < 0) return -1;
        return ii < oi ? 1 : -1;
    }

    private static int first(String s, String[] words) {
        int best = -1;
        for (String w : words) {
            int i = s.indexOf(w);
            if (i >= 0 && (best < 0 || i < best)) best = i;
        }
        return best;
    }

    private static String kindFor(String low, int dir) {
        boolean transfer = low.contains("transfer between") || low.contains("own transfer")
                || low.contains("between your accounts") || low.contains("\u062A\u062D\u0648\u064A\u0644 \u0628\u064A\u0646 \u062D\u0633\u0627\u0628\u0627\u062A\u0643")
                || low.contains("\u062A\u062D\u0648\u064A\u0644 \u062F\u0627\u062E\u0644\u064A")
                || low.contains("wallet top") || low.contains("top-up") || low.contains("top up")
                || low.contains("\u062A\u0639\u0628\u0626\u0629 \u0631\u0635\u064A\u062F");
        if (transfer) return "TRANSFER";
        if (dir > 0) return "INCOME";
        return "EXPENSE";
    }

    private static String merchant(String text) {
        Pattern[] patterns = {AT, FOR, FROM, TO, BY, AR_AT};
        for (Pattern p : patterns) {
            Matcher m = p.matcher(text);
            while (m.find()) {
                String candidate = cleanMerchant(m.group(1));
                if (validMerchant(candidate)) return candidate;
            }
        }
        return "";
    }

    private static String cleanMerchant(String s) {
        String m = s;
        m = m.replaceAll("(?i)\\s+on\\s+.*$", "");
        m = m.replaceAll("(?i)\\s+dated?\\s+.*$", "");
        m = m.replaceAll("(?i)\\s+at\\s+.*$", "");
        m = m.replaceAll("[0-9].*$", "");
        m = m.replaceAll("[*\u2022#]+.*$", "");
        m = m.replaceAll("[,.;:\\-]+$", "");
        m = m.replaceAll("\\s+", " ").trim();
        m = m.replaceAll("(?i)\\s+om(an)?$", "");
        return m.trim();
    }

    private static boolean validMerchant(String s) {
        if (s == null || s.length() < 2) return false;
        boolean letter = false;
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) letter = true;
        if (!letter) return false;
        String low = s.toLowerCase(Locale.ROOT);
        String[] stop = {"omr", "usd", "aed", "sar", "qar", "kwd", "bhd", "eur", "gbp", "inr",
                "egp", "jod", "card", "account", "your", "the", "bank", "transfer", "payment",
                "purchase", "cash", "atm", "mobile", "online", "cheque", "cdm", "salary", "refund",
                "riyal", "dirham", "dinar", "dollar", "with", "from", "this",
                "بطاقة", "بطاقتك",
                "حساب", "حسابك", "رصيد",
                "مبلغ", "عملية", "شراء",
                "دفعة", "تحويل", "رسوم",
                "قيمة", "من", "في", "لدى", "إلى"};
        for (String w : stop) {
            if (low.equals(w) || low.startsWith(w + " ")) return false;
        }
        return true;
    }

    private static String last4(String text) {
        for (Pattern p : new Pattern[]{LAST_MASK, LAST_END, LAST_CARD}) {
            Matcher m = p.matcher(text);
            if (m.find()) return m.group(1);
        }
        return "";
    }

    private static boolean has(String s, String... words) {
        for (String w : words) if (s.contains(w.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    public static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder(bytes.length * 2);
            for (byte x : bytes) b.append(String.format(Locale.ROOT, "%02x", x));
            return b.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
