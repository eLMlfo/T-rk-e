package com.elmlfo.ekip;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.net.Uri;

import org.json.JSONObject;

/** Bildirimler: her türün kendi sesi, rengi ve hızlı butonları var. */
public class Notif {
    static final String CH_SIRA = "n_sira", CH_KOD = "n_kod", CH_PAKET = "n_paket", CH_MESAJ = "n_mesaj", CH_SOS = "n_sos";
    static final String KEY_TXT = "txt";

    static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        for (String old : new String[]{"mesaj", "sira_alarm"}) {
            try { nm.deleteNotificationChannel(old); } catch (Exception ignored) {}
        }
        mk(c, nm, CH_SIRA, "📲 AVM sıra alarmı", R.raw.s_sira, true, new long[]{0, 500, 250, 500, 250, 500}, 0xFFF59E0B);
        mk(c, nm, CH_KOD, "🔑 Kod istekleri", R.raw.s_kod, false, new long[]{0, 200, 120, 200, 120, 400}, 0xFFF59E0B);
        mk(c, nm, CH_PAKET, "📦 Paket ve sıra", R.raw.s_paket, false, new long[]{0, 250, 150, 250}, 0xFF12B76A);
        mk(c, nm, CH_MESAJ, "💬 Mesajlar", R.raw.s_mesaj, false, new long[]{0, 120, 80, 120}, 0xFF2F6BFF);
        mk(c, nm, CH_SOS, "🆘 Acil durum", R.raw.s_sos, true, new long[]{0, 800, 200, 800, 200, 800, 200, 800}, 0xFFF04438);
    }

    private static void mk(Context c, NotificationManager nm, String id, String name, int raw, boolean alarm, long[] vib, int color) {
        NotificationChannel ch = new NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH);
        Uri u = Uri.parse("android.resource://" + c.getPackageName() + "/" + raw);
        ch.setSound(u, new AudioAttributes.Builder()
                .setUsage(alarm ? AudioAttributes.USAGE_ALARM : AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        ch.enableVibration(true);
        ch.setVibrationPattern(vib);
        ch.enableLights(true);
        ch.setLightColor(color);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        if (alarm) ch.setBypassDnd(true);
        nm.createNotificationChannel(ch);
    }

    private static PendingIntent open(Context c, String tab, int rq) {
        Intent i = new Intent(c, MainActivity.class);
        i.putExtra("tab", tab);
        i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, rq, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static PendingIntent act(Context c, String action, int nid, int k, JSONObject e, boolean mutable) {
        Intent i = new Intent(c, ActionReceiver.class);
        i.setAction("ekip." + action);
        i.putExtra("nid", nid);
        i.putExtra("from", e.optInt("from_id", 0));
        i.putExtra("target", e.optInt("target_id", 0));
        i.putExtra("ref", e.optInt("ref", 0));
        i.putExtra("text", e.optString("text"));
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | (mutable ? PendingIntent.FLAG_MUTABLE : PendingIntent.FLAG_IMMUTABLE);
        return PendingIntent.getBroadcast(c, nid * 10 + k, i, fl);
    }

    private static Notification.Action reply(Context c, String action, String label, String hint, int nid, JSONObject e) {
        RemoteInput ri = new RemoteInput.Builder(KEY_TXT).setLabel(hint).build();
        return new Notification.Action.Builder(null, label, act(c, action, nid, 1, e, true))
                .addRemoteInput(ri).setAllowGeneratedReplies(false).build();
    }

    /** Sunucudan gelen bir olayı bildirime çevir. */
    static void show(Context c, JSONObject e, int nid) {
        String type = e.optString("type");
        String text = e.optString("text");
        String ch, title, tab;
        int color;
        boolean insistent = false;
        Notification.Builder b;
        switch (type) {
            case "queue":
                ch = CH_SIRA; title = "📲 SIRA İSTEĞİ"; tab = "sira"; color = 0xFFF59E0B; insistent = true;
                b = new Notification.Builder(c, ch).addAction(new Notification.Action.Builder(null, "✅ Sıraya aldım", act(c, "queue_ok", nid, 2, e, false)).build());
                break;
            case "queue_ok":
                ch = CH_PAKET; title = "✅ Sıraya alındın"; tab = "sira"; color = 0xFF12B76A;
                b = new Notification.Builder(c, ch);
                break;
            case "code_req":
                ch = CH_KOD; title = "🔑 KOD İSTENİYOR"; tab = "sohbet"; color = 0xFFF59E0B;
                b = new Notification.Builder(c, ch).addAction(reply(c, "reply_code", "🔑 Kodu yaz", "Gelen kodu yaz", nid, e));
                break;
            case "code": {
                ch = CH_KOD; title = "🔑 Kod geldi"; tab = "sohbet"; color = 0xFF12B76A;
                b = new Notification.Builder(c, ch);
                int k = text.lastIndexOf(": ");
                if (k > 0) b.addAction(new Notification.Action.Builder(null, "📋 Kopyala: " + text.substring(k + 2), act(c, "copy", nid, 3, e, false)).build());
                break;
            }
            case "chat":
                ch = CH_MESAJ; title = "💬 Yeni mesaj"; tab = "sohbet"; color = 0xFF2F6BFF;
                b = new Notification.Builder(c, ch).addAction(reply(c, "reply_chat", "↩️ Cevapla", "Mesaj yaz…", nid, e));
                break;
            case "sos":
                ch = CH_SOS; title = "🆘 ACİL DURUM"; tab = "harita"; color = 0xFFF04438; insistent = true;
                b = new Notification.Builder(c, ch);
                break;
            default:
                ch = CH_PAKET; title = "📦 Paket"; tab = "paket"; color = 0xFF12B76A;
                b = new Notification.Builder(c, ch);
        }
        b.setSmallIcon(R.drawable.ic_stat)
                .setColor(color)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text).setBigContentTitle(title))
                .setAutoCancel(true)
                .setShowWhen(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(insistent ? Notification.CATEGORY_ALARM : Notification.CATEGORY_MESSAGE)
                .setContentIntent(open(c, tab, nid * 10));
        Notification n = b.build();
        if (insistent) n.flags |= Notification.FLAG_INSISTENT; // açılana kadar çalmaya devam eder
        try {
            c.getSystemService(NotificationManager.class).notify(nid, n);
        } catch (SecurityException ignored) {
        }
    }

    /** Hızlı butona basıldıktan sonra bildirimi "gönderildi" haline getir. */
    static void done(Context c, int nid, String title, String text) {
        Notification n = new Notification.Builder(c, CH_MESAJ)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFF12B76A)
                .setContentTitle(title)
                .setContentText(text)
                .setTimeoutAfter(5000)
                .setOnlyAlertOnce(true)
                .build();
        try {
            c.getSystemService(NotificationManager.class).notify(nid, n);
        } catch (SecurityException ignored) {
        }
    }
}
