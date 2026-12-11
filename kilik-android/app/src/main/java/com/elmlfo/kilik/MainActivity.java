package com.elmlfo.kilik;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.webkit.WebViewAssetLoader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kılık: arayüzün tamamı assets/www/index.html içinde; bu sınıf onu WebView'da açar ve
 * yüz motoru, indirme, sıra, galeri, paylaşma ve güncelleme için köprü sağlar.
 */
public class MainActivity extends Activity implements Events.Sink {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String START = "https://" + HOST + "/assets/www/index.html";
    private static final String RELEASE_API = "https://api.github.com/repos/eLMlfo/T-rk-e/releases/tags/kilik-apk";
    private static final int REQ_CAM = 7, REQ_NOTIF = 8, REQ_PICK = 21, REQ_PICK_FACE = 22, REQ_STORAGE = 9;

    private WebView web;
    private PermissionRequest pendingCam;
    private String pendingInstallUrl;
    private volatile boolean downloading;
    private String pickMode = "biggest";
    private boolean pickHd = true;
    private int pickPower = 2;
    private boolean pickSuper = false;
    private String pendingSaveId;
    private int insTop, insBottom;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Kenardan kenara çizim: durum çubuğu ve alt çubuğun yüksekliğini sayfaya CSS değişkeni olarak veririz,
        // böylece hiçbir öğe saatin, kameranın ya da alt çubuğun altına kaymaz (her telefonda).
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(0x00000000);
        getWindow().setNavigationBarColor(0x00000000);
        web = new WebView(this);
        web.setBackgroundColor(0xFF140B2E);
        setContentView(web);
        ViewCompat.setOnApplyWindowInsetsListener(web, (v, ins) -> {
            Insets b = ins.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            float d = getResources().getDisplayMetrics().density;
            insTop = Math.round(b.top / d);
            insBottom = Math.round(b.bottom / d);
            pushInsets();
            return ins;
        });

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .setDomain(HOST)
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .addPathHandler("/pub/", new WebViewAssetLoader.InternalStoragePathHandler(this, Store.pub(this)))
                .build();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(s.getUserAgentString() + " KilikApp/" + versionName());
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
                pushInsets();
                String job = getIntent() == null ? null : getIntent().getStringExtra("job");
                if (job != null) {
                    getIntent().removeExtra("job");
                    emit("open", JSONObject.quote(job));
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest req) {
                runOnUiThread(() -> {
                    boolean wantsCam = false;
                    for (String r : req.getResources()) if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) wantsCam = true;
                    if (!wantsCam) { req.deny(); return; }
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        req.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                    } else {
                        pendingCam = req;
                        requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM);
                    }
                });
            }
        });

        Events.set(this);
        if (state != null) web.restoreState(state);
        else web.loadUrl(START);

        // Yarım kalmış iş varsa ve modeller hazırsa devam et
        if (Models.coreReady(this) && Store.nextWaiting(this) != null) WorkService.kick(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String job = intent.getStringExtra("job");
        if (job != null) emit("open", JSONObject.quote(job));
    }

    @Override
    protected void onDestroy() {
        Events.clear(this);
        super.onDestroy();
    }

    private void pushInsets() {
        js("document.documentElement.style.setProperty('--sat','" + Math.max(insTop, 24) + "px');"
                + "document.documentElement.style.setProperty('--sab','" + insBottom + "px')");
    }

    /* ---------- servislerden gelen olaylar ---------- */
    @Override
    public void emit(String name, String json) {
        js("window.__ev&&window.__ev(" + JSONObject.quote(name) + "," + json + ")");
    }

    /* ---------- Sayfaya açılan köprü ---------- */
    private class Bridge {
        @JavascriptInterface
        public String appVersion() { return versionName() + " (" + versionCode() + ")"; }

        @JavascriptInterface
        public String status() {
            JSONObject o = Models.status(MainActivity.this);
            try {
                o.put("profile", Store.profile(MainActivity.this) != null);
                o.put("ref", new File(Store.pub(MainActivity.this), "ref.jpg").exists());
                o.put("notif", Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED);
                o.put("net", netType());
            } catch (Exception ignored) {}
            return o.toString();
        }

        @JavascriptInterface
        public String netType() { return MainActivity.this.netType(); }

        @JavascriptInterface
        public void startModels() { runOnUiThread(() -> ModelService.start(MainActivity.this)); }

        @JavascriptInterface
        public void askNotif() {
            if (Build.VERSION.SDK_INT >= 33) runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF));
        }

        /** Rehberli çekim: kameradan gelen kareyi değerlendirir (yüz bulucu inmiş olmalı). */
        @JavascriptInterface
        public String analyze(String b64) {
            try {
                if (!Models.ready(MainActivity.this, "det")) return "{\"wait\":true}";
                Bitmap b = decode(b64);
                JSONObject o = FaceEngine.get(MainActivity.this).analyze(b);
                b.recycle();
                return o.toString();
            } catch (Throwable e) {
                return "{\"err\":" + JSONObject.quote(String.valueOf(e.getMessage())) + "}";
            }
        }

        /** 3 çekimden yüz kimliği oluşturur. Sonuç "profile" olayıyla gelir. */
        @JavascriptInterface
        public void saveProfile(final String jsonShots) {
            new Thread(() -> {
                try {
                    JSONArray a = new JSONArray(jsonShots);
                    List<Bitmap> shots = new ArrayList<>();
                    for (int i = 0; i < a.length(); i++) shots.add(decode(a.getString(i)));
                    buildProfile(shots);
                } catch (Throwable e) {
                    profileResult(false, "Kaydedilemedi: " + e.getMessage());
                }
            }).start();
        }

        /** Galeriden yüz fotoğrafı (1–3 tane) seçerek profil. */
        @JavascriptInterface
        public void profileFromGallery() {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                startActivityForResult(Intent.createChooser(i, "Yüzünün net göründüğü 1–3 fotoğraf seç"), REQ_PICK_FACE);
            });
        }

        /** Galeriden fotoğraf seçtirir ve sıraya iş ekler. mode: biggest | all | shuffle */
        @JavascriptInterface
        public void pick(String mode, boolean hd, int power, boolean sup) {
            pickSuper = sup;
            pickMode = mode;
            pickHd = hd;
            pickPower = power;
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(Intent.createChooser(i, "Fotoğraf seç"), REQ_PICK);
            });
        }

        /** HiOS gibi pil tasarrufu sert olan telefonlar arka plan işini öldürmesin. */
        @JavascriptInterface
        public boolean batteryOk() {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm.isIgnoringBatteryOptimizations(getPackageName());
        }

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

        /** "Yaz, üret": yazılan istekten sahne üretip yüzü yerleştiren iş ekler. */
        @JavascriptInterface
        public void generate(String prompt, String look, boolean hd, int power, boolean sup) {
            try {
                JSONObject j = new JSONObject();
                j.put("id", Long.toString(System.currentTimeMillis(), 36));
                j.put("mode", "gen");
                j.put("super", sup);
                j.put("prompt", prompt);
                j.put("look", look);
                j.put("hd", hd);
                j.put("power", power);
                j.put("input", "");
                j.put("status", "bekliyor");
                j.put("pct", 0);
                j.put("text", "Sırada");
                j.put("t", System.currentTimeMillis());
                Store.add(MainActivity.this, j);
                emit("job", j.toString());
                runOnUiThread(() -> {
                    if (Models.coreReady(MainActivity.this)) WorkService.kick(MainActivity.this);
                    else ModelService.start(MainActivity.this);
                });
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public String jobs() { return Store.jobs(MainActivity.this).toString(); }

        @JavascriptInterface
        public void removeJob(String id) { Store.remove(MainActivity.this, id); }

        @JavascriptInterface
        public void retry(String id, boolean hd, int power) {
            try {
                JSONObject p = new JSONObject();
                p.put("power", power);
                p.put("status", "bekliyor");
                p.put("pct", 0);
                p.put("err", "");
                p.put("hd", hd);
                Store.update(MainActivity.this, id, p);
                runOnUiThread(() -> WorkService.kick(MainActivity.this));
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void save(String id) { runOnUiThread(() -> saveToGallery(id)); }

        @JavascriptInterface
        public void share(String id) { runOnUiThread(() -> shareJob(id)); }

        @JavascriptInterface
        public void checkUpdate() { MainActivity.this.checkUpdate(); }

        @JavascriptInterface
        public void installUpdate(final String url) { runOnUiThread(() -> startInstall(url)); }
    }

    /* ---------- profil ---------- */
    private void buildProfile(List<Bitmap> shots) {
        try {
            if (!Models.ready(this, "det") || !Models.ready(this, "rec")) {
                profileResult(false, "Yüz tanıma modeli daha inmedi. İnince otomatik hazır olacak, biraz bekle.");
                return;
            }
            StringBuilder why = new StringBuilder();
            float[] emb = FaceEngine.get(this).profile(shots, why);
            if (emb == null) { profileResult(false, why.toString()); return; }
            Store.saveProfile(this, emb);
            // küçük yüz resmi (ekranda göstermek için)
            Bitmap first = shots.get(0);
            FaceEngine.Face f = FaceEngine.get(this).biggestFace(first);
            if (f != null) {
                float cx = (f.x1 + f.x2) / 2, cy = (f.y1 + f.y2) / 2, s = Math.max(f.x2 - f.x1, f.y2 - f.y1) * 1.6f;
                int x = (int) Math.max(0, cx - s / 2), y = (int) Math.max(0, cy - s / 2);
                int w = (int) Math.min(first.getWidth() - x, s), h = (int) Math.min(first.getHeight() - y, s);
                Bitmap th = Bitmap.createScaledBitmap(Bitmap.createBitmap(first, x, y, w, h), 256, 256 * h / Math.max(1, w), true);
                Store.writeJpeg(th, new File(Store.pub(this), "profile.jpg"), 90);
                // Süper benzerlik için saç dahil baş fotoğrafı (en fazla 496 px)
                float s2 = Math.max(f.x2 - f.x1, f.y2 - f.y1) * 2.3f;
                int rx = (int) Math.max(0, cx - s2 / 2), ry = (int) Math.max(0, cy - s2 * 0.55f);
                int rw = (int) Math.min(first.getWidth() - rx, s2), rh = (int) Math.min(first.getHeight() - ry, s2 * 1.15f);
                Bitmap ref = Generator.fit(Bitmap.createBitmap(first, rx, ry, rw, rh), 496);
                Store.writeJpeg(ref, new File(Store.pub(this), "ref.jpg"), 93);
            }
            for (Bitmap b : shots) b.recycle();
            profileResult(true, "Yüzün kaydedildi");
        } catch (Throwable e) {
            profileResult(false, "Kaydedilemedi: " + e.getMessage());
        }
    }

    private void profileResult(boolean ok, String msg) {
        try {
            JSONObject o = new JSONObject();
            o.put("ok", ok);
            o.put("msg", msg);
            emit("profile", o.toString());
        } catch (Exception ignored) {}
    }

    @Override
    protected void onActivityResult(int code, int res, Intent data) {
        super.onActivityResult(code, res, data);
        if (res != RESULT_OK || data == null) { emit("pickcancel", "null"); return; }
        if (code == REQ_PICK) {
            final Uri u = data.getData();
            if (u == null) return;
            final String mode = pickMode;
            final boolean hd = pickHd;
            final int power = pickPower;
            final boolean sup = pickSuper && "biggest".equals(pickMode);
            emit("picking", "null");
            new Thread(() -> {
                try {
                    String name = Store.importImage(this, u, "in");
                    JSONObject j = new JSONObject();
                    j.put("id", Long.toString(System.currentTimeMillis(), 36));
                    j.put("mode", mode);
                    j.put("hd", hd);
                    j.put("power", power);
                    j.put("super", sup);
                    j.put("input", name);
                    j.put("status", "bekliyor");
                    j.put("pct", 0);
                    j.put("text", Models.coreReady(this) ? "Sırada" : "Modeller inince başlayacak");
                    j.put("t", System.currentTimeMillis());
                    Store.add(this, j);
                    emit("job", j.toString());
                    runOnUiThread(() -> {
                        if (Models.coreReady(this)) WorkService.kick(this);
                        else ModelService.start(this);
                    });
                } catch (Throwable e) {
                    emit("toast", JSONObject.quote(e instanceof FaceEngine.UserError ? e.getMessage() : "Fotoğraf alınamadı"));
                }
            }).start();
        } else if (code == REQ_PICK_FACE) {
            final List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < Math.min(3, data.getClipData().getItemCount()); i++) uris.add(data.getClipData().getItemAt(i).getUri());
            } else if (data.getData() != null) uris.add(data.getData());
            emit("picking", "null");
            new Thread(() -> {
                try {
                    List<Bitmap> shots = new ArrayList<>();
                    for (Uri u : uris) {
                        String n = Store.importImage(this, u, "face");
                        shots.add(Store.load(this, n));
                        new File(Store.pub(this), n).delete();
                    }
                    buildProfile(shots);
                } catch (Throwable e) {
                    profileResult(false, "Fotoğraf alınamadı");
                }
            }).start();
        }
    }

    /* ---------- galeriye kaydet / paylaş ---------- */
    private void saveToGallery(String id) {
        JSONObject j = Store.find(this, id);
        if (j == null || j.optString("result").isEmpty()) return;
        File f = new File(Store.pub(this), j.optString("result"));
        try {
            String name = "Kilik_" + id + ".jpg";
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Kılık");
                Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                try (OutputStream out = getContentResolver().openOutputStream(uri); InputStream in = new FileInputStream(f)) { copy(in, out); }
            } else {
                if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    pendingSaveId = id;
                    requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
                    return;
                }
                File d = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Kılık");
                d.mkdirs();
                File out = new File(d, name);
                try (InputStream in = new FileInputStream(f); OutputStream o = new FileOutputStream(out)) { copy(in, o); }
                sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(out)));
            }
            emit("toast", JSONObject.quote("Galeriye kaydedildi ✅"));
        } catch (Exception e) {
            emit("toast", JSONObject.quote("Kaydedilemedi: " + e.getMessage()));
        }
    }

    private void shareJob(String id) {
        JSONObject j = Store.find(this, id);
        if (j == null || j.optString("result").isEmpty()) return;
        File f = new File(Store.pub(this), j.optString("result"));
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
        Intent i = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "Paylaş"));
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] b = new byte[64 * 1024];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
    }

    /* ---------- yardımcılar ---------- */
    private static Bitmap decode(String b64) {
        int c = b64.indexOf(',');
        byte[] d = Base64.decode(c >= 0 ? b64.substring(c + 1) : b64, Base64.DEFAULT);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeByteArray(d, 0, d.length, o);
    }

    private String netType() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc == null) return "none";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "wifi";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return cm.isActiveNetworkMetered() ? "cell" : "wifi";
            return cm.isActiveNetworkMetered() ? "cell" : "wifi";
        } catch (Exception e) {
            return "wifi";
        }
    }

    /* ---------- uygulama içi güncelleme ---------- */
    private void checkUpdate() {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try {
                HttpURLConnection c = open(RELEASE_API);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                int st = c.getResponseCode();
                if (st != 200) throw new Exception("GitHub " + st);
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
                File apk = new File(dir, "Kilik.apk");
                HttpURLConnection c = open(url);
                c.setReadTimeout(60000);
                if (c.getResponseCode() != 200) throw new Exception("indirme " + c.getResponseCode());
                long total = c.getContentLengthLong();
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(apk)) {
                    byte[] buf = new byte[64 * 1024];
                    long got = 0;
                    int last = -1, n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        got += n;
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
        c.setRequestProperty("User-Agent", "Kilik/" + versionName() + " (Android; github.com/eLMlfo/T-rk-e)");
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

    private void js(final String code) {
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(code, null); });
    }

    private long versionCode() {
        try {
            PackageInfo p = getPackageManager().getPackageInfo(getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (code == REQ_CAM && pendingCam != null) {
            if (ok) pendingCam.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
            else pendingCam.deny();
            pendingCam = null;
        } else if (code == REQ_NOTIF) {
            emit("notif", ok ? "true" : "false");
        } else if (code == REQ_STORAGE && pendingSaveId != null) {
            String id = pendingSaveId;
            pendingSaveId = null;
            if (ok) saveToGallery(id);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        Events.set(this);
        web.evaluateJavascript("window.dispatchEvent(new Event('appresume'))", null);
        if (pendingInstallUrl != null && (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls())) {
            startInstall(pendingInstallUrl);
        }
    }

    @Override
    protected void onPause() {
        web.onPause();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(window.__back&&window.__back())?'1':'0'", v -> {
            if (v != null && v.contains("1")) return;
            MainActivity.super.onBackPressed();
        });
    }
}
