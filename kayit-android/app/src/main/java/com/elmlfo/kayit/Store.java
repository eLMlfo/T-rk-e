package com.elmlfo.kayit;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Comparator;

/** Kayıt dosyaları: uygulamaya özel Movies klasöründe. Kilitli (önemli) klipler silinmez. */
public final class Store {
    private Store() {}

    public static File dir(Context c) {
        File d = c.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (d == null) d = new File(c.getFilesDir(), "Movies");
        d.mkdirs();
        return d;
    }

    public static File thumbsDir(Context c) {
        // Dahili depolamada olmalı: WebView'in asset yükleyicisi dış klasörü reddedip çöküyor.
        File d = new File(c.getFilesDir(), "thumbs");
        d.mkdirs();
        return d;
    }

    public static File newClipFile(Context c) {
        return new File(dir(c), "KAYIT_" + System.currentTimeMillis() + ".mp4");
    }

    /** Kilitli dosya adında .lock geçer (silinmekten korunur). */
    public static boolean isLocked(File f) { return f.getName().contains(".lock"); }

    public static File[] clips(Context c) {
        File[] fs = dir(c).listFiles((d, n) -> n.endsWith(".mp4") && n.startsWith("KAYIT_"));
        if (fs == null) fs = new File[0];
        Arrays.sort(fs, Comparator.comparingLong(File::lastModified).reversed());
        return fs;
    }

    public static long totalBytes(Context c) {
        long t = 0;
        for (File f : clips(c)) t += f.length();
        return t;
    }

    /** Döngüsel kayıt: cap aşıldıysa ya da yer azaldıysa, en eski KİLİTSİZ klipleri sil. */
    public static void enforceLoop(Context c) {
        if (!Prefs.loop(c)) return;
        long cap = (long) Prefs.capGb(c) * 1024L * 1024L * 1024L;
        File d = dir(c);
        File[] fs = clips(c);
        // en eski önce
        Arrays.sort(fs, Comparator.comparingLong(File::lastModified));
        long total = 0;
        for (File f : fs) total += f.length();
        long freeNeeded = 600L * 1024L * 1024L; // en az 600 MB boş kalsın
        for (File f : fs) {
            boolean capOver = total > cap;
            boolean lowSpace = d.getUsableSpace() < freeNeeded;
            if (!capOver && !lowSpace) break;
            if (isLocked(f)) continue;
            long sz = f.length();
            if (f.delete()) {
                total -= sz;
                File th = thumb(c, f, false);
                if (th != null) th.delete();
                Events.emit("removed", JSONObject.quote(f.getName()));
            }
        }
    }

    public static File thumb(Context c, File clip, boolean create) {
        File th = new File(thumbsDir(c), clip.getName() + ".jpg");
        if (th.exists() || !create) return th.exists() ? th : (create ? makeThumb(c, clip, th) : null);
        return makeThumb(c, clip, th);
    }

    private static File makeThumb(Context c, File clip, File th) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(clip.getAbsolutePath());
            Bitmap b = r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (b == null) b = r.getFrameAtTime();
            if (b == null) return null;
            int max = 480;
            int w = b.getWidth(), h = b.getHeight();
            float s = Math.min(1f, (float) max / Math.max(w, h));
            Bitmap sb = Bitmap.createScaledBitmap(b, Math.max(1, (int) (w * s)), Math.max(1, (int) (h * s)), true);
            try (FileOutputStream o = new FileOutputStream(th)) {
                sb.compress(Bitmap.CompressFormat.JPEG, 80, o);
            }
            if (sb != b) sb.recycle();
            b.recycle();
            return th;
        } catch (Exception e) {
            return null;
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }

    public static long durationMs(File clip) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(clip.getAbsolutePath());
            String s = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return s == null ? 0 : Long.parseLong(s);
        } catch (Exception e) {
            return 0;
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }

    public static JSONArray listJson(Context c) {
        JSONArray a = new JSONArray();
        for (File f : clips(c)) {
            try {
                JSONObject o = new JSONObject();
                o.put("name", f.getName());
                o.put("size", f.length());
                o.put("t", f.lastModified());
                o.put("locked", isLocked(f));
                File th = thumb(c, f, true);
                o.put("thumb", th != null && th.exists() ? th.getName() : JSONObject.NULL);
                o.put("dur", durationMs(f));
                a.put(o);
            } catch (Exception ignored) {}
        }
        return a;
    }

    public static File byName(Context c, String name) {
        File f = new File(dir(c), name);
        return f.exists() ? f : null;
    }

    public static boolean toggleLock(Context c, String name) {
        File f = byName(c, name);
        if (f == null) return false;
        String n = f.getName();
        File nf;
        if (isLocked(f)) nf = new File(dir(c), n.replace(".lock", ""));
        else nf = new File(dir(c), n.replace(".mp4", ".lock.mp4"));
        if (f.renameTo(nf)) {
            File oth = new File(thumbsDir(c), n + ".jpg");
            if (oth.exists()) oth.renameTo(new File(thumbsDir(c), nf.getName() + ".jpg"));
            return true;
        }
        return false;
    }

    public static void delete(Context c, String name) {
        File f = byName(c, name);
        if (f != null) {
            f.delete();
            File th = new File(thumbsDir(c), name + ".jpg");
            if (th.exists()) th.delete();
        }
    }

    /** Klibi telefon galerisine kopyalar. */
    public static boolean saveToGallery(Context c, String name) {
        File f = byName(c, name);
        if (f == null) return false;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Video.Media.DISPLAY_NAME, name.replace(".lock", ""));
                v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Kayit");
                Uri uri = c.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return false;
                try (OutputStream out = c.getContentResolver().openOutputStream(uri); InputStream in = new FileInputStream(f)) {
                    copy(in, out);
                }
            } else {
                File d = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Kayit");
                d.mkdirs();
                File out = new File(d, name.replace(".lock", ""));
                try (InputStream in = new FileInputStream(f); OutputStream o = new FileOutputStream(out)) {
                    copy(in, o);
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] b = new byte[256 * 1024];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
    }
}
