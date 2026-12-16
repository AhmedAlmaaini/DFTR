package om.dftr;

import java.util.ArrayList;
import java.util.List;

/** The built-in categories. Editing these from the app is not supported yet. */
public final class Cats {
    private Cats() {}

    public static final class Def {
        public final String id, en, ar, emoji, parent;
        public final int tint;

        Def(String id, String en, String ar, String emoji, String parent, int tint) {
            this.id = id;
            this.en = en;
            this.ar = ar;
            this.emoji = emoji;
            this.parent = parent;
            this.tint = tint;
        }
    }

    /** A display group above the categories, e.g. Food holds groceries, restaurants, coffee and delivery. */
    public static final class Group {
        public final String id, en, ar, emoji;
        public final int tint;

        Group(String id, String en, String ar, String emoji, int tint) {
            this.id = id;
            this.en = en;
            this.ar = ar;
            this.emoji = emoji;
            this.tint = tint;
        }
    }

    private static final int GREEN = 0xFFE7F6EE;
    private static final int AMBER = 0xFFFFF6E8;
    private static final int BLUE = 0xFFE8F0FE;
    private static final int PINK = 0xFFFDECEF;
    private static final int PURPLE = 0xFFF3E8FD;
    private static final int TEAL = 0xFFE6F7F5;
    private static final int GRAY = 0xFFF0F1EE;

    private static final List<Group> GROUPS = new ArrayList<>();

    static {
        GROUPS.add(new Group("food", "Food", "\u0637\u0639\u0627\u0645",
                "\uD83C\uDF7D\uFE0F", GREEN));
        GROUPS.add(new Group("shopping", "Shopping", "\u062A\u0633\u0648\u0642",
                "\uD83D\uDECD\uFE0F", PINK));
        GROUPS.add(new Group("transport", "Transport", "\u0645\u0648\u0627\u0635\u0644\u0627\u062A",
                "\uD83D\uDE97", BLUE));
        GROUPS.add(new Group("bills", "Bills", "\u0641\u0648\u0627\u062A\u064A\u0631",
                "\uD83E\uDDFE", PURPLE));
        GROUPS.add(new Group("health", "Health", "\u0635\u062D\u0629",
                "\uD83C\uDFE5", TEAL));
        GROUPS.add(new Group("entertainment", "Entertainment", "\u062A\u0631\u0641\u064A\u0647",
                "\uD83C\uDFAC", PURPLE));
        GROUPS.add(new Group("misc", "Other", "\u0623\u062E\u0631\u0649",
                "\uD83D\uDCE6", GRAY));
    }

