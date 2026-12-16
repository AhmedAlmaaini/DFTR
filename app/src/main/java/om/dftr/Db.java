package om.dftr;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One small SQLite file. No Room, no DAO layer, no annotation processor. */
public final class Db extends SQLiteOpenHelper {

    // TODO: encrypt this file at rest (SQLCipher). For now the app sandbox is all that protects it.
    private static final String NAME = "dftr.db";
    private static final int VERSION = 8;

    public static final class CloudSetting {
        public final String key;
        public final String value;
        public final long updatedAt;
        public final String syncState;
        CloudSetting(String key, String value, long updatedAt, String syncState) {
            this.key = key;
            this.value = value;
            this.updatedAt = updatedAt;
            this.syncState = syncState;
        }
    }

    public static final class CloudBudget {
        public final String categoryId;
        public final long limitMinor;
        public final long updatedAt;
        public final String syncState;
        CloudBudget(String categoryId, long limitMinor, long updatedAt, String syncState) {
            this.categoryId = categoryId;
            this.limitMinor = limitMinor;
            this.updatedAt = updatedAt;
            this.syncState = syncState;
        }
    }

    public static final class CloudMerchantRule {
        public final String normalizedMerchant;
        public final String categoryId;
        public final long updatedAt;
        public final String syncState;
        CloudMerchantRule(String normalizedMerchant, String categoryId, long updatedAt, String syncState) {
            this.normalizedMerchant = normalizedMerchant;
            this.categoryId = categoryId;
            this.updatedAt = updatedAt;
            this.syncState = syncState;
        }
    }

    /** One on-device record of an AI suggestion, kept so the user can audit what was assigned. */
    public static final class AiLog {
        public final String merchant;
        public final String categoryId;
        public final double confidence;
        public final boolean applied;
        public final long atMillis;
        AiLog(String merchant, String categoryId, double confidence, boolean applied, long atMillis) {
            this.merchant = merchant;
            this.categoryId = categoryId;
            this.confidence = confidence;
            this.applied = applied;
            this.atMillis = atMillis;
        }
    }

