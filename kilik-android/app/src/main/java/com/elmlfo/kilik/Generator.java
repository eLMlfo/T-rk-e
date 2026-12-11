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

/** "Yaz, üret": isteği Cloudflare'deki ücretsiz sunucuya gönderir, sahneyi alır. Yüz bu sunucuya gitmez. */
public final class Generator {
    private Generator() {}

    static final String URL_GEN = "https://kilik-uret.oneopen773.workers.dev/uret";
    static final String KEY = "iqhuxk1TyExrX_6nPbFiV3XXFzZHr5Ec";

    public static String generate(Context c, String id, String prompt, String look) throws Exception {
        JSONObject req = new JSONObject();
        req.put("prompt", prompt);
        req.put("look", look);
        String dev = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
        req.put("device", dev == null ? "x" : dev);

        HttpURLConnection h;
        int st;
        String body;
        try {
            h = (HttpURLConnection) new URL(URL_GEN).openConnection();
            h.setConnectTimeout(20000);
            h.setReadTimeout(120000);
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
            throw new FaceEngine.UserError("Sahne üretmek için internet gerekiyor. Bağlanınca tekrar dene.");
        }
        JSONObject r;
        try { r = new JSONObject(body); } catch (Exception e) { throw new FaceEngine.UserError("Sunucu yanıt vermedi (" + st + "), birazdan tekrar dene."); }
        if (!r.optBoolean("ok")) throw new FaceEngine.UserError(r.optString("tr", "Üretilemedi, tekrar dene."));
        byte[] img = Base64.decode(r.getString("image"), Base64.DEFAULT);
        Bitmap bm = BitmapFactory.decodeByteArray(img, 0, img.length);
        if (bm == null) throw new FaceEngine.UserError("Üretilen görsel açılamadı, tekrar dene.");
        String name = "gen_" + id + ".jpg";
        Store.writeJpeg(bm, new File(Store.pub(c), name), 95);
        bm.recycle();
        if (r.has("left")) Events.emit("left", String.valueOf(r.optInt("left")));
        return name;
    }
}
