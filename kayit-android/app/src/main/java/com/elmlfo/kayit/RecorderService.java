package com.elmlfo.kayit;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

import androidx.annotation.NonNull;
import androidx.camera.core.CameraSelector;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.FallbackStrategy;
import androidx.camera.video.FileOutputOptions;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleService;

import com.google.common.util.concurrent.ListenableFuture;

import org.json.JSONObject;

import java.io.File;

/**
 * Arka planda kayıt yapan servis (CameraX).
 * Ekran kapalıyken ve başka uygulamalar açıkken kayıt sürer; döngüsel parçalara böler,
 * depolama dolunca en eski kilitsiz klibi siler.
 */
public class RecorderService extends LifecycleService {

    public static final String ACTION_START = "start";
    public static final String ACTION_STOP = "stop";

    public static volatile boolean recording;
    public static volatile long startedAt;
    public static volatile String lastError;

    private static final int NID = 71;
    private static final String CH = "kayit";

    private ProcessCameraProvider provider;
    private VideoCapture<Recorder> videoCapture;
    private Recording activeRecording;
    private PowerManager.WakeLock wake;
    private final Handler main = new Handler(Looper.getMainLooper());

    private boolean stopping;
    private File currentFile;
    private long segmentBaseMs;   // önceki parçaların toplam süresi
    private Runnable rollover;

    public static void start(Context c) {
        send(c, ACTION_START);
    }

    public static void stop(Context c) {
        send(c, ACTION_STOP);
    }

    private static void send(Context c, String action) {
        Intent i = new Intent(c, RecorderService.class).setAction(action);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        channel(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
        try {
            String action = intent == null ? ACTION_START : intent.getAction();
            if (ACTION_STOP.equals(action)) {
                stopRecording();
                return START_NOT_STICKY;
            }
            // START
            startForegroundSafe(note("Hazırlanıyor…", false));
            if (!recording) {
                if (!hasCamera()) {
                    lastError = "Kamera izni yok";
                    Events.emit("rec", state());
                    stopForeground(true);
                    stopSelf();
                    return START_NOT_STICKY;
                }
                lastError = null;
                stopping = false;
                acquireWake();
                setupAndStart();
            }
        } catch (Throwable t) {
            fail("onStartCommand", t);
        }
        // START_NOT_STICKY: çökerse sistem yeniden başlatıp döngüye sokmaz.
        return START_NOT_STICKY;
    }

    private boolean hasCamera() {
        return ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasAudio() {
        return ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void startForegroundSafe(Notification n) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
                if (hasAudio() && Prefs.audio(this)) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                startForeground(NID, n, type);
            } else {
                startForeground(NID, n);
            }
        } catch (Exception e) {
            startForeground(NID, n);
        }
    }

