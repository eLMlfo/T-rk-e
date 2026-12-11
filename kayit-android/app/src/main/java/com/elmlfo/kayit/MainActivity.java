package com.elmlfo.kayit;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Arayüz www/index.html içinde; bu sınıf onu WebView'da açar ve kayıt motoruna köprü sağlar. */
public class MainActivity extends Activity implements Events.Sink {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String START = "https://" + HOST + "/assets/www/index.html";
    private static final String RELEASE_API = "https://api.github.com/repos/eLMlfo/T-rk-e/releases/tags/kayit-apk";
    private static final int REQ_PERM = 31, REQ_PERM_START = 32;

    private WebView web;
    private String pendingInstallUrl;
    private volatile boolean downloading;
    private boolean pendingStart;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(0xFF0A0E14);
        setContentView(web);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .setDomain(HOST)
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .addPathHandler("/thumbs/", new WebViewAssetLoader.InternalStoragePathHandler(this, Store.thumbsDir(this)))
                .build();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setUserAgentString(s.getUserAgentString() + " KayitApp/" + versionName());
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
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (ActivityNotFoundException ignored) {}
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                showCrashIfAny();
            }
        });

        Events.set(this);
        if (state != null) web.restoreState(state);
        else web.loadUrl(START);
    }

    @Override
    protected void onDestroy() {
        Events.clear(this);
        super.onDestroy();
    }

    @Override
    public void emit(String name, String json) {
        js("window.__ev&&window.__ev(" + JSONObject.quote(name) + "," + json + ")");
    }

    private void showCrashIfAny() {
        try {
            File f = App.crashFile(this);
            if (!f.exists()) return;
            byte[] b = new byte[(int) Math.min(f.length(), 6000)];
            try (InputStream in = new java.io.FileInputStream(f)) { in.read(b); }
            String txt = new String(b, StandardCharsets.UTF_8);
            f.delete();
            emit("crash", JSONObject.quote(txt));
        } catch (Exception ignored) {}
    }

    /* ---------- köprü ---------- */
    private class Bridge {
        @JavascriptInterface
        public String appVersion() { return versionName() + " (" + versionCode() + ")"; }

        @JavascriptInterface
        public String status() { return statusJson(); }

        @JavascriptInterface
        public String prefs() { return prefsJson().toString(); }

        @JavascriptInterface
        public void setPref(String key, String value) {
            android.content.SharedPreferences.Editor e = Prefs.get(MainActivity.this).edit();
            switch (key) {
                case "quality": e.putString("quality", value); break;
                case "back": e.putBoolean("back", "1".equals(value)); break;
                case "audio": e.putBoolean("audio", "1".equals(value)); break;
                case "loop": e.putBoolean("loop", "1".equals(value)); break;
                case "autoStart": e.putBoolean("autoStart", "1".equals(value)); break;
                case "onBoot": e.putBoolean("onBoot", "1".equals(value)); break;
                case "segMin": e.putInt("segMin", parseInt(value, 5)); break;
                case "capGb": e.putInt("capGb", parseInt(value, 8)); break;
            }
            e.apply();
        }

        @JavascriptInterface
        public void start() {
            runOnUiThread(() -> {
                if (!perm(Manifest.permission.CAMERA)) {
                    requestStart();
                } else {
                    RecorderService.start(MainActivity.this);
                    emit("toast", JSONObject.quote("Kayıt başlatılıyor…"));
                }
            });
        }

        @JavascriptInterface
        public void stop() { runOnUiThread(() -> RecorderService.stop(MainActivity.this)); }

        @JavascriptInterface
        public void requestPerms() { runOnUiThread(() -> requestStart()); }

        @JavascriptInterface
        public String clips() { return Store.listJson(MainActivity.this).toString(); }

        @JavascriptInterface
        public void play(String name) {
            runOnUiThread(() -> {
                File f = Store.byName(MainActivity.this, name);
                if (f == null) return;
                Uri uri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".files", f);
                Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { startActivity(i); } catch (ActivityNotFoundException e) { toast("Oynatıcı bulunamadı"); }
            });
        }

        @JavascriptInterface
        public void share(String name) {
            runOnUiThread(() -> {
                File f = Store.byName(MainActivity.this, name);
                if (f == null) return;
                Uri uri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".files", f);
                Intent i = new Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "Paylaş"));
            });
        }

        @JavascriptInterface
        public void saveGallery(String name) {
            new Thread(() -> {
                boolean ok = Store.saveToGallery(MainActivity.this, name);
                emit("toast", JSONObject.quote(ok ? "Galeriye kaydedildi ✅" : "Kaydedilemedi"));
            }).start();
        }

        @JavascriptInterface
        public boolean toggleLock(String name) { return Store.toggleLock(MainActivity.this, name); }

        @JavascriptInterface
        public void deleteClip(String name) { Store.delete(MainActivity.this, name); }

        @JavascriptInterface
        public boolean batteryOk() { return MainActivity.this.batteryOk(); }

        @JavascriptInterface
        public void askBattery() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
                } catch (Exception e) {
                    try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (Exception ignored) {}
                }
            });
        }

        @JavascriptInterface
        public void keepScreenOn(boolean on) {
            runOnUiThread(() -> {
                if (on) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        @JavascriptInterface
        public void checkUpdate() { MainActivity.this.checkUpdate(); }

        @JavascriptInterface
        public void installUpdate(String url) { runOnUiThread(() -> startInstall(url)); }
    }

    private String statusJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("recording", RecorderService.recording);
            o.put("startedAt", RecorderService.startedAt);
            o.put("error", RecorderService.lastError == null ? JSONObject.NULL : RecorderService.lastError);
            o.put("cam", perm(Manifest.permission.CAMERA));
            o.put("mic", perm(Manifest.permission.RECORD_AUDIO));
            o.put("notif", Build.VERSION.SDK_INT < 33 || perm(Manifest.permission.POST_NOTIFICATIONS));
            o.put("battery", batteryOk());
            File d = Store.dir(this);
            o.put("free", d.getUsableSpace());
            o.put("total", d.getTotalSpace());
            o.put("used", Store.totalBytes(this));
            o.put("prefs", prefsJson());
        } catch (Exception ignored) {}
        return o.toString();
    }

    private boolean batteryOk() {
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        return pm == null || pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private JSONObject prefsJson() {
        JSONObject p = new JSONObject();
        try {
            p.put("quality", Prefs.quality(this));
            p.put("back", Prefs.back(this));
            p.put("audio", Prefs.audio(this));
            p.put("loop", Prefs.loop(this));
            p.put("autoStart", Prefs.autoStart(this));
            p.put("onBoot", Prefs.onBoot(this));
            p.put("segMin", Prefs.segMin(this));
            p.put("capGb", Prefs.capGb(this));
        } catch (Exception ignored) {}
        return p;
    }

    private boolean perm(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (Exception e) { return def; }
    }

    private void requestStart() {
        List<String> req = new ArrayList<>();
        if (!perm(Manifest.permission.CAMERA)) req.add(Manifest.permission.CAMERA);
        if (!perm(Manifest.permission.RECORD_AUDIO)) req.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33 && !perm(Manifest.permission.POST_NOTIFICATIONS)) req.add(Manifest.permission.POST_NOTIFICATIONS);
        if (req.isEmpty()) { RecorderService.start(this); return; }
        requestPermissions(req.toArray(new String[0]), REQ_PERM_START);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        boolean cam = perm(Manifest.permission.CAMERA);
        emit("perms", statusJson());
        if (code == REQ_PERM_START && cam) {
            // Servisi onResume'da başlat: izin penceresi kapanınca uygulama tam öne gelince
            // başlatmak katı pil/arka plan kurallı telefonlarda daha güvenli.
            pendingStart = true;
        } else if (code == REQ_PERM_START && !cam) {
            emit("toast", JSONObject.quote("Kayıt için kamera izni gerekiyor"));
        }
    }

    /* ---------- güncelleme ---------- */
    private void checkUpdate() {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try {
                HttpURLConnection c = open(RELEASE_API);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                if (c.getResponseCode() != 200) throw new Exception("GitHub " + c.getResponseCode());
                JSONObject j = new JSONObject(new String(readAll(c.getInputStream()), StandardCharsets.UTF_8));
                String notes = j.optString("body", "");
                Matcher m = Pattern.compile("versionCode[:=]\\s*(\\d+)").matcher(notes);
                long latest = m.find() ? Long.parseLong(m.group(1)) : 0;
                Matcher n = Pattern.compile("versionName[:=]\\s*([0-9.]+)").matcher(notes);
                String url = null;
                JSONArray as = j.optJSONArray("assets");
                if (as != null) for (int i = 0; i < as.length(); i++) {
                    JSONObject a = as.getJSONObject(i);
                    if (a.optString("name").endsWith(".apk")) url = a.optString("browser_download_url");
                }
                r.put("ok", latest > 0 && url != null);
                r.put("latest", latest);
                r.put("latestName", n.find() ? n.group(1) : String.valueOf(latest));
                r.put("current", versionCode());
                r.put("currentName", versionName());
                r.put("url", url);
            } catch (Exception e) {
                try { r.put("ok", false); r.put("err", String.valueOf(e.getMessage())); } catch (Exception ignored) {}
            }
            emit("upd", r.toString());
        }).start();
    }

    private void startInstall(String url) {
        if (downloading) return;
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            pendingInstallUrl = url;
            updState("izin", 0);
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            } catch (ActivityNotFoundException e) {
                startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
            }
            return;
        }
        pendingInstallUrl = null;
        downloading = true;
        new Thread(() -> {
            try {
                File dir = new File(getCacheDir(), "upd");
                dir.mkdirs();
                File apk = new File(dir, "Kayit.apk");
                HttpURLConnection c = open(url);
                c.setReadTimeout(60000);
                if (c.getResponseCode() != 200) throw new Exception("indirme " + c.getResponseCode());
                long total = c.getContentLengthLong();
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(apk)) {
                    byte[] buf = new byte[64 * 1024];
                    long got = 0;
                    int last = -1, nn;
                    while ((nn = in.read(buf)) > 0) {
                        out.write(buf, 0, nn);
                        got += nn;
                        int pct = total > 0 ? (int) (got * 100 / total) : 0;
                        if (pct != last && pct % 2 == 0) { last = pct; updState("indiriliyor", pct); }
                    }
                }
                c.disconnect();
                updState("kur", 100);
                Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", apk);
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(uri, "application/vnd.android.package-archive");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                runOnUiThread(() -> startActivity(i));
            } catch (Exception e) {
                updState("hata", 0);
            } finally {
                downloading = false;
            }
        }).start();
    }

    private void updState(String st, int pct) {
        js("window.__updState&&window.__updState(" + JSONObject.quote(st) + "," + pct + ")");
    }

    private HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "Kayit/" + versionName() + " (Android; github.com/eLMlfo/T-rk-e)");
        return c;
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[32 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toByteArray();
    }

    private void toast(String m) { emit("toast", JSONObject.quote(m)); }

    private void js(final String code) {
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(code, null); });
    }

    private long versionCode() {
        try {
            PackageInfo p = getPackageManager().getPackageInfo(getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
        } catch (Exception e) { return 0; }
    }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Events.set(this);
        web.evaluateJavascript("window.dispatchEvent(new Event('appresume'))", null);
        if (pendingStart && perm(Manifest.permission.CAMERA)) {
            pendingStart = false;
            web.postDelayed(() -> {
                RecorderService.start(this);
                emit("toast", JSONObject.quote("Kayıt başlatılıyor…"));
            }, 350);
        }
        if (pendingInstallUrl != null && (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls())) {
            startInstall(pendingInstallUrl);
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(window.__back&&window.__back())?'1':'0'", v -> {
            if (v != null && v.contains("1")) return;
            MainActivity.super.onBackPressed();
        });
    }
}
