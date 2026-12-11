package com.elmlfo.kilik;

import android.app.ActivityManager;
import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

/** Uygulamanın indirdiği yapay zekâ modelleri ve telefonun güç seviyesi. */
public final class Models {
    private Models() {}

    public static final class M {
        public final String key, file, tag, title;
        public final long approx;   // yaklaşık boyut (gerçeği indirirken öğrenilir)
        public final boolean hd;    // sadece HD paketinde mi
        M(String key, String file, String tag, String title, long approx, boolean hd) {
            this.key = key; this.file = file; this.tag = tag; this.title = title; this.approx = approx; this.hd = hd;
        }
        public String[] urls() {
            return new String[]{
                    "https://github.com/facefusion/facefusion-assets/releases/download/" + tag + "/" + file,
                    "https://huggingface.co/facefusion/" + tag + "/resolve/main/" + file
            };
        }
    }

    private static final long MB = 1024L * 1024L;

    /** İniş sırası önemli: önce küçük yüz bulucu (rehberli çekim hemen çalışsın), sonra çekirdek, en son HD. */
    public static final M[] ALL = {
            new M("det", "yoloface_8n.onnx", "models-3.0.0", "Yüz bulucu", 12 * MB, false),
            new M("rec", "arcface_w600k_r50.onnx", "models-3.0.0", "Yüz tanıma", 166 * MB, false),
            new M("swap", "hyperswap_1b_256.onnx", "models-3.3.0", "Yüz değiştirici", 380 * MB, false),
            new M("enh", "gfpgan_1.4.onnx", "models-3.0.0", "HD netleştirici", 325 * MB, true),
    };

    public static File dir(Context c) {
        File d = new File(c.getFilesDir(), "models");
        d.mkdirs();
        return d;
    }

    public static File file(Context c, String key) {
        for (M m : ALL) if (m.key.equals(key)) return new File(dir(c), m.file);
        return null;
    }

    public static boolean ready(Context c, String key) {
        File f = file(c, key);
        return f != null && f.exists() && f.length() > 1024;
    }

    public static boolean coreReady(Context c) {
        return ready(c, "det") && ready(c, "rec") && ready(c, "swap");
    }

    /** Telefona göre: "hd" (6 GB+ RAM), "orta" (4–6 GB), "hafif" (4 GB altı). */
    public static String tier(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        double gb = mi.totalMem / 1024.0 / 1024.0 / 1024.0;
        if (gb >= 5.5) return "hd";
        if (gb >= 3.5) return "orta";
        return "hafif";
    }

    public static boolean wantsHd(Context c) {
        return !"hafif".equals(tier(c));
    }

    public static JSONObject status(Context c) {
        JSONObject o = new JSONObject();
        try {
            JSONArray a = new JSONArray();
            for (M m : ALL) {
                if (m.hd && !wantsHd(c)) continue;
                File f = new File(dir(c), m.file);
                File p = new File(dir(c), m.file + ".part");
                JSONObject j = new JSONObject();
                j.put("key", m.key);
                j.put("title", m.title);
                j.put("ready", f.exists());
                j.put("have", f.exists() ? f.length() : p.length());
                j.put("size", ModelService.knownSize(c, m));
                j.put("hd", m.hd);
                a.put(j);
            }
            o.put("models", a);
            o.put("core", coreReady(c));
            o.put("hd", ready(c, "enh"));
            o.put("tier", tier(c));
            o.put("running", ModelService.running);
            o.put("error", ModelService.lastError == null ? JSONObject.NULL : ModelService.lastError);
        } catch (Exception ignored) {
        }
        return o;
    }
}
