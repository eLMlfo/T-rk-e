package com.elmlfo.ekip;

import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONObject;

/** Bildirimdeki butonlar: kodu yaz, cevapla, sıraya aldım, kopyala — uygulamayı açmadan. */
public class ActionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context ctx, final Intent in) {
        final String a = in.getAction() == null ? "" : in.getAction();
        final int nid = in.getIntExtra("nid", 0), from = in.getIntExtra("from", 0), target = in.getIntExtra("target", 0), ref = in.getIntExtra("ref", 0);
        final Handler main = new Handler(Looper.getMainLooper());

        if (a.endsWith(".copy")) {
            String t = in.getStringExtra("text");
            int k = t == null ? -1 : t.lastIndexOf(": ");
            final String code = k > 0 ? t.substring(k + 2) : t;
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("kod", code));
            Toast.makeText(ctx, "Kopyalandı: " + code, Toast.LENGTH_SHORT).show();
            Notif.done(ctx, nid, "📋 Kopyalandı", code + " — Fiyuu'ya yapıştır");
            return;
        }

        Bundle rb = RemoteInput.getResultsFromIntent(in);
        final String txt = rb != null && rb.getCharSequence(Notif.KEY_TXT) != null ? rb.getCharSequence(Notif.KEY_TXT).toString().trim() : "";
        final PendingResult pr = goAsync();
        new Thread(() -> {
            String title = "✓ Gönderildi", body = txt;
            try {
                JSONObject cfg = new JSONObject(ctx.getSharedPreferences(ShiftService.PREFS, Context.MODE_PRIVATE).getString("cfg", "{}"));
                String server = cfg.getString("server"), team = cfg.getString("team");
                int me = cfg.getInt("courier");
                JSONObject o = new JSONObject();
                if (a.endsWith(".queue_ok")) {
                    o.put("by", me);
                    ShiftService.httpTo(server, team, "PUT", "/api/queue/" + ref, o.toString());
                    title = "✅ Sıraya aldın";
                    body = "Haber gitti";
                } else if (a.endsWith(".reply_code")) {
                    if (txt.isEmpty()) throw new Exception("Kod boş");
                    o.put("from", me); o.put("to", from); o.put("kind", "code"); o.put("text", txt.replaceAll("\\s", "")); o.put("ref", ref);
                    ShiftService.httpTo(server, team, "POST", "/api/messages", o.toString());
                    title = "🔑 Kod gönderildi";
                } else if (a.endsWith(".reply_chat")) {
                    if (txt.isEmpty()) throw new Exception("Boş mesaj");
                    o.put("from", me); if (target != 0) o.put("to", from); o.put("text", txt);
                    ShiftService.httpTo(server, team, "POST", "/api/messages", o.toString());
                    title = "💬 Gönderildi";
                }
            } catch (Exception e) {
                title = "⚠️ Gönderilemedi";
                body = "İnternet yok gibi — uygulamayı aç";
            }
            final String t1 = title, b1 = body;
            main.post(() -> Notif.done(ctx, nid, t1, b1));
            pr.finish();
        }).start();
    }
}
