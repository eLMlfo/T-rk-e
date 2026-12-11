package com.elmlfo.kilik;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import org.json.JSONObject;

import java.io.File;

/** Sıradaki işleri arka planda yapar; kullanıcı uygulamayı kapatsa bile sürer, bitince bildirim atar. */
public class WorkService extends Service {
    public static volatile boolean running;
    private static final int NID = 51;
    private static final String CH_WORK = "islem", CH_DONE = "hazir";

    public static void kick(Context c) {
        Intent i = new Intent(c, WorkService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        channels(this);
        Notification n = note(0, "Sıra hazırlanıyor", null);
        if (Build.VERSION.SDK_INT >= 29) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NID, n);
        if (!running) {
            running = true;
            new Thread(this::loop, "kilik-islem").start();
        }
        return START_STICKY;
    }

    private void loop() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        PowerManager.WakeLock wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kilik:islem");
        wake.acquire(60 * 60 * 1000L);
        try {
            JSONObject job;
            while ((job = Store.nextWaiting(this)) != null) {
                if (!Models.coreReady(this)) {
                    // modeller inmeden başlayamayız; indirme bitince uygulama tekrar tetikler
                    ModelService.start(this);
                    break;
                }
                run(job);
            }
        } finally {
            running = false;
            if (wake.isHeld()) wake.release();
            stopForeground(true);
            stopSelf();
        }
    }

    private void run(JSONObject job) {
        final String id = job.optString("id");
        final String title = titleOf(job.optString("mode"));
        Bitmap in = null;
        try {
            patch(id, "isleniyor", 2, "Başlıyor");
            String mode0 = job.optString("mode", "biggest");
            boolean sup = job.optBoolean("super", false);
            String note = "";
            if ("gen".equals(mode0) && job.optString("input", "").isEmpty()) {
                stepNote(id, title, 4, sup ? "Sahne senin yüz yapınla çiziliyor ✨" : "Sahne üretiliyor ✨");
                String name;
                if (sup) {
                    try {
                        name = Generator.reference(this, id, job.optString("prompt"));
                    } catch (Generator.LimitError le) {
                        note = "Süper hak bitti, normal modda yapıldı";
                        name = Generator.generate(this, id, job.optString("prompt"), job.optString("look"));
                    }
                } else {
                    name = Generator.generate(this, id, job.optString("prompt"), job.optString("look"));
                }
                JSONObject p0 = new JSONObject();
                p0.put("input", name);
                Store.update(this, id, p0);
                job.put("input", name);
                JSONObject jj = Store.find(this, id);
                if (jj != null) Events.emit("job", jj.toString());
            }
            String work = job.optString("input");
            if (sup && !"gen".equals(mode0) && "biggest".equals(mode0)) {
                if (job.optString("base", "").isEmpty()) {
                    stepNote(id, title, 4, "Fotoğraf senin yüz yapınla yeniden çiziliyor ✨");
                    Bitmap t = Store.load(this, work);
                    if (t == null) throw new FaceEngine.UserError("Fotoğraf bulunamadı.");
                    try {
                        String base = Generator.edit(this, id, t);
                        JSONObject p0 = new JSONObject();
                        p0.put("base", base);
                        Store.update(this, id, p0);
                        job.put("base", base);
                    } catch (Generator.LimitError le) {
                        note = "Süper hak bitti, normal modda yapıldı";
                    } finally {
                        if (t != null) t.recycle();
                    }
                }
                if (!job.optString("base", "").isEmpty()) work = job.optString("base");
            }
            if (!note.isEmpty()) {
                JSONObject pn = new JSONObject();
                pn.put("note", note);
                Store.update(this, id, pn);
            }
            in = Store.load(this, work);
            if (in == null) throw new FaceEngine.UserError("Fotoğraf bulunamadı.");
            float[] src = Store.profile(this);
            String mode = job.optString("mode", "biggest");
            if ("gen".equals(mode)) mode = "biggest";
            if (src == null && !"shuffle".equals(mode)) throw new FaceEngine.UserError("Önce yüzünü ekle.");
            boolean hd = job.optBoolean("hd", true);
            FaceEngine.Result r = FaceEngine.get(this).process(in, src, mode, hd, job.optInt("power", 2), (pct, text) -> {
                patch(id, "isleniyor", pct, text);
                NotificationManager nm = getSystemService(NotificationManager.class);
                nm.notify(NID, note(pct, title + " · " + text, null));
            });
            String name = "res_" + id + ".jpg";
            Store.writeJpeg(r.image, new File(Store.pub(this), name), 95);
            r.image.recycle();
            JSONObject p = new JSONObject();
            p.put("status", "hazir");
            p.put("pct", 100);
            p.put("result", name);
            p.put("sim", r.similarity);
            p.put("faces", r.faces);
            p.put("done", System.currentTimeMillis());
            Store.update(this, id, p);
            Events.emit("job", Store.find(this, id).toString());
            notifyDone(id, title + " hazır! 🎉", "Görmek için dokun");
        } catch (Throwable e) {
            String msg = e instanceof FaceEngine.UserError ? e.getMessage()
                    : e instanceof OutOfMemoryError ? "Telefonun belleği yetmedi. HD'yi kapatıp tekrar dene."
                    : "Bir şeyler ters gitti: " + e.getMessage();
            try {
                JSONObject p = new JSONObject();
                p.put("status", "hata");
                p.put("err", msg);
                Store.update(this, id, p);
                JSONObject j = Store.find(this, id);
                if (j != null) Events.emit("job", j.toString());
            } catch (Exception ignored) {
            }
            notifyDone(id, title + " olmadı 😕", msg);
        } finally {
            if (in != null) in.recycle();
            if ("hafif".equals(Models.tier(this))) FaceEngine.get(this).releaseHeavy();
        }
    }

    private void stepNote(String id, String title, int pct, String text) {
        patch(id, "isleniyor", pct, text);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.notify(NID, note(pct, title + " · " + text, null));
    }

    private long lastPatch;

    private void patch(String id, String status, int pct, String text) {
        try {
            long now = System.currentTimeMillis();
            JSONObject p = new JSONObject();
            p.put("status", status);
            p.put("pct", pct);
            p.put("text", text);
            if (now - lastPatch > 700 || pct <= 2) {
                Store.update(this, id, p);
                lastPatch = now;
            }
            p.put("id", id);
            Events.emit("jobp", p.toString());
        } catch (Exception ignored) {
        }
    }

    static String titleOf(String mode) {
        if ("shuffle".equals(mode)) return "Yüz ruleti";
        if ("all".equals(mode)) return "Herkes sen";
        if ("gen".equals(mode)) return "Üretimin";
        return "Fotoğrafın";
    }

    static void channels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CH_WORK) == null)
            nm.createNotificationChannel(new NotificationChannel(CH_WORK, "Arka planda işlem", NotificationManager.IMPORTANCE_LOW));
        if (nm.getNotificationChannel(CH_DONE) == null)
            nm.createNotificationChannel(new NotificationChannel(CH_DONE, "Sonuç hazır", NotificationManager.IMPORTANCE_DEFAULT));
    }

    private PendingIntent open(String jobId) {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (jobId != null) i.putExtra("job", jobId);
        return PendingIntent.getActivity(this, jobId == null ? 0 : jobId.hashCode(), i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification note(int pct, String text, String jobId) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH_WORK) : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.ic_menu_gallery)
                .setContentTitle("Kılık çalışıyor %" + pct)
                .setContentText(text)
                .setProgress(100, pct, false)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setContentIntent(open(jobId))
                .build();
    }

    private void notifyDone(String id, String title, String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH_DONE) : new Notification.Builder(this);
        nm.notify(id.hashCode(), b.setSmallIcon(android.R.drawable.star_on)
                .setContentTitle(title).setContentText(text).setAutoCancel(true)
                .setContentIntent(open(id)).build());
    }
}