    public Db(Context context) {
        super(context.getApplicationContext(), NAME, null, VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE categories(" +
                "id TEXT PRIMARY KEY, name_en TEXT, name_ar TEXT, emoji TEXT, parent_id TEXT," +
                "builtin INTEGER, tint INTEGER)");
        db.execSQL("CREATE TABLE txns(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, amount_minor INTEGER NOT NULL," +
                "currency TEXT NOT NULL, kind TEXT NOT NULL, category_id TEXT, merchant TEXT," +
                "note TEXT, at_millis INTEGER NOT NULL, sms_body TEXT, sms_key TEXT," +
                "status TEXT, last4 TEXT, client_id TEXT, sync_state TEXT NOT NULL DEFAULT 'DIRTY'," +
                "updated_at INTEGER NOT NULL DEFAULT 0, is_deleted INTEGER NOT NULL DEFAULT 0," +
                "is_sample INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE UNIQUE INDEX idx_txns_smskey ON txns(sms_key) " +
                "WHERE sms_key IS NOT NULL AND sms_key <> ''");
        db.execSQL("CREATE INDEX idx_txns_at ON txns(at_millis)");
        db.execSQL("CREATE UNIQUE INDEX idx_txns_client_id ON txns(client_id) WHERE client_id IS NOT NULL AND client_id <> ''");
        db.execSQL("CREATE TABLE cloud_deletes(client_id TEXT PRIMARY KEY)");
        db.execSQL("CREATE TABLE ai_attempts(merchant_key TEXT PRIMARY KEY, category_id TEXT NOT NULL, " +
                "confidence REAL NOT NULL, updated_at INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE ai_log(id INTEGER PRIMARY KEY AUTOINCREMENT, merchant TEXT," +
                "category_id TEXT, confidence REAL NOT NULL, applied INTEGER NOT NULL DEFAULT 0," +
                "at_millis INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE merchant_rules_local(merchant_key TEXT PRIMARY KEY, category_id TEXT NOT NULL," +
                "updated_at INTEGER NOT NULL, sync_state TEXT NOT NULL DEFAULT 'DIRTY')");
        db.execSQL("CREATE TABLE budgets(category_id TEXT PRIMARY KEY, limit_minor INTEGER NOT NULL," +
                "updated_at INTEGER NOT NULL DEFAULT 0, sync_state TEXT NOT NULL DEFAULT 'SYNCED')");
        db.execSQL("CREATE TABLE settings(key TEXT PRIMARY KEY, value TEXT," +
                "updated_at INTEGER NOT NULL DEFAULT 0, sync_state TEXT NOT NULL DEFAULT 'SYNCED')");

        for (Cats.Def d : Cats.defs()) {
            ContentValues v = new ContentValues();
            v.put("id", d.id);
            v.put("name_en", d.en);
            v.put("name_ar", d.ar);
            v.put("emoji", d.emoji);
            v.put("parent_id", d.parent);
            v.put("builtin", 1);
            v.put("tint", d.tint);
            db.insert("categories", null, v);
        }
        seedDefaults(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Never destructive: existing ledgers keep every row and gain any new built-in categories.
        if (oldVersion < 2) {
            for (Cats.Def d : Cats.defs()) {
                db.insertWithOnConflict("categories", null, categoryValues(d), SQLiteDatabase.CONFLICT_IGNORE);
            }
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE txns ADD COLUMN client_id TEXT");
            db.execSQL("ALTER TABLE txns ADD COLUMN sync_state TEXT NOT NULL DEFAULT 'DIRTY'");
            db.execSQL("ALTER TABLE txns ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE txns ADD COLUMN is_deleted INTEGER NOT NULL DEFAULT 0");
            db.execSQL("CREATE UNIQUE INDEX idx_txns_client_id ON txns(client_id) " +
                    "WHERE client_id IS NOT NULL AND client_id <> ''");
            db.execSQL("CREATE TABLE cloud_deletes(client_id TEXT PRIMARY KEY)");
            db.execSQL("CREATE TABLE ai_attempts(merchant_key TEXT PRIMARY KEY, category_id TEXT NOT NULL, " +
                    "confidence REAL NOT NULL, updated_at INTEGER NOT NULL)");
            Cursor ids = db.rawQuery("SELECT id FROM txns", null);
            List<Long> rows = new ArrayList<>();
            while (ids.moveToNext()) rows.add(ids.getLong(0));
            ids.close();
            long now = System.currentTimeMillis();
            for (Long id : rows) {
                ContentValues v = new ContentValues();
                v.put("client_id", UUID.randomUUID().toString());
                v.put("sync_state", "DIRTY");
                v.put("updated_at", now);
                db.update("txns", v, "id = ?", new String[]{"" + id});
            }
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE budgets ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE budgets ADD COLUMN sync_state TEXT NOT NULL DEFAULT 'SYNCED'");
            db.execSQL("ALTER TABLE settings ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE settings ADD COLUMN sync_state TEXT NOT NULL DEFAULT 'SYNCED'");
        }
        if (oldVersion < 5) {
            db.execSQL("CREATE TABLE merchant_rules_local(merchant_key TEXT PRIMARY KEY, category_id TEXT NOT NULL," +
                    "updated_at INTEGER NOT NULL, sync_state TEXT NOT NULL DEFAULT 'DIRTY')");
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE txns ADD COLUMN is_sample INTEGER NOT NULL DEFAULT 0");
            markBuiltInSamples(db);
            postCategorizedPending(db);
        }
        if (oldVersion < 7) {
            // The 2.0 grouping puts housing under bills and mobile transfers under Other.
            db.execSQL("UPDATE categories SET parent_id = 'bills' WHERE id = 'housing'");
            db.execSQL("UPDATE categories SET parent_id = 'misc' WHERE id = 'mobile_transfer'");
        }
        if (oldVersion < 8) {
            db.execSQL("CREATE TABLE IF NOT EXISTS ai_log(id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "merchant TEXT, category_id TEXT, confidence REAL NOT NULL," +
                    "applied INTEGER NOT NULL DEFAULT 0, at_millis INTEGER NOT NULL)");
        }
    }

    private static void markBuiltInSamples(SQLiteDatabase db) {
        String[] merchants = {"Salary", "Lulu Hypermarket", "Shell", "Omantel", "Muscat Pharmacy",
                "Transfer to savings", "Starbucks", "KFC", "Refund", "Bank alert"};
        long[] amounts = {1_200_000, 34_500, 12_000, 25_000, 7_300, -100_000, 2_500, 18_900, 12_500, 4_200};
        for (int i = 0; i < merchants.length; i++) {
            ContentValues v = new ContentValues();
            v.put("is_sample", 1);
            db.update("txns", v,
                    "merchant = ? AND amount_minor = ? AND COALESCE(sms_key, '') = '' " +
                            "AND COALESCE(sms_body, '') = '' AND is_sample = 0",
                    new String[]{merchants[i], "" + amounts[i]});
        }
    }

    private static int postCategorizedPending(SQLiteDatabase db) {
        ContentValues v = new ContentValues();
        v.put("status", "POSTED");
        v.put("sync_state", "DIRTY");
        v.put("updated_at", System.currentTimeMillis());
        return db.update("txns", v,
                "is_deleted = 0 AND kind = 'EXPENSE' AND status = 'PENDING' " +
                        "AND category_id IS NOT NULL AND category_id <> '' AND category_id <> 'misc'",
                null);
    }

    private static ContentValues categoryValues(Cats.Def d) {
        ContentValues v = new ContentValues();
        v.put("id", d.id);
        v.put("name_en", d.en);
        v.put("name_ar", d.ar);
        v.put("emoji", d.emoji);
        v.put("parent_id", d.parent);
        v.put("builtin", 1);
        v.put("tint", d.tint);
        return v;
    }

    private static void seedDefaults(SQLiteDatabase db) {
        put(db, "currency", "OMR");
        put(db, "cycleStartDay", "22");
        put(db, "salaryDay", "18");
        put(db, "salaryMinor", "0");
        put(db, "smsEnabled", "0");
        put(db, "appLockEnabled", "0");
        put(db, "cloudAiEnabled", "0");
        put(db, "cloudSyncEnabled", "0");
        put(db, "seeded", "0");
    }

    private static void put(SQLiteDatabase db, String key, String value) {
        ContentValues v = new ContentValues();
        v.put("key", key);
        v.put("value", value);
        db.insertWithOnConflict("settings", null, v, SQLiteDatabase.CONFLICT_IGNORE);
    }

    public boolean loadSample() {
        return loadSample(getWritableDatabase());
    }

    private static boolean loadSample(SQLiteDatabase db) {
        if (countAll(db) > 0) return false;
        long now = System.currentTimeMillis();
        long from = Dates.startOfCycle(intSetting(db, "cycleStartDay", 22), now);
        long span = Math.max(1, now - from);

        addSample(db, "INCOME", 1_200_000, "salary", "Salary", from + (long) (span * 0.05), "POSTED");
        addSample(db, "EXPENSE", 34_500, "groceries", "Lulu Hypermarket", from + (long) (span * 0.28), "POSTED");
        addSample(db, "EXPENSE", 12_000, "fuel", "Shell", from + (long) (span * 0.34), "POSTED");
        addSample(db, "EXPENSE", 25_000, "telecom", "Omantel", from + (long) (span * 0.22), "POSTED");
        addSample(db, "EXPENSE", 7_300, "pharmacy", "Muscat Pharmacy", from + (long) (span * 0.40), "POSTED");
        addSample(db, "TRANSFER", -100_000, "transfers", "Transfer to savings", from + (long) (span * 0.46), "POSTED");
        addSample(db, "EXPENSE", 2_500, "coffee", "Starbucks", from + (long) (span * 0.55), "POSTED");
        addSample(db, "EXPENSE", 18_900, "restaurants", "KFC", from + (long) (span * 0.62), "POSTED");
        addSample(db, "INCOME", 12_500, "other_income", "Refund", from + (long) (span * 0.70), "POSTED");
        addSample(db, "EXPENSE", 4_200, "misc", "Bank alert", from + (long) (span * 0.93), "PENDING");

        setBudget(db, "", 500_000);
        setBudget(db, "groceries", 120_000);
        setBudget(db, "fuel", 40_000);
        setBudget(db, "restaurants", 60_000);
        setBudget(db, "coffee", 15_000);
        setSetting(db, "salaryMinor", "1200000");
        setSetting(db, "seeded", "1");
        return true;
    }

    private static void addSample(SQLiteDatabase db, String kind, long amount, String category,
                                  String merchant, long at, String status) {
        ContentValues v = new ContentValues();
        v.put("amount_minor", amount);
        v.put("currency", "OMR");
        v.put("kind", kind);
        v.put("category_id", category);
        v.put("merchant", merchant);
        v.put("note", "");
        v.put("at_millis", at);
        v.put("sms_body", "");
        v.put("sms_key", "");
        v.put("status", status);
        v.put("last4", "");
        v.put("client_id", UUID.randomUUID().toString());
        v.put("sync_state", "DIRTY");
        v.put("updated_at", System.currentTimeMillis());
        v.put("is_deleted", 0);
        v.put("is_sample", 1);
        db.insert("txns", null, v);
    }

    // ---------------------------------------------------------------- transactions

    public List<Model.Txn> txnsByCategory(String categoryId, long from, long to) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM txns WHERE is_deleted = 0 AND kind = 'EXPENSE' AND category_id = ? " +
                        "AND at_millis >= ? AND at_millis < ? ORDER BY at_millis DESC, id DESC",
                new String[]{nz(categoryId, ""), "" + from, "" + to});
        List<Model.Txn> out = new ArrayList<>();
        while (c.moveToNext()) out.add(read(c));
        c.close();
        return out;
    }

