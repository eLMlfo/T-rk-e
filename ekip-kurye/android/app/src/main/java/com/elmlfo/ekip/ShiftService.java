package com.elmlfo.ekip;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Mesai açıkken çalışır: konumu ekibe gönderir, sıra isteği / paket bildirimlerini gösterir. */
public class ShiftService extends Service implements LocationListener {
    static final String PREFS = "ekip";
    static final String ACTION_STOP = "stop";
    static final String CH_RUN = "mesai", CH_MSG = "mesaj", CH_ALARM = "sira_alarm";
    static volatile boolean running;
    static ShiftService self;
    static volatile boolean appVisible;

    private HandlerThread thread;
    private Handler bg;
    private LocationManager lm;
    private Location lastLoc;
    private long lastSent;
    private String server, team, name;
    private int me;
    private boolean avm;
    private long since;
    private int notifId = 100;
    private PowerManager.WakeLock wake;

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            sendInactive();
            stopSelf();
            return START_NOT_STICKY;
        }
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!sp.getBoolean("on", false)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            JSONObject c = new JSONObject(sp.getString("cfg", "{}"));
            server = c.getString("server");
            team = c.getString("team");
            me = c.getInt("courier");
            name = c.optString("name", "");
            avm = c.optBoolean("avm", false);
        } catch (Exception e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        channels();
        Notification n = ongoing();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            else startForeground(1, n);
        } catch (Exception e) {
            // Arka planda yeniden başlatma izni yoksa (Android 14+) sessizce dur; uygulama açılınca tekrar başlar.
            stopSelf();
            return START_NOT_STICKY;
        }

        if (thread == null) {
            thread = new HandlerThread("mesai");
            thread.start();
            bg = new Handler(thread.getLooper());
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ekip:mesai");
            wake.acquire(14 * 3600 * 1000L);
            startLocation();
            bg.post(poll);
        }
        running = true;
        self = this;
        main.post(this::syncBubble);
        return START_STICKY;
    }

    private Notification ongoing() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        String t = avm ? "AVM telefonu modunda — sıra istekleri öter" : "Konumun ekibe görünüyor";
        return new Notification.Builder(this, CH_RUN)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Mesai açık: " + name)
                .setContentText(t)
                .setOngoing(true)
                .setContentIntent(pi)
                .build();
    }

    private void channels() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH_RUN, "Mesai (sürekli)", NotificationManager.IMPORTANCE_LOW));
        NotificationChannel msg = new NotificationChannel(CH_MSG, "Ekip bildirimleri", NotificationManager.IMPORTANCE_HIGH);
        msg.enableVibration(true);
        nm.createNotificationChannel(msg);
        NotificationChannel al = new NotificationChannel(CH_ALARM, "AVM sıra alarmı", NotificationManager.IMPORTANCE_HIGH);
        Uri snd = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        al.setSound(snd, new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        al.enableVibration(true);
        al.setVibrationPattern(new long[]{0, 600, 300, 600, 300, 600});
        al.setBypassDnd(true);
        nm.createNotificationChannel(al);
    }

    // ---------- konum ----------

    private void startLocation() {
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER))
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 10000, 15, this, thread.getLooper());
        } catch (Exception ignored) {
        }
        try {
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 20000, 30, this, thread.getLooper());
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onLocationChanged(Location l) {
        // GPS varsa ağ konumunu (daha kaba) yok say
        if (lastLoc != null && LocationManager.NETWORK_PROVIDER.equals(l.getProvider())
                && LocationManager.GPS_PROVIDER.equals(lastLoc.getProvider())
                && l.getTime() - lastLoc.getTime() < 60000) return;
        lastLoc = l;
        long now = System.currentTimeMillis();
        if (now - lastSent > 8000) sendLoc();
    }

    @Override public void onStatusChanged(String p, int s, Bundle b) {}
    @Override public void onProviderEnabled(String p) {}
    @Override public void onProviderDisabled(String p) {}

    private void sendLoc() {
        Location l = lastLoc;
        if (l == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("courier", me);
            o.put("lat", l.getLatitude());
            o.put("lng", l.getLongitude());
            o.put("acc", l.hasAccuracy() ? l.getAccuracy() : 0);
            o.put("speed", l.hasSpeed() ? l.getSpeed() * 3.6 : 0);
            o.put("device", Build.MODEL);
            http("POST", "/api/loc", o.toString());
            lastSent = System.currentTimeMillis();
        } catch (Exception ignored) {
        }
    }

    private void sendInactive() {
        final String s = server, t = team;
        final int id = me;
        if (s == null) return;
        new Thread(() -> {
            try {
                JSONObject o = new JSONObject();
                o.put("courier", id);
                o.put("active", false);
                httpTo(s, t, "POST", "/api/loc", o.toString());
            } catch (Exception ignored) {
            }
        }).start();
    }

    // ---------- bildirimler ----------

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            try {
                // Konum değişmese bile "hayattayım" sinyali
                if (System.currentTimeMillis() - lastSent > 60000) sendLoc();
                String r = http("GET", "/api/events?since=" + since, null);
                JSONObject o = new JSONObject(r);
                JSONArray ev = o.optJSONArray("events");
                if (since > 0 && ev != null) {
                    for (int i = 0; i < ev.length(); i++) handle(ev.getJSONObject(i));
                }
                since = o.optLong("last", since);
            } catch (Exception ignored) {
            }
            if (running) bg.postDelayed(this, avm ? 6000 : 12000);
        }
    };

    // ================= Balon (diğer uygulamaların üstünde) =================
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private android.view.WindowManager wm;
    private android.widget.FrameLayout bubble;
    private android.widget.TextView bIcon, bBadge;
    private android.view.WindowManager.LayoutParams bp;
    private int bCount = 0;
    private String bTab = "paket";
    private boolean bHidden = false;

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    static void appVisibility(boolean v) {
        appVisible = v;
        ShiftService s = self;
        if (s != null) s.main.post(() -> { if (v) { s.bCount = 0; s.bHidden = false; } s.syncBubble(); });
    }

    static void refreshBubble() {
        ShiftService s = self;
        if (s != null) s.main.post(s::syncBubble);
    }

    /** Balonu göster/gizle: izin + ayar açık + uygulama önde değil + kullanıcı gizlemedi */
    void syncBubble() {
        boolean want = running && getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("bubble", false)
                && android.provider.Settings.canDrawOverlays(this) && !appVisible && !bHidden;
        if (!want) { removeBubble(); return; }
        if (bubble == null) addBubble();
        bBadge.setVisibility(bCount > 0 ? android.view.View.VISIBLE : android.view.View.GONE);
        bBadge.setText(bCount > 9 ? "9+" : String.valueOf(bCount));
    }

    private void addBubble() {
        try {
            wm = (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
            bubble = new android.widget.FrameLayout(this);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            bg.setColor(0xFFFF5A36);
            bg.setStroke(dp(3), 0xFFFFFFFF);
            bIcon = new android.widget.TextView(this);
            bIcon.setText("🛵");
            bIcon.setTextSize(26);
            bIcon.setGravity(android.view.Gravity.CENTER);
            bIcon.setBackground(bg);
            bIcon.setElevation(dp(6));
            android.widget.FrameLayout.LayoutParams ip = new android.widget.FrameLayout.LayoutParams(dp(58), dp(58));
            ip.setMargins(dp(4), dp(8), dp(8), dp(4));
            bubble.addView(bIcon, ip);
            android.graphics.drawable.GradientDrawable bb = new android.graphics.drawable.GradientDrawable();
            bb.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            bb.setColor(0xFFE53935);
            bb.setStroke(dp(2), 0xFFFFFFFF);
            bBadge = new android.widget.TextView(this);
            bBadge.setTextColor(0xFFFFFFFF);
            bBadge.setTextSize(12);
            bBadge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            bBadge.setGravity(android.view.Gravity.CENTER);
            bBadge.setBackground(bb);
            bBadge.setElevation(dp(8));
            android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(dp(24), dp(24));
            lp.gravity = android.view.Gravity.TOP | android.view.Gravity.END;
            bubble.addView(bBadge, lp);

            SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
            bp = new android.view.WindowManager.LayoutParams(
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT, android.view.WindowManager.LayoutParams.WRAP_CONTENT,
                    android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    android.graphics.PixelFormat.TRANSLUCENT);
            bp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
            bp.x = sp.getInt("bx", getResources().getDisplayMetrics().widthPixels - dp(74));
            bp.y = sp.getInt("by", dp(260));
            bubble.setOnTouchListener(new android.view.View.OnTouchListener() {
                float sx, sy; int ox, oy; boolean moved; long downAt;
                @Override
                public boolean onTouch(android.view.View v, android.view.MotionEvent ev) {
                    switch (ev.getActionMasked()) {
                        case android.view.MotionEvent.ACTION_DOWN:
                            sx = ev.getRawX(); sy = ev.getRawY(); ox = bp.x; oy = bp.y; moved = false; downAt = System.currentTimeMillis();
                            bIcon.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).start();
                            return true;
                        case android.view.MotionEvent.ACTION_MOVE:
                            float dx = ev.getRawX() - sx, dy = ev.getRawY() - sy;
                            if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) moved = true;
                            if (moved) { bp.x = ox + (int) dx; bp.y = oy + (int) dy; try { wm.updateViewLayout(bubble, bp); } catch (Exception ignored) {} }
                            return true;
                        case android.view.MotionEvent.ACTION_UP:
                            bIcon.animate().scaleX(1f).scaleY(1f).setDuration(80).start();
                            if (!moved) {
                                if (System.currentTimeMillis() - downAt > 700) { // uzun bas: gizle (yeni bildirimde geri gelir)
                                    bHidden = true; buzz(ShiftService.this, 40); syncBubble();
                                } else openFromBubble();
                            } else snapToEdge();
                            return true;
                    }
                    return false;
                }
            });
            wm.addView(bubble, bp);
        } catch (Exception e) {
            bubble = null;
        }
    }

    private void snapToEdge() {
        int w = getResources().getDisplayMetrics().widthPixels, h = getResources().getDisplayMetrics().heightPixels;
        bp.x = bp.x + dp(35) < w / 2 ? 0 : w - dp(74);
        bp.y = Math.max(dp(40), Math.min(bp.y, h - dp(160)));
        try { wm.updateViewLayout(bubble, bp); } catch (Exception ignored) {}
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("bx", bp.x).putInt("by", bp.y).apply();
    }

    private void openFromBubble() {
        Intent i = new Intent(this, MainActivity.class);
        i.putExtra("tab", bTab);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try { startActivity(i); } catch (Exception ignored) {}
        bCount = 0;
        bIcon.setText("🛵");
    }

    private void removeBubble() {
        if (bubble != null) {
            try { wm.removeView(bubble); } catch (Exception ignored) {}
            bubble = null;
        }
    }

    /** Yeni bildirim balona düşer: ikon değişir, sayı artar, balon zıplar */
    private void bubbleEvent(final String type) {
        main.post(() -> {
            bCount++;
            bHidden = false;
            bTab = "queue".equals(type) ? "sira" : ("chat".equals(type) || "code".equals(type) || "code_req".equals(type)) ? "sohbet" : "paket";
            syncBubble();
            if (bubble != null) {
                bIcon.setText("queue".equals(type) ? "🔔" : "code_req".equals(type) || "code".equals(type) ? "🔑" : "chat".equals(type) ? "💬" : "📦");
                bIcon.animate().scaleX(1.25f).scaleY(1.25f).setDuration(150).withEndAction(() ->
                        bIcon.animate().scaleX(1f).scaleY(1f).setDuration(150).start()).start();
            }
        });
    }

    private void handle(JSONObject e) {
        int from = e.optInt("from_id", 0);
        int target = e.optInt("target_id", 0);
        String type = e.optString("type");
        String text = e.optString("text");
        if (from == me) return;
        if (target != 0 && target != me) return;
        boolean alarm = "queue".equals(type) && avm;
        if ("queue".equals(type) && !avm) return; // sıra isteği sadece AVM telefonunda öter
        if ("status".equals(type)) return; // durumlar bildirim yağdırmasın, uygulamada görünür
        bubbleEvent(type);
        Intent open = new Intent(this, MainActivity.class);
        boolean chat = "chat".equals(type) || "code".equals(type) || "code_req".equals(type);
        open.putExtra("tab", "queue".equals(type) ? "sira" : chat ? "sohbet" : "paket");
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, notifId, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, alarm ? CH_ALARM : CH_MSG)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(alarm ? "🔔 SIRA İSTEĞİ" : "code_req".equals(type) ? "🔑 KOD İSTENİYOR" : "Ekip Kurye")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setCategory(alarm ? Notification.CATEGORY_ALARM : Notification.CATEGORY_MESSAGE)
                .setContentIntent(pi)
                .build();
        try {
            getSystemService(NotificationManager.class).notify(notifId++, n);
        } catch (SecurityException ignored) {
        }
    }

    static void buzz(Context c, long ms) {
        try {
            Vibrator v = (Vibrator) c.getSystemService(VIBRATOR_SERVICE);
            if (v != null) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Exception ignored) {
        }
    }

    // ---------- ağ ----------

    private String http(String method, String path, String body) throws Exception {
        return httpTo(server, team, method, path, body);
    }

    private static String httpTo(String server, String team, String method, String path, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(server + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestProperty("X-Team", team);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) {
                o.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        if (in != null) {
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            in.close();
        }
        c.disconnect();
        return bo.toString("UTF-8");
    }

    @Override
    public void onDestroy() {
        running = false;
        self = null;
        main.post(this::removeBubble);
        try {
            if (lm != null) lm.removeUpdates(this);
        } catch (Exception ignored) {
        }
        if (bg != null) bg.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        if (wake != null && wake.isHeld()) wake.release();
        thread = null;
        super.onDestroy();
    }
}