    private void setupAndStart() {
        final ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                provider = future.get();
                bindAndRecord();
            } catch (Throwable t) {
                fail("Kamera açılamadı", t);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    @SuppressLint("MissingPermission")
    private void bindAndRecord() {
        try {
            Quality q = qualityFor(Prefs.quality(this));
            Recorder recorder = new Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(q, FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)))
                    .build();
            videoCapture = VideoCapture.withOutput(recorder);
            CameraSelector sel = Prefs.back(this) ? CameraSelector.DEFAULT_BACK_CAMERA : CameraSelector.DEFAULT_FRONT_CAMERA;
            provider.unbindAll();
            provider.bindToLifecycle(this, sel, videoCapture);
            segmentBaseMs = 0;
            startedAt = System.currentTimeMillis();
            recording = true;
            startSegment();
            Events.emit("rec", state());
        } catch (Throwable t) {
            fail("Kamera bağlanamadı", t);
        }
    }

    @SuppressLint("MissingPermission")
    private void startSegment() {
        if (stopping || videoCapture == null) return;
        try {
        Store.enforceLoop(this);
        currentFile = Store.newClipFile(this);
        FileOutputOptions opts = new FileOutputOptions.Builder(currentFile).build();
        Recorder recorder = videoCapture.getOutput();
        androidx.camera.video.PendingRecording pending = recorder.prepareRecording(this, opts);
        if (Prefs.audio(this) && hasAudio()) {
            try { pending = pending.withAudioEnabled(); } catch (Exception ignored) {}
        }
        activeRecording = pending.start(ContextCompat.getMainExecutor(this), event -> onRecordEvent(event));
        } catch (Throwable t) {
            fail("startSegment", t);
            return;
        }

        int segMin = Prefs.segMin(this);
        cancelRollover();
        if (segMin > 0) {
            rollover = () -> {
                if (!stopping && activeRecording != null) {
                    // parçayı kapat; Finalize içinde bir sonraki parça başlar
                    try { activeRecording.stop(); } catch (Exception ignored) {}
                }
            };
            main.postDelayed(rollover, segMin * 60_000L);
        }
    }

    private void onRecordEvent(VideoRecordEvent event) {
        if (event instanceof VideoRecordEvent.Status) {
            long ns = event.getRecordingStats().getRecordedDurationNanos();
            long total = segmentBaseMs + ns / 1_000_000L;
            updateNotification(fmt(total));
        } else if (event instanceof VideoRecordEvent.Finalize) {
            VideoRecordEvent.Finalize f = (VideoRecordEvent.Finalize) event;
            long ns = f.getRecordingStats().getRecordedDurationNanos();
            segmentBaseMs += ns / 1_000_000L;
            if (currentFile != null) {
                Store.thumb(this, currentFile, true);
                try {
                    JSONObject o = new JSONObject();
                    o.put("name", currentFile.getName());
                    Events.emit("segment", o.toString());
                } catch (Exception ignored) {}
            }
            boolean err = f.hasError() && f.getError() != VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED
                    && f.getError() != VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED;
            if (stopping) {
                finishStop();
            } else if (err) {
                fail("Kayıt hatası (" + f.getError() + ")");
            } else {
                // sıradaki parça
                main.post(this::startSegment);
            }
        }
    }

    private void stopRecording() {
        if (!recording && activeRecording == null) {
            stopForeground(true);
            stopSelf();
            return;
        }
        stopping = true;
        cancelRollover();
        updateNotification("Kaydediliyor…");
        if (activeRecording != null) {
            try { activeRecording.stop(); } catch (Exception e) { finishStop(); }
        } else {
            finishStop();
        }
    }

    private void finishStop() {
        recording = false;
        releaseCamera();
        releaseWake();
        Events.emit("rec", state());
        stopForeground(true);
        stopSelf();
    }

    private void logThrow(String where, Throwable t) {
        String txt;
        try {
            java.io.StringWriter sw = new java.io.StringWriter();
            t.printStackTrace(new java.io.PrintWriter(sw));
            txt = "KAYIT SERVİS HATASI · " + where + "\n"
                    + Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n\n" + sw;
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(App.crashFile(this))) {
                o.write(txt.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            Events.emit("crash", org.json.JSONObject.quote(txt));
        } catch (Throwable ignored) {}
    }

    private void fail(String where, Throwable t) {
        logThrow(where, t);
        fail(where + ": " + t.getMessage());
    }

    private void fail(String msg) {
        lastError = msg;
        recording = false;
        stopping = true;
        cancelRollover();
        releaseCamera();
        releaseWake();
        Events.emit("rec", state());
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NID + 1, note("Kayıt durdu: " + msg, false));
        stopForeground(true);
        stopSelf();
    }

    private void releaseCamera() {
        try { if (provider != null) provider.unbindAll(); } catch (Exception ignored) {}
        activeRecording = null;
        videoCapture = null;
    }

    private void cancelRollover() {
        if (rollover != null) { main.removeCallbacks(rollover); rollover = null; }
    }

    private void acquireWake() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kayit:rec");
            wake.acquire(12 * 60 * 60 * 1000L);
        } catch (Exception ignored) {}
    }

    private void releaseWake() {
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Exception ignored) {}
    }

    @Override
    public void onDestroy() {
        cancelRollover();
        releaseWake();
        super.onDestroy();
    }

    static Quality qualityFor(String q) {
        if ("UHD".equals(q)) return Quality.UHD;
        if ("HD".equals(q)) return Quality.HD;
        return Quality.FHD;
    }

    static String state() {
        try {
            JSONObject o = new JSONObject();
            o.put("recording", recording);
            o.put("startedAt", startedAt);
            o.put("error", lastError == null ? JSONObject.NULL : lastError);
            return o.toString();
        } catch (Exception e) {
            return "{\"recording\":" + recording + "}";
        }
    }

    private static String fmt(long ms) {
        long s = ms / 1000;
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        if (h > 0) return String.format("%d:%02d:%02d", h, m, sec);
        return String.format("%02d:%02d", m, sec);
    }

    /* ---------- bildirim ---------- */
    static void channel(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (nm != null && nm.getNotificationChannel(CH) == null) {
                NotificationChannel ch = new NotificationChannel(CH, "Kayıt", NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
        }
    }

    private void updateNotification(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NID, note(text, true));
    }

    private PendingIntent openApp() {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private PendingIntent stopIntent() {
        Intent i = new Intent(this, RecorderService.class).setAction(ACTION_STOP);
        return PendingIntent.getService(this, 1, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification note(String text, boolean withStop) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.presence_video_online)
                .setContentTitle(recording ? "Kayıt sürüyor ● " + text : "Kayıt")
                .setContentText(recording ? "Dokun: uygulamayı aç" : text)
                .setOngoing(recording)
                .setOnlyAlertOnce(true)
                .setContentIntent(openApp());
        if (withStop && recording) {
            b.addAction(new Notification.Action.Builder(null, "Durdur", stopIntent()).build());
        }
        return b.build();
    }
}