    public List<Model.Txn> txnsByGroup(String groupId, long from, long to) {
        List<String> ids = Cats.members(groupId);
        if (ids.isEmpty()) return new ArrayList<>();
        StringBuilder in = new StringBuilder();
        String[] args = new String[ids.size() + 2];
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) in.append(',');
            in.append('?');
            args[i] = ids.get(i);
        }
        args[ids.size()] = "" + from;
        args[ids.size() + 1] = "" + to;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM txns WHERE is_deleted = 0 AND kind = 'EXPENSE' " +
                        "AND category_id IN (" + in + ") AND at_millis >= ? AND at_millis < ? " +
                        "ORDER BY at_millis DESC, id DESC", args);
        List<Model.Txn> out = new ArrayList<>();
        while (c.moveToNext()) out.add(read(c));
        c.close();
        return out;
    }

    public List<Model.Txn> txns(String filter, long from, long to) {
        String sql = "SELECT * FROM txns WHERE is_deleted = 0 AND at_millis >= ? AND at_millis < ?";
        if ("EXPENSE".equals(filter)) sql += " AND kind = 'EXPENSE'";
        else if ("INCOME".equals(filter)) sql += " AND kind = 'INCOME'";
        else if ("TRANSFER".equals(filter)) sql += " AND kind = 'TRANSFER'";
        else if ("REVIEW".equals(filter)) {
            sql += " AND (status = 'PENDING' OR (kind = 'EXPENSE' " +
                    "AND (category_id IS NULL OR category_id = '' OR category_id = 'misc')))";
        }
        sql += " ORDER BY at_millis DESC, id DESC";
        Cursor c = getReadableDatabase().rawQuery(sql, new String[]{"" + from, "" + to});
        List<Model.Txn> out = new ArrayList<>();
        while (c.moveToNext()) out.add(read(c));
        c.close();
        return out;
    }

    public List<Model.Txn> recent(int limit) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM txns WHERE is_deleted = 0 ORDER BY at_millis DESC, id DESC LIMIT " + Math.max(1, limit), null);
        List<Model.Txn> out = new ArrayList<>();
        while (c.moveToNext()) out.add(read(c));
        c.close();
        return out;
    }

    public Model.Txn txn(long id) {
        Cursor c = getReadableDatabase().rawQuery("SELECT * FROM txns WHERE id = ? AND is_deleted = 0",
                new String[]{"" + id});
        Model.Txn t = c.moveToFirst() ? read(c) : null;
        c.close();
        return t;
    }

    public long insertTxn(Model.Txn t) {
        SQLiteDatabase db = getWritableDatabase();
        if (t.clientId == null || t.clientId.isEmpty()) t.clientId = UUID.randomUUID().toString();
        t.syncState = "DIRTY";
        t.updatedAt = System.currentTimeMillis();
        t.deleted = false;
        if (t.id > 0) {
            db.update("txns", values(t), "id = ?", new String[]{"" + t.id});
            return t.id;
        }
        t.id = db.insert("txns", null, values(t));
        return t.id;
    }

    public void deleteTxn(long id) {
        Model.Txn t = txn(id);
        if (t == null) return;
        if (t.clientId != null && !t.clientId.isEmpty()) {
            ContentValues op = new ContentValues();
            op.put("client_id", t.clientId);
            getWritableDatabase().insertWithOnConflict("cloud_deletes", null, op, SQLiteDatabase.CONFLICT_REPLACE);
        }
        ContentValues v = new ContentValues();
        v.put("is_deleted", 1);
        v.put("sync_state", "DIRTY");
        v.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("txns", v, "id = ?", new String[]{"" + id});
    }

    public List<Model.Txn> transactionsForCloud() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM txns ORDER BY updated_at ASC, id ASC", null);
        List<Model.Txn> out = new ArrayList<>();
        while (c.moveToNext()) out.add(read(c));
        c.close();
        return out;
    }

    public Model.Txn txnByClientId(String clientId) {
        if (clientId == null || clientId.isEmpty()) return null;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM txns WHERE client_id = ?",
                new String[]{clientId});
        Model.Txn t = c.moveToFirst() ? read(c) : null;
        c.close();
        return t;
    }

    public void markSynced(String clientId) {
        if (clientId == null || clientId.isEmpty()) return;
        ContentValues v = new ContentValues();
        v.put("sync_state", "SYNCED");
        getWritableDatabase().update("txns", v, "client_id = ?", new String[]{clientId});
        getWritableDatabase().delete("cloud_deletes", "client_id = ?", new String[]{clientId});
    }

    public void mergeCloudTxn(Model.Txn remote) {
        if (remote == null || remote.clientId == null || remote.clientId.isEmpty()) return;
        Model.Txn local = txnByClientId(remote.clientId);
        if (local != null && "DIRTY".equals(local.syncState) && local.updatedAt > remote.updatedAt) return;
        if (remote.deleted && local == null) return;

        remote.syncState = "SYNCED";
        if (local == null) {
            ContentValues v = values(remote);
            v.remove("id");
            remote.id = getWritableDatabase().insert("txns", null, v);
        } else {
            remote.id = local.id;
            // These fields are intentionally device-local and never travel to Supabase.
            remote.smsBody = local.smsBody;
            remote.smsKey = local.smsKey;
            remote.last4 = local.last4;
            getWritableDatabase().update("txns", values(remote), "id = ?", new String[]{"" + local.id});
        }
    }

    public void suggestCategory(long id, String categoryId) {
        if (categoryId == null || categoryId.isEmpty() || Cats.byId(categoryId) == null) return;
        ContentValues v = new ContentValues();
        v.put("category_id", categoryId);
        v.put("status", "POSTED");
        v.put("sync_state", "DIRTY");
        v.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("txns", v,
                "id = ? AND is_deleted = 0",
                new String[]{"" + id});
    }

    public List<Model.Txn> pendingUncategorizedExpenses(int limit) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM txns WHERE is_deleted = 0 AND kind = 'EXPENSE' " +
                        "AND status = 'PENDING' AND category_id = 'misc' AND merchant <> '' " +
                        "ORDER BY at_millis DESC",
                null);
        Cursor attemptedCursor = getReadableDatabase().rawQuery(
                "SELECT merchant_key FROM ai_attempts", null);
        java.util.Set<String> attempted = new java.util.HashSet<>();
        while (attemptedCursor.moveToNext()) attempted.add(attemptedCursor.getString(0));
        attemptedCursor.close();
        java.util.Set<String> selectedMerchants = new java.util.HashSet<>();
        List<Model.Txn> out = new ArrayList<>();
        while (c.moveToNext() && out.size() < Math.max(1, limit)) {
            Model.Txn t = read(c);
            String key = MerchantMap.normalize(t.merchant);
            if (!key.isEmpty() && !attempted.contains(key) && selectedMerchants.add(key)) out.add(t);
        }
        c.close();
        return out;
    }

    public void recordAiAttempt(String merchant, String categoryId, double confidence, boolean applied) {
        String key = MerchantMap.normalize(merchant);
        if (key.isEmpty()) return;
        String safeCategory = Cats.byId(categoryId) == null ? "misc" : categoryId;
        long now = System.currentTimeMillis();

        ContentValues log = new ContentValues();
        log.put("merchant", merchant);
        log.put("category_id", safeCategory);
        log.put("confidence", confidence);
        log.put("applied", applied ? 1 : 0);
        log.put("at_millis", now);
        getWritableDatabase().insert("ai_log", null, log);
        // Keep the on-device audit trail short; the cache table does the real work.
        getWritableDatabase().execSQL("DELETE FROM ai_log WHERE id NOT IN " +
                "(SELECT id FROM ai_log ORDER BY id DESC LIMIT 200)");

        // Only confident, usable results are cached, so a weak guess is retried once and
        // never hides a merchant from future suggestions.
        if (confidence >= 0.75 && !"misc".equals(safeCategory)) {
            ContentValues v = new ContentValues();
            v.put("merchant_key", key);
            v.put("category_id", safeCategory);
            v.put("confidence", confidence);
            v.put("updated_at", now);
            getWritableDatabase().insertWithOnConflict("ai_attempts", null, v, SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    public List<AiLog> aiLog(int limit) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT merchant, category_id, confidence, applied, at_millis FROM ai_log " +
                        "ORDER BY at_millis DESC, id DESC LIMIT ?",
                new String[]{"" + Math.max(1, limit)});
        List<AiLog> out = new ArrayList<>();
        while (c.moveToNext()) {
            out.add(new AiLog(nz(c.getString(0), ""), nz(c.getString(1), "misc"),
                    c.getDouble(2), c.getInt(3) == 1, c.getLong(4)));
        }
        c.close();
        return out;
    }

    public int aiLogCount() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM ai_log", null);
        int count = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return count;
    }

    public String cachedAiCategory(String merchant) {
        String key = MerchantMap.normalize(merchant);
        if (key.isEmpty()) return null;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT category_id, confidence FROM ai_attempts WHERE merchant_key = ?",
                new String[]{key});
        String category = c.moveToFirst() && c.getDouble(1) >= 0.75 ? c.getString(0) : null;
        c.close();
        return category;
    }

    public void clearAiAttempts() {
        getWritableDatabase().delete("ai_attempts", null, null);
    }

    public void clearAiLog() {
        getWritableDatabase().delete("ai_log", null, null);
    }

    public void saveMerchantRule(String merchant, String categoryId) {
        String key = MerchantMap.normalize(merchant);
        if (key.isEmpty() || categoryId == null || "misc".equals(categoryId)
                || Cats.byId(categoryId) == null || Cats.isIncome(categoryId) || Cats.isTransfer(categoryId)) return;
        ContentValues v = new ContentValues();
        v.put("merchant_key", key);
        v.put("category_id", categoryId);
        v.put("updated_at", System.currentTimeMillis());
        v.put("sync_state", "DIRTY");
        getWritableDatabase().insertWithOnConflict(
                "merchant_rules_local", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public String merchantRuleCategory(String merchant) {
        String key = MerchantMap.normalize(merchant);
        if (key.isEmpty()) return null;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT category_id FROM merchant_rules_local WHERE merchant_key = ?",
                new String[]{key});
        String category = c.moveToFirst() ? c.getString(0) : null;
        c.close();
        return category;
    }

    public void applyMerchantRule(Model.Txn txn) {
        if (txn == null || !"EXPENSE".equals(txn.kind) || !"misc".equals(txn.categoryId)) return;
        String category = merchantRuleCategory(txn.merchant);
        if (category == null) return;
        ContentValues v = new ContentValues();
        v.put("category_id", category);
        v.put("status", "POSTED");
        v.put("sync_state", "DIRTY");
        v.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("txns", v, "id = ? AND is_deleted = 0",
                new String[]{"" + txn.id});
        txn.categoryId = category;
        txn.status = "POSTED";
        txn.syncState = "DIRTY";
    }

    public List<CloudMerchantRule> cloudMerchantRules() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT merchant_key,category_id,updated_at,sync_state FROM merchant_rules_local", null);
        List<CloudMerchantRule> out = new ArrayList<>();
        while (c.moveToNext()) out.add(new CloudMerchantRule(c.getString(0), c.getString(1),
                c.getLong(2), nz(c.getString(3), "SYNCED")));
        c.close();
        return out;
    }

    public CloudMerchantRule cloudMerchantRule(String normalizedMerchant) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT merchant_key,category_id,updated_at,sync_state FROM merchant_rules_local WHERE merchant_key = ?",
                new String[]{normalizedMerchant});
        CloudMerchantRule row = c.moveToFirst() ? new CloudMerchantRule(c.getString(0), c.getString(1),
                c.getLong(2), nz(c.getString(3), "SYNCED")) : null;
        c.close();
        return row;
    }

    /** Re-labels older pending expenses from the same merchant once the user has taught a category. */
    public int applyRuleToPending(String merchant, String categoryId) {
        String key = MerchantMap.normalize(merchant);
        if (key.isEmpty() || categoryId == null || "misc".equals(categoryId)
                || Cats.byId(categoryId) == null || Cats.isIncome(categoryId) || Cats.isTransfer(categoryId)) return 0;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, merchant FROM txns WHERE is_deleted = 0 AND kind = 'EXPENSE' " +
                        "AND status = 'PENDING' AND category_id = 'misc'",
                null);
        List<Long> matches = new ArrayList<>();
        while (c.moveToNext()) {
            if (key.equals(MerchantMap.normalize(c.getString(1)))) matches.add(c.getLong(0));
        }
        c.close();
        long now = System.currentTimeMillis();
        for (Long id : matches) {
            ContentValues v = new ContentValues();
            v.put("category_id", categoryId);
            v.put("status", "POSTED");
            v.put("sync_state", "DIRTY");
            v.put("updated_at", now);
            getWritableDatabase().update("txns", v, "id = ?", new String[]{"" + id});
        }
        return matches.size();
    }

    /** The user's most recent merchant-to-category choices, sent to the AI as examples. */
    public List<CloudMerchantRule> ruleExamples(int limit) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT merchant_key,category_id,updated_at,sync_state FROM merchant_rules_local " +
                        "WHERE category_id <> 'misc' ORDER BY updated_at DESC LIMIT ?",
                new String[]{"" + Math.max(1, limit)});
        List<CloudMerchantRule> out = new ArrayList<>();
        while (c.moveToNext()) out.add(new CloudMerchantRule(c.getString(0), c.getString(1),
                c.getLong(2), nz(c.getString(3), "SYNCED")));
        c.close();
        return out;
    }

    public void mergeCloudMerchantRule(String merchantKey, String categoryId, long updatedAt) {
        if (merchantKey == null || merchantKey.isEmpty() || Cats.byId(categoryId) == null
                || Cats.isIncome(categoryId) || Cats.isTransfer(categoryId)) return;
        ContentValues v = new ContentValues();
        v.put("merchant_key", merchantKey);
        v.put("category_id", categoryId);
        v.put("updated_at", updatedAt);
        v.put("sync_state", "SYNCED");
        getWritableDatabase().insertWithOnConflict(
                "merchant_rules_local", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void markCloudMerchantRuleSynced(String merchantKey) {
        ContentValues v = new ContentValues();
        v.put("sync_state", "SYNCED");
        getWritableDatabase().update("merchant_rules_local", v,
                "merchant_key = ?", new String[]{merchantKey});
    }

    public void applyCachedAiCategory(Model.Txn txn) {
        if (txn == null || !"EXPENSE".equals(txn.kind) || !"misc".equals(txn.categoryId)) return;
        String suggestion = cachedAiCategory(txn.merchant);
        if (suggestion == null || "misc".equals(suggestion)) return;
        txn.categoryId = suggestion;
        suggestCategory(txn.id, suggestion);
    }

    public void applyAiCategoryToPendingMerchant(String merchant, String categoryId) {
        String key = MerchantMap.normalize(merchant);
        if (key.isEmpty()) return;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, merchant FROM txns WHERE is_deleted = 0 AND kind = 'EXPENSE' " +
                        "AND status = 'PENDING' AND category_id = 'misc'",
                null);
        List<Long> matches = new ArrayList<>();
        while (c.moveToNext()) {
            if (key.equals(MerchantMap.normalize(c.getString(1)))) matches.add(c.getLong(0));
        }
        c.close();
        for (Long id : matches) suggestCategory(id, categoryId);
    }

    private static ContentValues values(Model.Txn t) {
        ContentValues v = new ContentValues();
        v.put("amount_minor", t.amountMinor);
        v.put("currency", nz(t.currency, "OMR"));
        v.put("kind", nz(t.kind, "EXPENSE"));
        v.put("category_id", nz(t.categoryId, ""));
        v.put("merchant", nz(t.merchant, ""));
        v.put("note", nz(t.note, ""));
        v.put("at_millis", t.atMillis);
        v.put("sms_body", nz(t.smsBody, ""));
        v.put("sms_key", nz(t.smsKey, ""));
        v.put("status", nz(t.status, "POSTED"));
        v.put("last4", nz(t.last4, ""));
        v.put("client_id", nz(t.clientId, UUID.randomUUID().toString()));
        v.put("sync_state", nz(t.syncState, "DIRTY"));
        v.put("updated_at", t.updatedAt > 0 ? t.updatedAt : System.currentTimeMillis());
        v.put("is_deleted", t.deleted ? 1 : 0);
        return v;
    }

    private static Model.Txn read(Cursor c) {
        Model.Txn t = new Model.Txn();
        t.id = c.getLong(c.getColumnIndexOrThrow("id"));
        t.amountMinor = c.getLong(c.getColumnIndexOrThrow("amount_minor"));
        t.currency = nz(c.getString(c.getColumnIndexOrThrow("currency")), "OMR");
        t.kind = nz(c.getString(c.getColumnIndexOrThrow("kind")), "EXPENSE");
        t.categoryId = nz(c.getString(c.getColumnIndexOrThrow("category_id")), "");
        t.merchant = nz(c.getString(c.getColumnIndexOrThrow("merchant")), "");
        t.note = nz(c.getString(c.getColumnIndexOrThrow("note")), "");
        t.atMillis = c.getLong(c.getColumnIndexOrThrow("at_millis"));
        t.smsBody = nz(c.getString(c.getColumnIndexOrThrow("sms_body")), "");
        t.smsKey = nz(c.getString(c.getColumnIndexOrThrow("sms_key")), "");
        t.status = nz(c.getString(c.getColumnIndexOrThrow("status")), "POSTED");
        t.last4 = nz(c.getString(c.getColumnIndexOrThrow("last4")), "");
        t.clientId = nz(c.getString(c.getColumnIndexOrThrow("client_id")), "");
        t.syncState = nz(c.getString(c.getColumnIndexOrThrow("sync_state")), "DIRTY");
        t.updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"));
        t.deleted = c.getInt(c.getColumnIndexOrThrow("is_deleted")) == 1;
        return t;
    }

    // ---------------------------------------------------------------- totals

    public long sum(String kind, long from, long to) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COALESCE(SUM(amount_minor),0) FROM txns WHERE is_deleted = 0 AND kind = ? AND at_millis >= ? AND at_millis < ?",
                new String[]{kind, "" + from, "" + to});
        long v = c.moveToFirst() ? c.getLong(0) : 0;
        c.close();
        return v;
    }

    public int count(String kind, long from, long to) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM txns WHERE is_deleted = 0 AND kind = ? AND at_millis >= ? AND at_millis < ?",
                new String[]{kind, "" + from, "" + to});
        int v = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return v;
    }

    public int countAll() {
        return countAll(getReadableDatabase());
    }

    private static int countAll(SQLiteDatabase db) {
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM txns WHERE is_deleted = 0", null);
        int v = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return v;
    }

    public Model.Txn largestExpense(long from, long to) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM txns WHERE is_deleted = 0 AND kind = 'EXPENSE' AND at_millis >= ? AND at_millis < ? " +
                        "ORDER BY amount_minor DESC LIMIT 1",
                new String[]{"" + from, "" + to});
        Model.Txn t = c.moveToFirst() ? read(c) : null;
        c.close();
        return t;
    }

    public Map<String, Long> spendByCategory(long from, long to) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT category_id, SUM(amount_minor) AS s FROM txns " +
                        "WHERE is_deleted = 0 AND kind = 'EXPENSE' AND at_millis >= ? AND at_millis < ? " +
                        "GROUP BY category_id ORDER BY s DESC",
                new String[]{"" + from, "" + to});
        Map<String, Long> out = new LinkedHashMap<>();
        while (c.moveToNext()) {
            out.put(nz(c.getString(0), ""), c.getLong(1));
        }
        c.close();
        return out;
    }

    public Map<String, Long> spendByGroup(long from, long to) {
        Map<String, Long> byCategory = spendByCategory(from, to);
        Map<String, Long> folded = new LinkedHashMap<>();
        for (Cats.Group g : Cats.groups()) {
            long total = 0;
            for (String id : Cats.members(g.id)) {
                Long v = byCategory.get(id);
                if (v != null) total += v;
            }
            if (total != 0) folded.put(g.id, total);
        }
        List<Map.Entry<String, Long>> entries = new ArrayList<>(folded.entrySet());
        entries.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        Map<String, Long> out = new LinkedHashMap<>();
        for (Map.Entry<String, Long> e : entries) out.put(e.getKey(), e.getValue());
        return out;
    }

    public int postCategorizedPending() {
        return postCategorizedPending(getWritableDatabase());
    }

    public int reviewCount() {
        long now = System.currentTimeMillis();
        long from = Dates.startOfCycle(intSetting("cycleStartDay", 22), now);
        long to = Dates.endOfCycle(intSetting("cycleStartDay", 22), now);
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM txns WHERE is_deleted = 0 AND at_millis >= ? AND at_millis < ? AND " +
                        "(status = 'PENDING' OR (kind = 'EXPENSE' " +
                        "AND (category_id IS NULL OR category_id = '' OR category_id = 'misc')))",
                new String[]{"" + from, "" + to});
        int v = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return v;
    }

    public boolean hasSmsKey(String key) {
        if (key == null || key.isEmpty()) return false;
        Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM txns WHERE is_deleted = 0 AND sms_key = ? LIMIT 1",
                new String[]{key});
        boolean v = c.moveToFirst();
        c.close();
        return v;
    }

    public boolean duplicateRecent(long amountMinor, String kind, String last4, long at) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM txns WHERE is_deleted = 0 AND kind = ? AND ABS(amount_minor) = ? AND " +
                        "COALESCE(last4,'') = ? AND ABS(at_millis - ?) < 86400000 LIMIT 1",
                new String[]{nz(kind, "EXPENSE"), "" + Math.abs(amountMinor), nz(last4, ""), "" + at});
        boolean v = c.moveToFirst();
        c.close();
        return v;
    }

    // ---------------------------------------------------------------- categories and budgets

    public List<Model.Category> categories() {
        Cursor c = getReadableDatabase().rawQuery("SELECT * FROM categories ORDER BY rowid", null);
        List<Model.Category> out = new ArrayList<>();
        while (c.moveToNext()) {
            Model.Category k = new Model.Category();
            k.id = c.getString(c.getColumnIndexOrThrow("id"));
            k.nameEn = c.getString(c.getColumnIndexOrThrow("name_en"));
            k.nameAr = c.getString(c.getColumnIndexOrThrow("name_ar"));
            k.emoji = c.getString(c.getColumnIndexOrThrow("emoji"));
            k.parentId = nz(c.getString(c.getColumnIndexOrThrow("parent_id")), "");
            k.builtin = c.getInt(c.getColumnIndexOrThrow("builtin")) == 1;
            k.tint = c.getInt(c.getColumnIndexOrThrow("tint"));
            out.add(k);
        }
        c.close();
        return out;
    }

    public Model.Category category(String id) {
        if (id == null || id.isEmpty()) return null;
        Cursor c = getReadableDatabase().rawQuery("SELECT * FROM categories WHERE id = ?",
                new String[]{id});
        Model.Category k = null;
        if (c.moveToFirst()) {
            k = new Model.Category();
            k.id = c.getString(c.getColumnIndexOrThrow("id"));
            k.nameEn = c.getString(c.getColumnIndexOrThrow("name_en"));
            k.nameAr = c.getString(c.getColumnIndexOrThrow("name_ar"));
            k.emoji = c.getString(c.getColumnIndexOrThrow("emoji"));
            k.parentId = nz(c.getString(c.getColumnIndexOrThrow("parent_id")), "");
            k.builtin = c.getInt(c.getColumnIndexOrThrow("builtin")) == 1;
            k.tint = c.getInt(c.getColumnIndexOrThrow("tint"));
        }
        c.close();
        return k;
    }

    public String categoryName(String id, boolean arabic) {
        Model.Category k = category(id);
        if (k == null) return "";
        return arabic ? k.nameAr : k.nameEn;
    }

    public long budget(String categoryId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT limit_minor FROM budgets WHERE category_id = ?",
                new String[]{nz(categoryId, "")});
        long v = c.moveToFirst() ? c.getLong(0) : 0;
        c.close();
        return v;
    }

    public void setBudget(String categoryId, long limitMinor) {
        setBudget(getWritableDatabase(), categoryId, limitMinor);
    }

    private static void setBudget(SQLiteDatabase db, String categoryId, long limitMinor) {
        ContentValues v = new ContentValues();
        v.put("category_id", nz(categoryId, ""));
        v.put("limit_minor", limitMinor);
        v.put("updated_at", System.currentTimeMillis());
        v.put("sync_state", "DIRTY");
        db.insertWithOnConflict("budgets", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public Map<String, Long> budgets() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT category_id, limit_minor FROM budgets ORDER BY limit_minor DESC", null);
        Map<String, Long> out = new LinkedHashMap<>();
        while (c.moveToNext()) out.put(nz(c.getString(0), ""), c.getLong(1));
        c.close();
        return out;
    }

    // ---------------------------------------------------------------- settings

    public String setting(String key, String def) {
        Cursor c = getReadableDatabase().rawQuery("SELECT value FROM settings WHERE key = ?",
                new String[]{key});
        String v = c.moveToFirst() ? c.getString(0) : def;
        c.close();
        return v == null ? def : v;
    }

    public int intSetting(String key, int def) {
        return intSetting(getReadableDatabase(), key, def);
    }

    private static int intSetting(SQLiteDatabase db, String key, int def) {
        Cursor c = db.rawQuery("SELECT value FROM settings WHERE key = ?", new String[]{key});
        String v = c.moveToFirst() ? c.getString(0) : null;
        c.close();
        try {
            return v == null ? def : Integer.parseInt(v);
        } catch (Exception e) {
            return def;
        }
    }

    public long longSetting(String key, long def) {
        try {
            return Long.parseLong(setting(key, "" + def));
        } catch (Exception e) {
            return def;
        }
    }

    public void setSetting(String key, String value) {
        setSetting(getWritableDatabase(), key, value);
    }

    private static void setSetting(SQLiteDatabase db, String key, String value) {
        ContentValues v = new ContentValues();
        v.put("key", key);
        v.put("value", value);
        v.put("updated_at", System.currentTimeMillis());
        v.put("sync_state", isCloudSetting(key) ? "DIRTY" : "LOCAL");
        db.insertWithOnConflict("settings", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    private static boolean isCloudSetting(String key) {
        return "currency".equals(key) || "cycleStartDay".equals(key)
                || "salaryDay".equals(key) || "salaryMinor".equals(key);
    }

    public List<CloudSetting> cloudSettings() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT key,value,updated_at,sync_state FROM settings " +
                        "WHERE key IN ('currency','cycleStartDay','salaryDay','salaryMinor')",
                null);
        List<CloudSetting> out = new ArrayList<>();
        while (c.moveToNext()) out.add(new CloudSetting(c.getString(0), c.getString(1),
                c.getLong(2), nz(c.getString(3), "SYNCED")));
        c.close();
        return out;
    }

    public CloudSetting cloudSetting(String key) {
        if (!isCloudSetting(key)) return null;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT key,value,updated_at,sync_state FROM settings WHERE key = ?",
                new String[]{key});
        CloudSetting row = c.moveToFirst() ? new CloudSetting(c.getString(0), c.getString(1),
                c.getLong(2), nz(c.getString(3), "SYNCED")) : null;
        c.close();
        return row;
    }

    public void mergeCloudSetting(String key, String value, long updatedAt) {
        if (!isCloudSetting(key)) return;
        ContentValues v = new ContentValues();
        v.put("key", key);
        v.put("value", value);
        v.put("updated_at", updatedAt);
        v.put("sync_state", "SYNCED");
        getWritableDatabase().insertWithOnConflict("settings", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void markCloudSettingSynced(String key) {
        if (!isCloudSetting(key)) return;
        ContentValues v = new ContentValues();
        v.put("sync_state", "SYNCED");
        getWritableDatabase().update("settings", v, "key = ?", new String[]{key});
    }

    public List<CloudBudget> cloudBudgets() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT category_id,limit_minor,updated_at,sync_state FROM budgets", null);
        List<CloudBudget> out = new ArrayList<>();
        while (c.moveToNext()) out.add(new CloudBudget(nz(c.getString(0), ""), c.getLong(1),
                c.getLong(2), nz(c.getString(3), "SYNCED")));
        c.close();
        return out;
    }

    public CloudBudget cloudBudget(String categoryId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT category_id,limit_minor,updated_at,sync_state FROM budgets WHERE category_id = ?",
                new String[]{nz(categoryId, "")});
        CloudBudget row = c.moveToFirst() ? new CloudBudget(nz(c.getString(0), ""), c.getLong(1),
                c.getLong(2), nz(c.getString(3), "SYNCED")) : null;
        c.close();
        return row;
    }

    public void mergeCloudBudget(String categoryId, long limitMinor, long updatedAt) {
        ContentValues v = new ContentValues();
        v.put("category_id", nz(categoryId, ""));
        v.put("limit_minor", limitMinor);
        v.put("updated_at", updatedAt);
        v.put("sync_state", "SYNCED");
        getWritableDatabase().insertWithOnConflict("budgets", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void markCloudBudgetSynced(String categoryId) {
        ContentValues v = new ContentValues();
        v.put("sync_state", "SYNCED");
        getWritableDatabase().update("budgets", v, "category_id = ?", new String[]{nz(categoryId, "")});
    }

    public int deleteSampleData() {
        SQLiteDatabase db = getWritableDatabase();
        Cursor c = db.rawQuery("SELECT client_id FROM txns WHERE is_deleted = 0 AND is_sample = 1", null);
        int removed = c.getCount();
        List<String> clients = new ArrayList<>();
        while (c.moveToNext()) {
            String clientId = c.getString(0);
            if (clientId != null && !clientId.isEmpty()) clients.add(clientId);
        }
        c.close();
        if (removed == 0) return 0;

        for (String clientId : clients) {
            ContentValues op = new ContentValues();
            op.put("client_id", clientId);
            db.insertWithOnConflict("cloud_deletes", null, op, SQLiteDatabase.CONFLICT_REPLACE);
        }
        ContentValues v = new ContentValues();
        v.put("is_deleted", 1);
        v.put("sync_state", "DIRTY");
        v.put("updated_at", System.currentTimeMillis());
        db.update("txns", v, "is_deleted = 0 AND is_sample = 1", null);
        return removed;
    }

    private static String nz(String s, String def) {
        return s == null ? def : s;
    }
}
