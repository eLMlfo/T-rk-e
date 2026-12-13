package com.elmlfo.jarvis;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** WhatsApp, SMS ve benzeri bildirimleri okur; cevap düğmesi varsa saklar. */
public class NotifListener extends NotificationListenerService {

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try { handle(sbn); } catch (Exception e) { JLog.add("Bildirim okunamadı: " + e.getMessage()); }
    }

    private void handle(StatusBarNotification sbn) {
        String pkg = sbn.getPackageName();
        if (!Prefs.watched(pkg)) return;
        Notification n = sbn.getNotification();
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        Bundle ex = n.extras;
        CharSequence title = ex.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = ex.getCharSequence(Notification.EXTRA_TEXT);
        Parcelable[] arr = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (arr != null && arr.length > 0 && arr[arr.length - 1] instanceof Bundle) {
            Bundle last = (Bundle) arr[arr.length - 1];
            CharSequence t = last.getCharSequence("text");
            CharSequence s = last.getCharSequence("sender");
            if (t != null) text = t;
            if (s != null && title != null && ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)) title = title + " / " + s;
        }
        if (title == null || text == null) return;
        String ti = title.toString().trim(), tx = text.toString().trim();
        if (ti.equalsIgnoreCase("WhatsApp") || ti.equalsIgnoreCase("WhatsApp Business")) return;
        if (tx.matches("(?i)\\d+ (yeni )?mesaj.*") || tx.matches("(?i)\\d+ new messages?.*")) return;

        PendingIntent pi = null;
        RemoteInput[] ri = null;
        if (n.actions != null) {
            for (Notification.Action a : n.actions) {
                RemoteInput[] r = a.getRemoteInputs();
                if (r != null && r.length > 0) { pi = a.actionIntent; ri = r; break; }
            }
        }
        if (pi == null) {
            for (Notification.Action a : new Notification.WearableExtender(n).getActions()) {
                RemoteInput[] r = a.getRemoteInputs();
                if (r != null && r.length > 0) { pi = a.actionIntent; ri = r; break; }
            }
        }
        Inbox.Msg m = Inbox.add(pkg, sbn.getKey(), ti, tx, pi, ri);
        if (m == null) return;
        JLog.add(Prefs.appName(pkg) + " · " + ti + ": " + tx);
        JarvisService s = JarvisService.instance;
        if (s != null) s.onIncoming(m);
    }
}
