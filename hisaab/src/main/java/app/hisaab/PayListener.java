package app.hisaab;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** Reads payment notifications from PhonePe and slice. Nothing else is looked at. */
public class PayListener extends NotificationListenerService {

    @Override
    public void onListenerConnected() {
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active != null) for (StatusBarNotification s : active) handle(s);
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        handle(sbn);
    }

    private void handle(StatusBarNotification sbn) {
        if (sbn == null || !Ingest.isWatchedApp(sbn.getPackageName())) return;
        Notification n = sbn.getNotification();
        if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        Bundle x = n.extras;
        if (x == null) return;
        CharSequence title = x.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence big = x.getCharSequence(Notification.EXTRA_BIG_TEXT);
        CharSequence text = big != null ? big : x.getCharSequence(Notification.EXTRA_TEXT);
        String all = (title == null ? "" : title + ". ") + (text == null ? "" : text);
        if (all.trim().isEmpty()) return;
        String pkg = sbn.getPackageName();
        long ts = sbn.getPostTime();
        new Thread(() -> Ingest.add(getApplicationContext(), "app:" + pkg, pkg, all, ts, true)).start();
    }
}