    public static List<Def> defs() {
        List<Def> d = new ArrayList<>();
        d.add(new Def("food", "Food", "\u0637\u0639\u0627\u0645", "\uD83C\uDF7D\uFE0F", "", GREEN));
        d.add(new Def("groceries", "Groceries", "\u0628\u0642\u0627\u0644\u0629", "\uD83D\uDED2", "food", GREEN));
        d.add(new Def("restaurants", "Restaurants", "\u0645\u0637\u0627\u0639\u0645", "\uD83C\uDF74", "food", AMBER));
        d.add(new Def("coffee", "Coffee", "\u0642\u0647\u0648\u0629", "\u2615", "food", AMBER));
        d.add(new Def("delivery", "Delivery", "\u062A\u0648\u0635\u064A\u0644", "\uD83D\uDEF5", "food", PINK));
        d.add(new Def("transport", "Transport", "\u0645\u0648\u0627\u0635\u0644\u0627\u062A", "\uD83D\uDE97", "", BLUE));
        d.add(new Def("fuel", "Fuel", "\u0648\u0642\u0648\u062F", "\u26FD", "transport", BLUE));
        d.add(new Def("taxi", "Taxi", "\u062A\u0627\u0643\u0633\u064A", "\uD83D\uDE95", "transport", BLUE));
        d.add(new Def("bills", "Bills", "\u0641\u0648\u0627\u062A\u064A\u0631", "\uD83E\uDDFE", "", PURPLE));
        d.add(new Def("bank_fees", "Bank fees", "\u0631\u0633\u0648\u0645 \u0628\u0646\u0643\u064A\u0629", "\uD83C\uDFE6", "bills", PURPLE));
        d.add(new Def("telecom", "Telecom", "\u0627\u062A\u0635\u0627\u0644\u0627\u062A", "\uD83D\uDCF1", "bills", PURPLE));
        d.add(new Def("health", "Health", "\u0635\u062D\u0629", "\uD83C\uDFE5", "", TEAL));
        d.add(new Def("pharmacy", "Pharmacy", "\u0635\u064A\u062F\u0644\u064A\u0629", "\uD83D\uDC8A", "health", TEAL));
        d.add(new Def("shopping", "Shopping", "\u062A\u0633\u0648\u0642", "\uD83D\uDECD\uFE0F", "", PINK));
        d.add(new Def("entertainment", "Entertainment", "\u062A\u0631\u0641\u064A\u0647", "\uD83C\uDFAC", "", PURPLE));
        d.add(new Def("housing", "Housing", "\u0633\u0643\u0646", "\uD83C\uDFE0", "bills", AMBER));
        d.add(new Def("mobile_transfer", "Mobile transfer", "\u062A\u062D\u0648\u064A\u0644 \u0639\u0628\u0631 \u0627\u0644\u0647\u0627\u062A\u0641", "\uD83D\uDCF2", "misc", GRAY));
        d.add(new Def("misc", "Miscellaneous", "\u0645\u062A\u0641\u0631\u0642\u0627\u062A", "\uD83D\uDCE6", "", GRAY));
        d.add(new Def("salary", "Salary", "\u0631\u0627\u062A\u0628", "\uD83D\uDCBC", "", GREEN));
        d.add(new Def("other_income", "Other income", "\u062F\u062E\u0644 \u0622\u062E\u0631", "\u2795", "", GREEN));
        d.add(new Def("transfers", "Transfers", "\u062A\u062D\u0648\u064A\u0644\u0627\u062A", "\uD83D\uDD01", "", GRAY));
        return d;
    }

    public static List<Group> groups() {
        return new ArrayList<>(GROUPS);
    }

    public static Group group(String id) {
        if (id == null) return null;
        for (Group g : GROUPS) if (g.id.equals(id)) return g;
        return null;
    }

    /** The display group for a category id, or null when the id is not part of an expense group. */
    public static Group groupOf(String categoryId) {
        Def d = byId(categoryId);
        if (d == null) return null;
        String groupId = d.parent == null || d.parent.isEmpty() ? d.id : d.parent;
        return group(groupId);
    }

    /** Every category that counts towards a group: the group's own category plus its children. */
    public static List<String> members(String groupId) {
        List<String> out = new ArrayList<>();
        if (groupId == null) return out;
        for (Def d : defs()) {
            if (d.id.equals(groupId) || groupId.equals(d.parent)) out.add(d.id);
        }
        return out;
    }

    /** All categories in group order, parents before their children, so pickers read naturally. */
    public static List<Def> defsOrdered() {
        List<Def> all = defs();
        List<Def> out = new ArrayList<>();
        for (Group g : GROUPS) {
            for (Def d : all) {
                Group dg = groupOf(d.id);
                if (dg != null && dg.id.equals(g.id)) out.add(d);
            }
        }
        for (Def d : all) if (groupOf(d.id) == null) out.add(d);
        return out;
    }

    public static int orderIndex(String id) {
        List<Def> ordered = defsOrdered();
        for (int i = 0; i < ordered.size(); i++) if (ordered.get(i).id.equals(id)) return i;
        return ordered.size();
    }

    public static boolean isIncome(String id) {
        return "salary".equals(id) || "other_income".equals(id);
    }

    public static boolean isTransfer(String id) {
        return "transfers".equals(id);
    }

    public static List<Def> forKind(String kind) {
        List<Def> out = new ArrayList<>();
        for (Def d : defs()) {
            if ("INCOME".equals(kind) && isIncome(d.id)) out.add(d);
            if ("TRANSFER".equals(kind) && isTransfer(d.id)) out.add(d);
            if ("EXPENSE".equals(kind) && !isIncome(d.id) && !isTransfer(d.id)) out.add(d);
        }
        return out;
    }

    public static Def byId(String id) {
        for (Def d : defs()) if (d.id.equals(id)) return d;
        return null;
    }
}
