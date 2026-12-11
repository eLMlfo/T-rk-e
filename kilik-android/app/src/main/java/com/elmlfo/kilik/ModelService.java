package com.elmlfo.kilik;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Modelleri arka planda indirir: bildirimde yüzde gösterir, uygulama kapansa da sürer,
 * internet koparsa bekleyip kaldığı yerden devam eder (Range isteği).
 */
public class ModelService extends Service {
    public static volatile boolean running;
    public static volatile String lastError;

    private static final int NID = 41;
    private static final String CH = "indirme";

    private volatile boolean stop;
    private PowerManager.WakeLock wake;

    public static void start(Context c) {
        if (running) return;
        Intent i = new Intent(c, ModelService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    static long knownSize(Context c, Models.M m) {
        return prefs(c).getLong("size_" + m.key, m.approx);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("models", MODE_PRIVATE);
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        channel(this);
        Notification n = note(0, "Hazırlanıyor…");
        if (Build.VERSION.SDK_INT >= 29) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NID, n);
        if (!running) {
            running = true;
            lastError = null;
            new Thread(this::work, "model-indir").start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stop = true;
        running = false;
        super.onDestroy();
    }

    private void work() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kilik:indir");
        wake.acquire(3 * 60 * 60 * 1000L);
        try {
            for (Models.M m : Models.ALL) {
                if (stop) break;
                if (m.hd && !Models.wantsHd(this)) continue;
                File done = new File(Models.dir(this), m.file);
                if (done.exists()) continue;
                fetchWithRetry(m, done);
                if (Models.coreReady(this) && "swap".equals(m.key)) {
                    Events.emit("core", "true");
                    if (Store.nextWaiting(this) != null) WorkService.kick(this);
                }
            }
            if (!stop) {
                progress(100, "Hepsi hazır");
                Events.emit("dl", Models.status(this).toString());
            }
        } catch (Exception e) {
            lastError = "İndirme durdu: " + e.getMessage();
            Events.emit("dl", Models.status(this).toString());
        } finally {
            running = false;
            if (wake.isHeld()) wake.release();
            stopForeground(true);
            if (lastError != null) {
                NotificationManager nm = getSystemService(NotificationManager.class);
                nm.notify(NID + 1, simple("İndirme durdu", "Uygulamayı açınca kaldığı yerden devam eder."));
            }
            stopSelf();
        }
    }

    private void fetchWithRetry(Models.M m, File done) throws Exception {
        int fails = 0;
        while (!stop) {
            for (String url : m.urls()) {
                try {
                    fetch(m, url, done);
                    return;
                } catch (Exception e) {
                    lastError = null;
                    fails++;
                    if (fails > 40) throw new Exception(m.title + ": " + e.getMessage());
                }
            }
            Events.emit("dl", Models.status(this).toString());
            progress(-1, "İnternet bekleniyor… kaldığı yerden devam edecek");
            Thread.sleep(Math.min(30000, 3000L * fails));
        }
    }

    private void fetch(Models.M m, String url, File done) throws Exception {
        File part = new File(Models.dir(this), m.file + ".part");
        long have = part.exists() ? part.length() : 0;
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(45000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "Kilik/1 (Android)");
        if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
        int st = c.getResponseCode();
        if (st == 416) { // zaten tamamı inmiş
            c.disconnect();
            if (!part.renameTo(done)) throw new Exception("dosya taşınamadı");
            return;
        }
        if (st != 200 && st != 206) throw new Exception("sunucu " + st);
        boolean append = st == 206;
        if (!append) have = 0;
        long len = c.getContentLengthLong();
        long total = len > 0 ? have + len : knownSize(this, m);
        prefs(this).edit().putLong("size_" + m.key, total).apply();

        long lastEmit = 0;
        try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(part, append)) {
            byte[] buf = new byte[128 * 1024];
            int n;
            long got = have;
            while ((n = in.read(buf)) > 0) {
                if (stop) throw new Exception("durduruldu");
                out.write(buf, 0, n);
                got += n;
                long now = System.currentTimeMillis();
                if (now - lastEmit > 400) {
                    lastEmit = now;
                    overall(m.title);
                }
            }
        } finally {
            c.disconnect();
        }
        if (len > 0 && part.length() < total) throw new Exception("eksik indi");
        if (!part.renameTo(done)) throw new Exception("dosya taşınamadı");
        overall(m.title);
    }

    /** Tüm paketin toplam yüzdesi. */
    private void overall(String title) {
        long have = 0, total = 0;
        for (Models.M x : Models.ALL) {
            if (x.hd && !Models.wantsHd(this)) continue;
            File f = new File(Models.dir(this), x.file);
            File p = new File(Models.dir(this), x.file + ".part");
            long size = knownSize(this, x);
            total += size;
            have += f.exists() ? size : Math.min(size, p.length());
        }
        int pct = total > 0 ? (int) (have * 100 / total) : 0;
        progress(pct, title + " iniyor");
        Events.emit("dl", Models.status(this).toString());
    }

    private void progress(int pct, String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.notify(NID, note(pct, text));
    }

    static void channel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null) {
            nm.createNotificationChannel(new NotificationChannel(CH, "Model indirme", NotificationManager.IMPORTANCE_LOW));
        }
    }

    private PendingIntent openApp() {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification note(int pct, String text) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(pct >= 0 && pct < 100 ? "Kılık hazırlanıyor %" + pct : "Kılık")
                .setContentText(text)
                .setOnlyAlertOnce(true)
                .setOngoing(pct < 100)
                .setContentIntent(openApp());
        if (pct >= 0 && pct < 100) b.setProgress(100, pct, false);
        else if (pct < 0) b.setProgress(0, 0, true);
        return b.build();
    }

    private Notification simple(String title, String text) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.stat_sys_warning).setContentTitle(title).setContentText(text)
                .setAutoCancel(true).setContentIntent(openApp()).build();
    }

    static JSONObject statusJson(Context c) { return Models.status(c); }
}
