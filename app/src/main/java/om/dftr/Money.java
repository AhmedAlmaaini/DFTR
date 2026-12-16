package om.dftr;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Map;

/** Integer minor-unit money. No floating point is used for stored values. */
public final class Money {
    private Money() {}

    private static final String[] CODES = {
            "OMR", "USD", "AED", "SAR", "QAR", "KWD", "BHD", "EUR", "GBP", "INR", "EGP", "JOD"
    };
    private static final Map<String, Integer> SCALE = new HashMap<>();

    static {
        for (String c : CODES) SCALE.put(c, 2);
        SCALE.put("OMR", 3);
        SCALE.put("KWD", 3);
        SCALE.put("BHD", 3);
        SCALE.put("JOD", 3);
    }

    public static String[] currencies() {
        return CODES.clone();
    }

    public static int scale(String currency) {
        Integer s = SCALE.get(currency == null ? "OMR" : currency.toUpperCase());
        return s == null ? 2 : s;
    }

    /** Converts major units typed as text into minor units, or -1 when invalid. */
    public static long parse(String text, String currency) {
        if (text == null) return -1;
        String t = normalize(text).trim().replace(",", "").replace("\u066C", "").replace(" ", "");
        if (t.isEmpty() || t.equals(".")) return -1;
        try {
            BigDecimal d = new BigDecimal(t);
            if (d.signum() < 0) return -1;
            return d.movePointRight(scale(currency)).setScale(0, RoundingMode.HALF_UP).longValueExact();
        } catch (Exception e) {
            return -1;
        }
    }

    public static String plain(long minor, String currency) {
        int s = scale(currency);
        BigDecimal d = BigDecimal.valueOf(minor).movePointLeft(s).setScale(s, RoundingMode.HALF_UP);
        return d.toPlainString();
    }

    /** An amount with an LTR isolate so digits and the code never reorder in Arabic. */
    public static String format(long minor, String currency) {
        return "\u202A" + currency + " " + plain(minor, currency) + "\u202C";
    }

    /** Signed display: expense -, income +, transfer up/down arrow. */
    public static String pretty(long amountMinor, String currency, String kind) {
        String sign;
        long abs;
        if ("TRANSFER".equals(kind)) {
            sign = amountMinor < 0 ? "\u2193 " : "\u2191 ";
            abs = Math.abs(amountMinor);
        } else if ("INCOME".equals(kind)) {
            sign = "+ ";
            abs = amountMinor;
        } else {
            sign = "\u2212 ";
            abs = amountMinor;
        }
        return "\u202A" + sign + currency + " " + plain(abs, currency) + "\u202C";
    }

    /** Converts Arabic-Indic digits to Latin so Java parsing works. */
    public static String normalize(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u0660' && c <= '\u0669') c = (char) ('0' + (c - '\u0660'));
            else if (c >= '\u06F0' && c <= '\u06F9') c = (char) ('0' + (c - '\u06F0'));
            b.append(c);
        }
        return b.toString();
    }
}
