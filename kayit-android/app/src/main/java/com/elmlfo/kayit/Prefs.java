package com.elmlfo.kayit;

import android.content.Context;
import android.content.SharedPreferences;

/** Kayıt ayarları. Ayna: hem Java hem arayüz aynı değerleri okur. */
public final class Prefs {
    private Prefs() {}

    public static SharedPreferences get(Context c) {
        return c.getSharedPreferences("kayit", Context.MODE_PRIVATE);
    }

    // Kalite: "UHD" (4K), "FHD" (1080p, varsayılan), "HD" (720p)
    public static String quality(Context c) { return get(c).getString("quality", "FHD"); }
    public static boolean back(Context c) { return get(c).getBoolean("back", true); }
    public static boolean audio(Context c) { return get(c).getBoolean("audio", true); }
    // Döngü parça süresi (dk). 0 = bölme (tek dosya).
    public static int segMin(Context c) { return get(c).getInt("segMin", 5); }
    // En fazla saklanacak toplam klip boyutu (GB). Aşınca en eski silinir.
    public static int capGb(Context c) { return get(c).getInt("capGb", 8); }
    // Depolama dolunca en eskiyi otomatik sil
    public static boolean loop(Context c) { return get(c).getBoolean("loop", true); }
    // Açılışta otomatik kayda başla
    public static boolean autoStart(Context c) { return get(c).getBoolean("autoStart", false); }
    // Telefon açılınca otomatik başla (boot)
    public static boolean onBoot(Context c) { return get(c).getBoolean("onBoot", false); }
}
