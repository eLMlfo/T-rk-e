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
        Notif.channels(this);
    }

    // ---------- konum ----------

    private void startLocation() {
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER))
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 4000, 8, this, thread.getLooper()); // haritada akıcı hareket için sık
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
        if (now - lastSent > 4500) sendLoc();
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
                String r = http("GET", "/api/events?since=" + since + "&me=" + me, null);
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
    private android.widget.TextView bIcon, bBadge, bPreview, bTrash;
    private android.view.WindowManager.LayoutParams bp, pp, tp;
    private int bCount = 0;
    private String bTab = "paket";
    private boolean bHidden = false;
    private final Runnable hidePreview = this::removePreview;

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    static void appVisibility(boolean v) {
        appVisible = v;
        ShiftService s = self;
        if (s != null) s.main.post(() -> { if (v) { s.bCount = 0; s.bHidden = false; if (s.bIcon != null) s.bIcon.setText("🛵"); } s.syncBubble(); });
    }

    static void refreshBubble() {
        ShiftService s = self;
        if (s != null) s.main.post(s::syncBubble);
    }

    /** Ayarlardaki "Balonu dene": 3 sn sonra örnek bildirim balona düşer */
    static boolean testBubble() {
        ShiftService s = self;
        if (s == null) return false;
        s.main.postDelayed(() -> s.bubbleEvent("chat", "🫧 Balon çalışıyor! Dokun, uygulama açılsın."), 3000);
        return true;
    }

    private static android.view.WindowManager.LayoutParams overlayParams() {
        android.view.WindowManager.LayoutParams p = new android.view.WindowManager.LayoutParams(
                android.view.WindowManager.LayoutParams.WRAP_CONTENT, android.view.WindowManager.LayoutParams.WRAP_CONTENT,
                android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT);
        p.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
        return p;
    }

    private static android.graphics.drawable.GradientDrawable round(int color, int stroke, int strokeColor, boolean oval, float r) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        if (oval) g.setShape(android.graphics.drawable.GradientDrawable.OVAL); else g.setCornerRadius(r);
        g.setColor(color);
        if (stroke > 0) g.setStroke(stroke, strokeColor);
        return g;
    }

    /** Balonu göster/gizle: izin + ayar açık + uygulama önde değil + kullanıcı gizlemedi */
    void syncBubble() {
        boolean want = running && getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("bubble", false)
                && android.provider.Settings.canDrawOverlays(this) && !appVisible && !bHidden;
        if (!want) { removeBubble(); return; }
        if (bubble == null) addBubble();
        if (bBadge != null) {
            bBadge.setVisibility(bCount > 0 ? android.view.View.VISIBLE : android.view.View.GONE);
            bBadge.setText(bCount > 9 ? "9+" : String.valueOf(bCount));
        }
    }

    private void addBubble() {
        try {
            wm = (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
            bubble = new android.widget.FrameLayout(this);
            bIcon = new android.widget.TextView(this);
            bIcon.setText("🛵");
            bIcon.setTextSize(27);
            bIcon.setGravity(android.view.Gravity.CENTER);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{0xFFFF8A3D, 0xFFFF5B2E});
            bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            bg.setStroke(dp(3), 0xFFFFFFFF);
            bIcon.setBackground(bg);
            bIcon.setElevation(dp(8));
            android.widget.FrameLayout.LayoutParams ip = new android.widget.FrameLayout.LayoutParams(dp(60), dp(60));
            ip.setMargins(dp(6), dp(10), dp(10), dp(6));
            bubble.addView(bIcon, ip);
            bBadge = new android.widget.TextView(this);
            bBadge.setTextColor(0xFFFFFFFF);
            bBadge.setTextSize(12);
            bBadge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            bBadge.setGravity(android.view.Gravity.CENTER);
            bBadge.setBackground(round(0xFFF04438, dp(2), 0xFFFFFFFF, true, 0));
            bBadge.setElevation(dp(10));
            android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(dp(25), dp(25));
            lp.gravity = android.view.Gravity.TOP | android.view.Gravity.END;
            bubble.addView(bBadge, lp);

            SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
            bp = overlayParams();
            bp.x = sp.getInt("bx", getResources().getDisplayMetrics().widthPixels - dp(76));
            bp.y = sp.getInt("by", dp(260));
            bubble.setOnTouchListener(new android.view.View.OnTouchListener() {
                float sx, sy; int ox, oy; boolean moved, overTrash; long downAt;
                @Override
                public boolean onTouch(android.view.View v, android.view.MotionEvent ev) {
                    switch (ev.getActionMasked()) {
                        case android.view.MotionEvent.ACTION_DOWN:
                            sx = ev.getRawX(); sy = ev.getRawY(); ox = bp.x; oy = bp.y; moved = false; overTrash = false; downAt = System.currentTimeMillis();
                            bIcon.animate().scaleX(0.88f).scaleY(0.88f).setDuration(80).start();
                            return true;
                        case android.view.MotionEvent.ACTION_MOVE:
                            float dx = ev.getRawX() - sx, dy = ev.getRawY() - sy;
                            if (!moved && (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8))) { moved = true; showTrash(); removePreview(); }
                            if (moved) {
                                bp.x = ox + (int) dx; bp.y = oy + (int) dy;
                                try { wm.updateViewLayout(bubble, bp); } catch (Exception ignored) {}
                                boolean near = nearTrash(ev.getRawX(), ev.getRawY());
                                if (near != overTrash) { overTrash = near; if (bTrash != null) bTrash.animate().scaleX(near ? 1.3f : 1f).scaleY(near ? 1.3f : 1f).setDuration(120).start(); if (near) buzz(ShiftService.this, 30); }
                            }
                            return true;
                        case android.view.MotionEvent.ACTION_UP:
                        case android.view.MotionEvent.ACTION_CANCEL:
                            bIcon.animate().scaleX(1f).scaleY(1f).setDuration(80).start();
                            removeTrash();
                            if (!moved) {
                                if (System.currentTimeMillis() - downAt > 700) { bHidden = true; buzz(ShiftService.this, 40); syncBubble(); }
                                else openFromBubble();
                            } else if (overTrash) { bHidden = true; syncBubble(); }
                            else snapToEdge();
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

    // Sürüklerken altta çıkan "kaldır" hedefi
    private void showTrash() {
        if (bTrash != null) return;
        try {
            bTrash = new android.widget.TextView(this);
            bTrash.setText("✕");
            bTrash.setTextSize(24);
            bTrash.setTextColor(0xFFFFFFFF);
            bTrash.setGravity(android.view.Gravity.CENTER);
            bTrash.setBackground(round(0xCC18202F, dp(2), 0xFFFFFFFF, true, 0));
            tp = overlayParams();
            tp.width = dp(64); tp.height = dp(64);
            tp.x = getResources().getDisplayMetrics().widthPixels / 2 - dp(32);
            tp.y = getResources().getDisplayMetrics().heightPixels - dp(150);
            wm.addView(bTrash, tp);
        } catch (Exception e) { bTrash = null; }
    }

    private boolean nearTrash(float x, float y) {
        if (tp == null) return false;
        float cx = tp.x + dp(32), cy = tp.y + dp(32);
        return Math.hypot(x - cx, y - cy) < dp(80);
    }

    private void removeTrash() {
        if (bTrash != null) { try { wm.removeView(bTrash); } catch (Exception ignored) {} bTrash = null; }
    }

    // Balonun yanında birkaç saniye görünen bildirim yazısı
    private void showPreview(String text) {
        if (bubble == null || text == null || text.isEmpty()) return;
        removePreview();
        try {
            bPreview = new android.widget.TextView(this);
            bPreview.setText(text);
            bPreview.setTextSize(14);
            bPreview.setTextColor(0xFF18202F);
            bPreview.setMaxLines(3);
            bPreview.setEllipsize(android.text.TextUtils.TruncateAt.END);
            bPreview.setPadding(dp(14), dp(10), dp(14), dp(10));
            bPreview.setBackground(round(0xFFFFFFFF, dp(2), 0xFFFF8A3D, false, dp(16)));
            bPreview.setElevation(dp(8));
            int w = getResources().getDisplayMetrics().widthPixels;
            pp = overlayParams();
            pp.width = Math.min(dp(250), w - dp(100));
            boolean right = bp.x > w / 2;
            pp.x = right ? bp.x - pp.width + dp(4) : bp.x + dp(74);
            pp.y = bp.y + dp(12);
            bPreview.setOnClickListener(v -> openFromBubble());
            wm.addView(bPreview, pp);
            bPreview.setAlpha(0f);
            bPreview.setTranslationX(right ? dp(20) : -dp(20));
            bPreview.animate().alpha(1f).translationX(0).setDuration(200).start();
            main.removeCallbacks(hidePreview);
            main.postDelayed(hidePreview, 5000);
        } catch (Exception e) { bPreview = null; }
    }

    private void removePreview() {
        if (bPreview != null) { try { wm.removeView(bPreview); } catch (Exception ignored) {} bPreview = null; }
    }

    private void snapToEdge() {
        int w = getResources().getDisplayMetrics().widthPixels, h = getResources().getDisplayMetrics().heightPixels;
        final int tx = bp.x + dp(38) < w / 2 ? 0 : w - dp(76);
        bp.y = Math.max(dp(40), Math.min(bp.y, h - dp(170)));
        final int fx = bp.x;
        android.animation.ValueAnimator va = android.animation.ValueAnimator.ofInt(fx, tx);
        va.setDuration(220);
        va.setInterpolator(new android.view.animation.OvershootInterpolator(1.2f));
        va.addUpdateListener(an -> { if (bubble == null) return; bp.x = (int) an.getAnimatedValue(); try { wm.updateViewLayout(bubble, bp); } catch (Exception ignored) {} });
        va.start();
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("bx", tx).putInt("by", bp.y).apply();
    }

    private void openFromBubble() {
        Intent i = new Intent(this, MainActivity.class);
        i.putExtra("tab", bTab);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        boolean ok = false;
        try {
            // Android 14+ arka plandan açmayı kısıtlar; balon görünürken izin isteyerek aç
            PendingIntent pi = PendingIntent.getActivity(this, 4242, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            if (Build.VERSION.SDK_INT >= 34) {
                android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
                o.setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                pi.send(this, 0, null, null, null, null, o.toBundle());
            } else pi.send();
            ok = true;
        } catch (Exception ignored) {}
        if (!ok) { try { startActivity(i); } catch (Exception ignored) {} }
        bCount = 0;
        removePreview();
        if (bIcon != null) bIcon.setText("🛵");
        syncBubble();
    }

    private void removeBubble() {
        removePreview();
        removeTrash();
        if (bubble != null) {
            try { wm.removeView(bubble); } catch (Exception ignored) {}
            bubble = null;
        }
    }

    /** Yeni bildirim balona düşer: ikon değişir, sayı artar, balon zıplar, yanında yazı çıkar */
    private void bubbleEvent(final String type, final String text) {
        main.post(() -> {
            bCount++;
            bHidden = false;
            bTab = "queue".equals(type) || "queue_ok".equals(type) ? "sira" : ("chat".equals(type) || "code".equals(type) || "code_req".equals(type)) ? "sohbet" : "sos".equals(type) ? "harita" : "paket";
            syncBubble();
            if (bubble != null) {
                bIcon.setText("queue".equals(type) ? "📲" : "queue_ok".equals(type) ? "✅" : "code_req".equals(type) || "code".equals(type) ? "🔑" : "chat".equals(type) ? "💬" : "sos".equals(type) ? "🆘" : "📦");
                bIcon.animate().scaleX(1.3f).scaleY(1.3f).rotation(-12).setDuration(140).withEndAction(() ->
                        bIcon.animate().scaleX(1f).scaleY(1f).rotation(0).setInterpolator(new android.view.animation.OvershootInterpolator(3f)).setDuration(260).start()).start();
                showPreview(text);
            }
        });
    }

    private void handle(JSONObject e) {
        int from = e.optInt("from_id", 0);
        int target = e.optInt("target_id", 0);
        String type = e.optString("type");
        if (from == me) return;
        if (target != 0 && target != me) return;
        if ("queue".equals(type) && !avm) return; // sıra isteği sadece AVM telefonunda öter
        if ("status".equals(type)) return; // durumlar bildirim yağdırmasın, uygulamada görünür
        bubbleEvent(type, e.optString("text"));
        Notif.show(this, e, notifId++);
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

    static String httpTo(String server, String team, String method, String path, String body) throws Exception {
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
