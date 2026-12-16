package om.dftr;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

/** Reads the phone's inbox once and stores only rows that look like bank alerts. */
public final class Inbox {
    private Inbox() {}

    public static int scan(Context context, Db db) {
        int imported = 0;
        int pending = 0;
        Cursor c = context.getContentResolver().query(
                Uri.parse("content://sms/inbox"),
                new String[]{"address", "body", "date"},
                null, null, "date DESC LIMIT 2000");
        if (c == null) return 0;
        try {
            while (c.moveToNext()) {
                String address = c.getString(0);
                String body = c.getString(1);
                long date = c.getLong(2);
                Model.Txn t = SmsParser.parse(body, address, date);
                if (t == null || !store(context, db, t)) continue;
                imported++;
                if ("PENDING".equals(t.status)) pending++;
            }
        } finally {
            c.close();
        }
        db.postCategorizedPending();
        return imported;
    }

    /** Returns false when the message is already stored or duplicates a very recent row. */
    public static boolean store(Context context, Db db, Model.Txn t) {
        if (t.smsKey != null && !t.smsKey.isEmpty() && db.hasSmsKey(t.smsKey)) return false;
        if (db.duplicateRecent(t.amountMinor, t.kind, t.last4, t.atMillis)) return false;
        db.insertTxn(t);
        db.applyMerchantRule(t);
        if ("1".equals(db.setting("cloudAiEnabled", "0")) && "misc".equals(t.categoryId)) {
            db.applyCachedAiCategory(t);
        }
        if ("EXPENSE".equals(t.kind) && "misc".equals(t.categoryId)
                && "1".equals(db.setting("cloudAiEnabled", "0"))
                && CloudClient.configured(db) && CloudClient.signedIn(context)) {
            CloudAIWorker.enqueue(context);
        }
        if ("1".equals(db.setting("cloudSyncEnabled", "0"))
                && CloudClient.configured(db) && CloudClient.signedIn(context)) {
            CloudSyncWorker.enqueue(context);
        }
        return true;
    }
}
