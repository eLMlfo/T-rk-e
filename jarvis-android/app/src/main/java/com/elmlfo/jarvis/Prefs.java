package com.elmlfo.jarvis;

import android.content.Context;
import android.content.SharedPreferences;

/** Ayarlar telefonda kalır; Gemini anahtarı hiçbir yere gönderilmez, yalnız Google'a istek atılırken kullanılır. */
final class Prefs {
    private Prefs() {}

    static SharedPreferences p(Context c) { return c.getSharedPreferences("jarvis", Context.MODE_PRIVATE); }

    static String key(Context c) { return p(c).getString("key", "").trim(); }
    static String model(Context c) { return p(c).getString("model", "").trim(); }
    static String beyinUrl(Context c) { return p(c).getString("beyin_url", "").trim(); }
    static String beyinPass(Context c) { return p(c).getString("beyin_pass", "").trim(); }
    static boolean readIncoming(Context c) { return p(c).getBoolean("read_incoming", true); }
    static boolean confirmSend(Context c) { return p(c).getBoolean("confirm_send", false); }
    static String notes(Context c) { return p(c).getString("notes", ""); }

    static void addNote(Context c, String note) {
        String old = notes(c);
        String all = (old.isEmpty() ? "" : old + "\n") + note;
        if (all.length() > 3000) all = all.substring(all.length() - 3000);
        p(c).edit().putString("notes", all).apply();
    }

    /** Mesajlarını dinlediğimiz uygulamalar. */
    static boolean watched(String pkg) {
        switch (pkg) {
            case "com.whatsapp":
            case "com.whatsapp.w4b":
            case "org.telegram.messenger":
            case "com.google.android.apps.messaging":
            case "com.android.mms":
            case "com.samsung.android.messaging":
            case "com.transsion.messaging":
            case "com.instagram.android":
                return true;
            default:
                return false;
        }
    }

    static String appName(String pkg) {
        switch (pkg) {
            case "com.whatsapp": return "WhatsApp";
            case "com.whatsapp.w4b": return "WhatsApp Business";
            case "org.telegram.messenger": return "Telegram";
            case "com.instagram.android": return "Instagram";
            default: return "SMS";
        }
    }
}
