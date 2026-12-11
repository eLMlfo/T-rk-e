package com.elmlfo.kilik;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.provider.Settings;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Cloudflare'deki ücretsiz üretim sunucusu.
 *  fast: sadece yazı gider (yüz telefondan çıkmaz)
 *  ref : yüz fotoğrafı referans olarak gider → sahne baştan senin yüz yapınla çizilir (Süper benzerlik)
 *  edit: yüz + seçtiğin fotoğraf gider → fotoğraftaki kişi senin kafa/yüz yapınla yeniden çizilir
 */
public final class Generator {
    private Generator() {}

    static final String URL_GEN = "https://kilik-uret.oneopen773.workers.dev/uret";
    static final String KEY = "iqhuxk1TyExrX_6nPbFiV3XXFzZHr5Ec";

    public static String generate(Context c, String id, String prompt, String look) throws Exception {
        JSONObject req = new JSONObject();
        req.put("mode", "fast");
        req.put("prompt", prompt);
        req.put("look", look);
        return call(c, req, "gen_" + id + ".jpg");
    }

    public static String reference(Context c, String id, String prompt) throws Exception {
        JSONObject req = new JSONObject();
        req.put("mode", "ref");
        req.put("prompt", prompt);
        req.put("face", faceB64(c));
        return call(c, req, "gen_" + id + ".jpg");
    }

    public static String edit(Context c, String id, Bitmap target) throws Exception {
        JSONObject req = new JSONObject();
        req.put("mode", "edit");
        req.put("face", faceB64(c));
        Bitmap small = fit(target, 496);
        req.put("target", b64(small));
        float r = (float) target.getWidth() / target.getHeight();
        int w = r >= 1 ? 1024 : Math.round(1024 * r), h = r >= 1 ? Math.round(1024 / r) : 1024;
        req.put("w", w);
        req.put("h", h);
        if (small != target) small.recycle();
        return call(c, req, "base_" + id + ".jpg");
    }

    /** Referans yüz: profil oluştururken kaydedilen baş fotoğrafı (yoksa küçük profil resmi). */
    private static String faceB64(Context c) throws Exception {
        File f = new File(Store.pub(c), "ref.jpg");
        if (!f.exists()) f = new File(Store.pub(c), "profile.jpg");
        if (!f.exists()) throw new FaceEngine.UserError("Önce yüzünü ekle.");
        Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath());
        Bitmap s = fit(b, 496);
        String r = b64(s);
        if (s != b) s.recycle();
        b.recycle();
        return r;
    }

    static Bitmap fit(Bitmap b, int max) {
        int m = Math.max(b.getWidth(), b.getHeight());
        if (m <= max) return b;
        float r = (float) max / m;
        return Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * r)), Math.max(1, Math.round(b.getHeight() * r)), true);
    }

    private static String b64(Bitmap b) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 92, o);
        return Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
    }

    private static String call(Context c, JSONObject req, String outName) throws Exception {
        String dev = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
        req.put("device", dev == null ? "x" : dev);
        int st;
        String body;
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(URL_GEN).openConnection();
            h.setConnectTimeout(20000);
            h.setReadTimeout(150000);
            h.setDoOutput(true);
            h.setRequestMethod("POST");
            h.setRequestProperty("content-type", "application/json");
            h.setRequestProperty("x-kilik", KEY);
            try (OutputStream o = h.getOutputStream()) { o.write(req.toString().getBytes(StandardCharsets.UTF_8)); }
            st = h.getResponseCode();
            InputStream in = st >= 400 ? h.getErrorStream() : h.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            int n;
            while (in != null && (n = in.read(buf)) > 0) b.write(buf, 0, n);
            body = b.toString("UTF-8");
            h.disconnect();
        } catch (Exception e) {
            throw new FaceEngine.UserError("Üretim için internet gerekiyor. Bağlanınca tekrar dene.");
        }
        JSONObject r;
        try { r = new JSONObject(body); } catch (Exception e) { throw new FaceEngine.UserError("Sunucu yanıt vermedi (" + st + "), birazdan tekrar dene."); }
        if (!r.optBoolean("ok")) {
            FaceEngine.UserError ue = new FaceEngine.UserError(r.optString("tr", "Üretilemedi, tekrar dene."));
            if (r.optBoolean("limit")) throw new LimitError(ue.getMessage());
            throw ue;
        }
        byte[] img = Base64.decode(r.getString("image"), Base64.DEFAULT);
        Bitmap bm = BitmapFactory.decodeByteArray(img, 0, img.length);
        if (bm == null) throw new FaceEngine.UserError("Üretilen görsel açılamadı, tekrar dene.");
        Store.writeJpeg(bm, new File(Store.pub(c), outName), 95);
        bm.recycle();
        if (r.has("left")) Events.emit("left", String.valueOf(r.optInt("left")));
        return outName;
    }

    /** Günlük ücretsiz hak bitti. */
    public static final class LimitError extends FaceEngine.UserError {
        public LimitError(String m) { super(m); }
    }
}
