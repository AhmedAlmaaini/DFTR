package om.dftr;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

/** Saves bank alerts as they arrive, but only when the user switched SMS import on. */
public class SmsReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;

        Db db = new Db(context);
        try {
            if (!"1".equals(db.setting("smsEnabled", "0"))) return;

            SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
            if (parts == null || parts.length == 0) return;

            StringBuilder body = new StringBuilder();
            String sender = null;
            long at = 0;
            for (SmsMessage m : parts) {
                if (m == null) continue;
                if (sender == null) sender = m.getOriginatingAddress();
                if (at == 0) at = m.getTimestampMillis();
                body.append(m.getMessageBody());
            }

            Model.Txn t = SmsParser.parse(body.toString(), sender, at);
            if (t != null) Inbox.store(context, db, t);
        } finally {
            db.close();
        }
    }
}
