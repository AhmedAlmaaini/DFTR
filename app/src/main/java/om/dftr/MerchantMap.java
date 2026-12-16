package om.dftr;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Shop names mapped to a built-in category. Plain Java so it can be tested on its own. */
public final class MerchantMap {
    private MerchantMap() {}

    private static final Map<String, String> KEYS = new LinkedHashMap<>();
    private static final Set<String> CITIES = new LinkedHashSet<>();
    private static final Set<String> STOP = new LinkedHashSet<>();

    static {
        Collections.addAll(STOP, "the", "and", "of", "for");
        Collections.addAll(CITIES, "muscat", "masqat", "matrah", "muttrah", "ruwi", "qurum",
                "khuwair", "ghubra", "ghubrah", "athaiba", "atheiba", "seeb", "bawsher", "bawshar",
                "mabela", "maabela", "mabellah", "mawaleh", "mawalih", "mouj", "amerat", "rusail",
                "rusayl", "rumais", "rumays", "khoudh", "khudh", "wadi", "hail", "salalah", "sohar",
                "nizwa", "barka", "saham", "ibri", "sur", "rustaq", "buraimi", "musannah", "ibra",
                "adam", "duqm", "bahla", "shinas", "khasab");

        add("groceries", "lulu", "lulu hypermarket", "carrefour", "al meera", "almeera", "spinneys",
                "nesto", "sultan center", "hypermarket", "supermarket", "grocery", "grocery store",
                "fresh easy", "fresh laya", "minimart", "spar", "ahlain", "al amri center",
                "بقاله", "سوبر ماركت", "لولو");

        add("restaurants", "kfc", "mcdonald", "mcdonalds", "burger king", "hardees", "hardee",
                "pizza hut", "dominos", "papa johns", "subway", "shawarma", "restaurant", "restaurants",
                "bistro", "grill", "kitchen", "cafeteria", "steak", "smokehouse", "barbeque", "bbq",
                "bakery", "sweets", "donuts", "kanafa", "cookies", "cluck", "red bird", "baba salem",
                "lebanese", "dhikar", "cabrito", "bukhari", "turkish", "istanbul coast", "sliderstation",
                "chili s", "chicken ville", "bite fly", "boost burger", "burger garage", "hilal burger",
                "just burger", "burger", "kabsat", "bait al baik", "seven 7 days", "karam lebnan",
                "مطعم", "مطاعم", "شاورما");

        add("coffee", "starbucks", "costa", "tim hortons", "dunkin", "cafe amazon", "cafe", "cafes",
                "coffee", "coffe", "espresso", "kahvecilik", "illy", "kaldi", "aventus", "al hawas",
                "mango talaat", "mango talat", "fun juice", "aseer time", "juice", "ice cream",
                "tea corner", "lasai", "izz cafe", "lousan", "bakk", "sheesha",
                "كافيه", "قهوه");

        add("delivery", "talabat", "talabat pro", "tmdone", "tm done", "khedmah", "deliveroo",
                "instashop", "delivery", "توصيل", "طلبات");

        add("fuel", "shell", "oman oil", "adnoc", "enoc", "al maha", "eppco", "petroleum", "fuel",
                "petrol", "محطه", "وقود");

        add("taxi", "uber", "careem", "otaxi", "taxi", "تكسي", "تاكسي");

        add("telecom", "omantel", "ooredoo", "vodafone", "renna", "friendi", "telecom",
                "عمانتل", "اوريدو");

        add("pharmacy", "pharmacy", "pharmacies", "nahdi", "صيدليه");

        add("health", "hospital", "clinic", "dental", "dentist", "medical", "laboratory", "health",
                "مستشفى");

        add("bills", "royal oman police", "rop", "haya water", "tasdeed", "electricity", "utilities",
                "bill");

        add("bank_fees", "bank fee", "bank fees");

        add("housing", "rent", "rental", "real estate");

        add("shopping", "amazon", "noon", "shein", "namshi", "ikea", "zara", "h m", "centrepoint",
                "max fashion", "sharaf dg", "jarir", "aliexpress", "temu", "trendyol", "nike", "mall",
                "texas dubai outlet", "shopping", "shopping cart", "almas", "gadgets", "godgets",
                "perfumes", "parfum", "express shop", "al marjan", "duty free", "thaher tech", "thaher",
                "al ufukh", "تسوق", "مول");

        add("entertainment", "netflix", "spotify", "shahid", "viu", "osn", "cinema", "cinepolis", "vox",
                "playstation", "steam", "steamgames", "google play", "google services", "google android",
                "google temporary", "google youtube", "youtube", "apple", "twitch", "xsolla", "riot",
                "riotgames", "microsoft", "openai", "chatgpt", "anthropic", "claude", "patreon", "paypal",
                "g2a", "cdkeys", "mtcgame", "paddle", "real debrid", "realdebrid", "humanize ai", "isgen ai",
                "ryne ai", "سينما");

        add("transfers", "thawanipay topup", "ompay", "ardian bytyqi", "besim shkrelli", "altin nuri",
                "shaban", "dph besimi", "pylli i arinjeve", "mulliri i vjeter", "rajmonda hoxha",
                "sofra shpk", "nan shpk", "dhf shpk", "dajti ekspres bilet", "nbt oil shpk", "vf shop");

        add("mobile_transfer", "thawani app", "thawanipay app", "thawanipay 133mu", "thawani om",
                "online payment thw");
    }

    private static void add(String categoryId, String... keys) {
        for (String k : keys) {
            String n = normalize(k);
            if (!n.isEmpty()) KEYS.put(n, categoryId);
        }
    }

    // lowercase, tidy Arabic letters, drop city/store words and numbers
    public static String normalize(String raw) {
        if (raw == null) return "";
        String s = raw.toLowerCase(Locale.ROOT).trim();
        s = s.replace('\u0640', ' ');
        s = s.replace('\u0623', '\u0627').replace('\u0625', '\u0627').replace('\u0622', '\u0627');
        s = s.replace('\u0649', '\u064A').replace('\u0629', '\u0647');
        s = s.replaceAll("(?i)\\b(?:l\\.?l\\.?c|s\\.?a\\.?o\\.?g|w\\.?l\\.?l|s\\.?l\\.?l|co|company|" +
                "trading|enterprises?|establishment|branch|br)\\b\\.?", " ");
        s = s.replaceAll("[^\\p{L}\\p{N}]+", " ");
        StringBuilder out = new StringBuilder();
        for (String p : s.trim().split("\\s+")) {
            if (p.isEmpty() || p.matches("\\d+") || STOP.contains(p) || CITIES.contains(p)) continue;
            out.append(p).append(' ');
        }
        return out.toString().trim();
    }

    /** Category id for a merchant name when a catalogue key appears as whole words, else null. The longest key wins. */
    public static String guess(String merchant) {
        String n = " " + normalize(merchant) + " ";
        String best = null;
        int bestLen = 0;
        for (Map.Entry<String, String> e : KEYS.entrySet()) {
            String k = e.getKey();
            if (k.length() > bestLen && n.contains(" " + k + " ")) {
                best = e.getValue();
                bestLen = k.length();
            }
        }
        return best;
    }
}
