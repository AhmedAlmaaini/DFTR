package om.dftr;

/** Plain data holders for the ledger. */
public final class Model {
    private Model() {}

    public static final class Txn {
        public long id;
        public long amountMinor;
        public String currency = "OMR";
        public String kind = "EXPENSE";
        public String categoryId = "";
        public String merchant = "";
        public String note = "";
        public long atMillis;
        public String smsBody = "";
        public String smsKey = "";
        public String status = "POSTED";
        public String last4 = "";
        public String clientId = "";
        public String syncState = "DIRTY";
        public long updatedAt;
        public boolean deleted;
    }

    public static final class Category {
        public String id = "";
        public String nameEn = "";
        public String nameAr = "";
        public String emoji = "\uD83D\uDCE6";
        public String parentId = "";
        public boolean builtin;
        public int tint = 0xFFE7F6EE;
    }
}
