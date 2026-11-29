package app.hisaab;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

/** Catches bank debit SMS as they arrive, including UPI payments made from PhonePe. */
public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null || parts.length == 0) return;
        String from = parts[0].getOriginatingAddress();
        if (!Ingest.isBankSender(from)) return;
        StringBuilder body = new StringBuilder();
        for (SmsMessage p : parts) body.append(p.getMessageBody());
        long ts = parts[0].getTimestampMillis();
        if (ts <= 0) ts = System.currentTimeMillis();
        final long when = ts;
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                Ingest.add(c, "sms", from, body.toString(), when, true);
            } finally {
                pending.finish();
            }
        }).start();
    }
}
