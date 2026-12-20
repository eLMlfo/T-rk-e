package com.elmlfo.ekip;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Ekip Kurye: arayüz assets/www/index.html içinde; bu sınıf onu açar ve telefona özel işleri yapar. */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String START = "https://" + HOST + "/assets/www/index.html";
    private static final int REQ_LOC = 7, REQ_PICK = 8, REQ_NOTIF = 9;

    private WebView web;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private GeolocationPermissions.Callback pendingGeo;
    private String pendingOrigin;
    private String pendingShift;
    private Uri pendingShare;
    private boolean pageReady;
    private android.widget.FrameLayout rootBox;
    private String pendingTab;
    private String pendingText;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(0xFFF3F5FB);
        // Üstte saat çubuğunun arkası turuncu (başlıkla bütün), altta beyaz; içerik çubukların altına girmez.
        final android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        rootBox = box;
        box.setBackgroundColor(0xFFFFFFFF);
        final android.view.View topBar = new android.view.View(this);
        topBar.setBackgroundColor(0xFFFF6A35);
        final android.widget.FrameLayout.LayoutParams wlp = new android.widget.FrameLayout.LayoutParams(-1, -1);
        box.addView(web, wlp);
        final android.widget.FrameLayout.LayoutParams tlp = new android.widget.FrameLayout.LayoutParams(-1, 0, android.view.Gravity.TOP);
        box.addView(topBar, tlp);
        setContentView(box);
        Notif.channels(this);
        if (Build.VERSION.SDK_INT >= 30 && getWindow().getInsetsController() != null) {
            // saat/şarj ikonları beyaz (turuncu üstte), alt çubuk ikonları koyu (beyaz altta)
            getWindow().getInsetsController().setSystemBarsAppearance(
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            box.setOnApplyWindowInsetsListener((v, in) -> {
                android.graphics.Insets bars = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = in.getInsets(android.view.WindowInsets.Type.ime());
                wlp.setMargins(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
                web.setLayoutParams(wlp);
                tlp.height = bars.top;
                topBar.setLayoutParams(tlp);
                return android.view.WindowInsets.CONSUMED;
            });
            box.requestApplyInsets();
        }

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .setDomain(HOST)
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setGeolocationEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setUserAgentString(s.getUserAgentString() + " EkipKurye/" + versionCode());

        web.addJavascriptInterface(new Bridge(), "Android");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                return loader.shouldInterceptRequest(req.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (HOST.equals(u.getHost())) return false;
                openExternal(u);
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                if (pendingText != null) {
                    final String t = pendingText;
                    pendingText = null;
                    ui.postDelayed(() -> js("window.onSharedText && onSharedText(" + JSONObject.quote(t) + ")"), 1500);
                }
                if (pendingTab != null) {
                    final String t = pendingTab;
                    pendingTab = null;
                    ui.postDelayed(() -> js("window.openTab && openTab(" + JSONObject.quote(t) + ")"), 900);
                }
                if (pendingShare != null) {
                    Uri u = pendingShare;
                    pendingShare = null;
                    readShot(u);
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                if (hasLoc()) cb.invoke(origin, true, false);
                else {
                    pendingGeo = cb;
                    pendingOrigin = origin;
                    askLoc();
                }
            }
        });

        web.loadUrl(START);
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent i) {
        if (i == null) return;
        if (Intent.ACTION_SEND.equals(i.getAction()) && i.getStringExtra(Intent.EXTRA_TEXT) != null && i.getParcelableExtra(Intent.EXTRA_STREAM) == null) {
            // Google Haritalar'dan paylaşılan konum linki
            final String t = i.getStringExtra(Intent.EXTRA_TEXT);
            if (pageReady) js("window.onSharedText && onSharedText(" + JSONObject.quote(t) + ")");
            else pendingText = t;
            return;
        }
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) {
                if (pageReady) readShot(u);
                else pendingShare = u;
            }
        }
        if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            java.util.ArrayList<Uri> us = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (us != null && !us.isEmpty()) { if (pageReady) readShots(us); else pendingShare = us.get(0); }
        }
        String tab = i.getStringExtra("tab");
        if (tab != null) {
            if (pageReady) js("window.openTab && openTab(" + JSONObject.quote(tab) + ")");
            else pendingTab = tab;
        }
    }

    // ---------- yardımcılar ----------

    private void js(final String code) {
        ui.post(() -> web.evaluateJavascript(code, null));
    }

    private void openExternal(Uri u) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, u);
            if ("tel".equals(u.getScheme())) i = new Intent(Intent.ACTION_DIAL, u);
            startActivity(i);
        } catch (ActivityNotFoundException ignored) {
        }
    }

    private boolean hasLoc() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void askLoc() {
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
    }

    /** Pil tasarrufu mesaiyi öldürmesin diye bir kez sorar. */
    private void askBattery() {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            SharedPreferences sp = getSharedPreferences(ShiftService.PREFS, MODE_PRIVATE);
            if (pm.isIgnoringBatteryOptimizations(getPackageName()) || sp.getBoolean("batteryAsked", false)) return;
            sp.edit().putBoolean("batteryAsked", true).apply();
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception ignored) {
        }
    }

    private int versionCode() {
        try {
            PackageInfo p = getPackageManager().getPackageInfo(getPackageName(), 0);
            return (int) p.getLongVersionCode();
        } catch (Exception e) {
            return 0;
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private void startShiftNow(String cfg) {
        getSharedPreferences(ShiftService.PREFS, MODE_PRIVATE).edit().putString("cfg", cfg).putBoolean("on", true).apply();
        Intent i = new Intent(this, ShiftService.class);
        startForegroundService(i);
        js("window.onShift && onShift(true)");
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == REQ_LOC) {
            boolean ok = false;
            for (int r : res) ok |= r == PackageManager.PERMISSION_GRANTED;
            if (pendingGeo != null) {
                pendingGeo.invoke(pendingOrigin, ok, false);
                pendingGeo = null;
            }
            if (pendingShift != null) {
                String c = pendingShift;
                pendingShift = null;
                if (hasLoc()) startShiftNow(c);
                else js("window.toast && toast('Konum izni verilmedi, mesai açılamadı')");
            }
        }
    }

    // ---------- ekran görüntüsünden yazı okuma ----------

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK) {
            java.util.ArrayList<Uri> us = new java.util.ArrayList<>();
            if (res == RESULT_OK && data != null) {
                if (data.getClipData() != null) for (int k = 0; k < data.getClipData().getItemCount() && k < 6; k++) us.add(data.getClipData().getItemAt(k).getUri());
                else if (data.getData() != null) us.add(data.getData());
            }
            if (!us.isEmpty()) readShots(us);
        }
    }

    private Bitmap loadScaled(Uri u, int max) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(u)) {
            BitmapFactory.decodeStream(in, null, o);
        }
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / sample > max * 2) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        Bitmap b;
        try (InputStream in = getContentResolver().openInputStream(u)) {
            b = BitmapFactory.decodeStream(in, null, o2);
        }
        if (b == null) throw new Exception("Resim açılamadı");
        int big = Math.max(b.getWidth(), b.getHeight());
        if (big > max) {
            float f = (float) max / big;
            b = Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * f), Math.round(b.getHeight() * f), true);
        }
        return b;
    }

    private void readShot(final Uri u) {
        java.util.ArrayList<Uri> l = new java.util.ArrayList<>();
        l.add(u);
        readShots(l);
    }

    /** Seçilen tüm ekran görüntülerini sırayla oku, sonuçları birlikte arayüze ver */
    private void readShots(final java.util.List<Uri> us) {
        js("window.onShotStart && onShotStart(" + us.size() + ")");
        new Thread(() -> {
            org.json.JSONArray out = new org.json.JSONArray();
            TextRecognizer rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
            for (Uri u : us) {
                JSONObject o = new JSONObject();
                try {
                    Bitmap ocrBmp = loadScaled(u, 2000);
                    Bitmap small = loadScaled(u, 1280);
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    small.compress(Bitmap.CompressFormat.JPEG, 62, bo);
                    o.put("image", "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP));
                    try {
                        com.google.mlkit.vision.text.Text t = com.google.android.gms.tasks.Tasks.await(rec.process(InputImage.fromBitmap(ocrBmp, 0)));
                        o.put("text", t.getText());
                    } catch (Exception e) {
                        o.put("text", "");
                        o.put("error", "Yazı okunamadı, elle doldurabilirsin");
                    }
                } catch (Exception e) {
                    try { o.put("error", "Resim açılamadı: " + e.getMessage()); } catch (Exception ignored) {}
                }
                out.put(o);
            }
            js("window.onShots && onShots(" + out + ")");
        }).start();
    }

    private void sendShot(String text, String img, String error) {
        try {
            JSONObject o = new JSONObject();
            o.put("text", text == null ? "" : text);
            if (img != null) o.put("image", img);
            if (error != null) o.put("error", error);
            js("window.onShot && onShot(" + o + ")");
        } catch (Exception ignored) {
        }
    }

    // ---------- güncelleme ----------

    private void downloadAndInstall(final String apkUrl) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            js("window.toast && toast('Bir kerelik: \"Bu kaynaktan izin ver\"i aç, sonra tekrar Güncelle\\'ye bas')");
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            js("window.onUpdateProgress && onUpdateProgress(-1)");
            return;
        }
        new Thread(() -> {
            try {
                File dir = new File(getCacheDir(), "update");
                dir.mkdirs();
                File f = new File(dir, "EkipKurye.apk");
                HttpURLConnection c = (HttpURLConnection) new URL(apkUrl).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(20000);
                c.setReadTimeout(30000);
                int code = c.getResponseCode();
                // GitHub başka bir alana yönlendirir; HttpURLConnection protokol aynıysa takip eder ama emin olalım.
                int hops = 0;
                while ((code == 301 || code == 302 || code == 303 || code == 307 || code == 308) && hops++ < 5) {
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    c = (HttpURLConnection) new URL(loc).openConnection();
                    code = c.getResponseCode();
                }
                if (code != 200) throw new Exception("HTTP " + code);
                long total = c.getContentLengthLong();
                long done = 0;
                int last = -1;
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(f)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            int pct = (int) (done * 100 / total);
                            if (pct != last) {
                                last = pct;
                                js("window.onUpdateProgress && onUpdateProgress(" + pct + ")");
                            }
                        }
                    }
                }
                Uri uri = FileProvider.getUriForFile(this, "com.elmlfo.ekip.files", f);
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(uri, "application/vnd.android.package-archive");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                ui.post(() -> startActivity(i));
                js("window.onUpdateProgress && onUpdateProgress(100)");
            } catch (Exception e) {
                js("window.onUpdateProgress && onUpdateProgress(-1); window.toast && toast(" + JSONObject.quote("İndirme hatası: " + e.getMessage()) + ")");
            }
        }).start();
    }

    // ---------- JavaScript köprüsü ----------

    private class Bridge {
        @JavascriptInterface
        public int versionCode() {
            return MainActivity.this.versionCode();
        }

        @JavascriptInterface
        public String versionName() {
            return MainActivity.this.versionName();
        }

        @JavascriptInterface
        public void pickShot() {
            ui.post(() -> {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("image/*");
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true); // ön + arka yüz birlikte
                try {
                    startActivityForResult(Intent.createChooser(i, "Sipariş ekran görüntüsünü seç"), REQ_PICK);
                } catch (ActivityNotFoundException e) {
                    js("window.toast && toast('Galeri açılamadı')");
                }
            });
        }

        /** cfg: {server, team, courier, name, avm} */
        @JavascriptInterface
        public void startShift(final String cfg) {
            ui.post(() -> {
                java.util.ArrayList<String> need = new java.util.ArrayList<>();
                if (!hasLoc()) {
                    need.add(Manifest.permission.ACCESS_FINE_LOCATION);
                    need.add(Manifest.permission.ACCESS_COARSE_LOCATION);
                }
                if (Build.VERSION.SDK_INT >= 33
                        && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    need.add(Manifest.permission.POST_NOTIFICATIONS);
                askBattery();
                if (need.isEmpty()) startShiftNow(cfg);
                else {
                    pendingShift = cfg;
                    requestPermissions(need.toArray(new String[0]), REQ_LOC);
                }
            });
        }

        @JavascriptInterface
        public void stopShift() {
            ui.post(() -> {
                getSharedPreferences(ShiftService.PREFS, MODE_PRIVATE).edit().putBoolean("on", false).apply();
                Intent i = new Intent(MainActivity.this, ShiftService.class);
                i.setAction(ShiftService.ACTION_STOP);
                startService(i);
                js("window.onShift && onShift(false)");
            });
        }

        @JavascriptInterface
        public boolean shiftOn() {
            return getSharedPreferences(ShiftService.PREFS, MODE_PRIVATE).getBoolean("on", false) && ShiftService.running;
        }

        @JavascriptInterface
        public void installUpdate(String url) {
            downloadAndInstall(url);
        }

        @JavascriptInterface
        public void open(String url) {
            ui.post(() -> openExternal(Uri.parse(url)));
        }

        /** "off" | "noperm" | "on" */
        @JavascriptInterface
        public String bubbleState() {
            boolean on = getSharedPreferences(ShiftService.PREFS, MODE_PRIVATE).getBoolean("bubble", false);
            if (!on) return "off";
            return Settings.canDrawOverlays(MainActivity.this) ? "on" : "noperm";
        }

        @JavascriptInterface
        public void setBubble(boolean on) {
            ui.post(() -> {
                getSharedPreferences(ShiftService.PREFS, MODE_PRIVATE).edit().putBoolean("bubble", on).apply();
                if (on && !Settings.canDrawOverlays(MainActivity.this)) {
                    js("window.toast && toast('\"Diğer uygulamaların üzerinde göster\" iznini aç, sonra geri dön')");
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
                    } catch (Exception e) {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
                    }
                }
                ShiftService.refreshBubble();
            });
        }

        /** Karanlık tema: alt çubuk rengi ve ikonları */
        @JavascriptInterface
        public void setDark(final boolean dark) {
            ui.post(() -> {
                if (rootBox != null) rootBox.setBackgroundColor(dark ? 0xFF19202B : 0xFFFFFFFF);
                web.setBackgroundColor(dark ? 0xFF0E131B : 0xFFF3F5FB);
                getWindow().setNavigationBarColor(dark ? 0xFF19202B : 0xFFFFFFFF);
                if (Build.VERSION.SDK_INT >= 30 && getWindow().getInsetsController() != null)
                    getWindow().getInsetsController().setSystemBarsAppearance(dark ? 0 : android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                            android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            });
        }

        @JavascriptInterface
        public boolean testBubble() {
            return ShiftService.testBubble();
        }

        /** Her türden örnek bildirim (sesleri duymak için) */
        @JavascriptInterface
        public void testNotif() {
            ui.post(() -> {
                Notif.channels(MainActivity.this);
                String[][] ex = {{"queue", "Tolga sıraya girmek istiyor 🔔"}, {"code_req", "🔑 Sero kod istiyor: Ali'nin hesabı — giriş yapıyorum"},
                        {"pkg", "Umut, senin 2 paketini götürüyor 🛵"}, {"chat", "💬 Tolga: AVM'de kimse var mı?"}};
                for (int k = 0; k < ex.length; k++) {
                    final int n = k;
                    ui.postDelayed(() -> {
                        try {
                            JSONObject e = new JSONObject();
                            e.put("type", ex[n][0]); e.put("text", ex[n][1]); e.put("from_id", 0); e.put("ref", 0);
                            Notif.show(MainActivity.this, e, 900 + n);
                        } catch (Exception ignored) {}
                    }, 400 + n * 2200L);
                }
            });
        }

        @JavascriptInterface
        public void copy(String text) {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("kod", text));
        }

        @JavascriptInterface
        public void vibrate() {
            ShiftService.buzz(MainActivity.this, 300);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ShiftService.appVisibility(true);
        web.onResume();
        web.evaluateJavascript("window.dispatchEvent(new Event('appresume'))", null);
    }

    @Override
    protected void onPause() {
        ShiftService.appVisibility(false);
        web.onPause();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.onBack ? onBack() : false", v -> {
            if (!"true".equals(v)) MainActivity.super.onBackPressed();
        });
    }
}
