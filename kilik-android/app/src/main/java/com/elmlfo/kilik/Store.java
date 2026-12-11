package com.elmlfo.kilik;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;

import androidx.exifinterface.media.ExifInterface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** İşler (sıra), kullanıcı profili ve fotoğraf dosyaları. Basit JSON dosyaları. */
public final class Store {
    private Store() {}

    public static final int MAX_SIDE = 2048;

    public static File pub(Context c) {
        File d = new File(c.getFilesDir(), "pub");
        d.mkdirs();
        return d;
    }

    /* ---------- işler ---------- */
    private static File jobsFile(Context c) { return new File(c.getFilesDir(), "jobs.json"); }

    public static synchronized JSONArray jobs(Context c) {
        try {
            File f = jobsFile(c);
            if (!f.exists()) return new JSONArray();
            return new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public static synchronized void saveJobs(Context c, JSONArray a) {
        try {
            File tmp = new File(c.getFilesDir(), "jobs.json.tmp");
            Files.write(tmp.toPath(), a.toString().getBytes(StandardCharsets.UTF_8));
            tmp.renameTo(jobsFile(c));
        } catch (Exception ignored) {
        }
    }

    public static synchronized JSONObject add(Context c, JSONObject job) {
        JSONArray a = jobs(c);
        a.put(job);
        saveJobs(c, a);
        return job;
    }

    public static synchronized void update(Context c, String id, JSONObject patch) {
        try {
            JSONArray a = jobs(c);
            for (int i = 0; i < a.length(); i++) {
                JSONObject j = a.getJSONObject(i);
                if (id.equals(j.optString("id"))) {
                    java.util.Iterator<String> it = patch.keys();
                    while (it.hasNext()) { String k = it.next(); j.put(k, patch.get(k)); }
                }
            }
            saveJobs(c, a);
        } catch (Exception ignored) {
        }
    }

    public static synchronized JSONObject find(Context c, String id) {
        JSONArray a = jobs(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject j = a.optJSONObject(i);
            if (j != null && id.equals(j.optString("id"))) return j;
        }
        return null;
    }

    public static synchronized JSONObject nextWaiting(Context c) {
        JSONArray a = jobs(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject j = a.optJSONObject(i);
            if (j != null && ("bekliyor".equals(j.optString("status")) || "isleniyor".equals(j.optString("status")))) return j;
        }
        return null;
    }

    public static synchronized void remove(Context c, String id) {
        JSONArray a = jobs(c), b = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject j = a.optJSONObject(i);
            if (j == null) continue;
            if (id.equals(j.optString("id"))) {
                for (String k : new String[]{"input", "result", "base"}) {
                    String p = j.optString(k, "");
                    if (!p.isEmpty()) new File(pub(c), p).delete();
                }
            } else b.put(j);
        }
        saveJobs(c, b);
    }

    /* ---------- profil (kullanıcının yüzü) ---------- */
    private static File profileFile(Context c) { return new File(c.getFilesDir(), "profile.json"); }

    public static void saveProfile(Context c, float[] emb) throws Exception {
        JSONArray e = new JSONArray();
        for (float v : emb) e.put((double) v);
        JSONObject o = new JSONObject();
        o.put("emb", e);
        o.put("t", System.currentTimeMillis());
        Files.write(profileFile(c).toPath(), o.toString().getBytes(StandardCharsets.UTF_8));
    }

    public static float[] profile(Context c) {
        try {
            File f = profileFile(c);
            if (!f.exists()) return null;
            JSONObject o = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            JSONArray e = o.getJSONArray("emb");
            float[] r = new float[e.length()];
            for (int i = 0; i < r.length; i++) r[i] = (float) e.getDouble(i);
            return r;
        } catch (Exception ex) {
            return null;
        }
    }

    /* ---------- fotoğraflar ---------- */

    /** Galeriden gelen fotoğrafı döndürmesini düzeltip en fazla 2048 px olarak uygulamaya kopyalar. */
    public static String importImage(Context c, Uri uri, String prefix) throws Exception {
        int orient;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            orient = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception e) {
            orient = ExifInterface.ORIENTATION_NORMAL;
        }
        BitmapFactory.Options bo = new BitmapFactory.Options();
        bo.inJustDecodeBounds = true;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, bo); }
        int sample = 1;
        while (Math.max(bo.outWidth, bo.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        o2.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap b;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) { b = BitmapFactory.decodeStream(in, null, o2); }
        if (b == null) throw new FaceEngine.UserError("Bu fotoğraf açılamadı.");
        b = orient(b, orient);
        b = limit(b, MAX_SIDE);
        String name = prefix + "_" + System.currentTimeMillis() + ".jpg";
        writeJpeg(b, new File(pub(c), name), 94);
        b.recycle();
        return name;
    }

    static Bitmap limit(Bitmap b, int max) {
        int m = Math.max(b.getWidth(), b.getHeight());
        if (m <= max) return b;
        float r = (float) max / m;
        Bitmap s = Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * r), Math.round(b.getHeight() * r), true);
        if (s != b) b.recycle();
        return s;
    }

    private static Bitmap orient(Bitmap b, int o) {
        Matrix m = new Matrix();
        switch (o) {
            case ExifInterface.ORIENTATION_ROTATE_90: m.postRotate(90); break;
            case ExifInterface.ORIENTATION_ROTATE_180: m.postRotate(180); break;
            case ExifInterface.ORIENTATION_ROTATE_270: m.postRotate(270); break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: m.postScale(1, -1); break;
            case ExifInterface.ORIENTATION_TRANSPOSE: m.postRotate(90); m.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_TRANSVERSE: m.postRotate(270); m.postScale(-1, 1); break;
            default: return b;
        }
        Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        if (r != b) b.recycle();
        return r;
    }

    public static Bitmap load(Context c, String name) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        o.inMutable = false;
        return BitmapFactory.decodeFile(new File(pub(c), name).getAbsolutePath(), o);
    }

    public static void writeJpeg(Bitmap b, File f, int q) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.JPEG, q, out);
        }
    }
}
