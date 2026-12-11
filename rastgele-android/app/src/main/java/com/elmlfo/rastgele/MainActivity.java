package com.elmlfo.rastgele;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rastgele: uygulamanın tamamı assets/www/index.html içindedir; bu sınıf onu güvenli bir WebView'da açar,
 * sayfaya internet köprüsü (CORS'suz GET) ve uygulama içi güncelleme sağlar.
 */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String START = "https://" + HOST + "/assets/www/index.html";
    private static final String RELEASE_API = "https://api.github.com/repos/eLMlfo/T-rk-e/releases/tags/rastgele-apk";
    private static final int REQ_LOC = 7;

    private WebView web;
    private GeolocationPermissions.Callback pendingGeo;
    private String pendingOrigin;
    private String pendingInstallUrl;
    private volatile boolean downloading;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(0xFF071D25);
        setContentView(web);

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
        s.setUserAgentString(s.getUserAgentString() + " RastgeleApp/" + versionName());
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
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (ActivityNotFoundException ignored) {
                }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    cb.invoke(origin, true, false);
                } else {
                    pendingGeo = cb;
                    pendingOrigin = origin;
                    requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
                }
            }
        });

        if (state != null) web.restoreState(state);
        else web.loadUrl(START);
    }

    /* ---------- Sayfaya açılan köprü ---------- */
    private class Bridge {
        @JavascriptInterface
        public String appVersion() {
            return versionName() + " (" + versionCode() + ")";
        }

        @JavascriptInterface
        public void http(final String id, final String url) {
            new Thread(() -> {
                int status = 0;
                String body = "";
                try {
                    HttpURLConnection c = open(url);
                    status = c.getResponseCode();
                    InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
                    body = in == null ? "" : new String(readAll(in), StandardCharsets.UTF_8);
                    c.disconnect();
                } catch (Exception e) {
                    status = 0;
                    body = String.valueOf(e.getMessage());
                }
                js("window.__nh&&window.__nh(" + JSONObject.quote(id) + "," + status + "," + JSONObject.quote(body) + ")");
            }).start();
        }

        @JavascriptInterface
        public void checkUpdate() {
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
                    try {
                        r.put("ok", false);
                        r.put("err", String.valueOf(e.getMessage()));
                    } catch (Exception ignored) {
                    }
                }
                js("window.__upd&&window.__upd(" + r + ")");
            }).start();
        }

        @JavascriptInterface
        public void installUpdate(final String url) {
            runOnUiThread(() -> startInstall(url));
        }
    }

    private void startInstall(String url) {
        if (downloading) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !getPackageManager().canRequestPackageInstalls()) {
            pendingInstallUrl = url;
            state("izin", 0);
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
                File apk = new File(dir, "Rastgele.apk");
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
                        if (pct != last && pct % 4 == 0) {
                            last = pct;
                            state("indiriliyor", pct);
                        }
                    }
                }
                c.disconnect();
                state("kur", 100);
                Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", apk);
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(uri, "application/vnd.android.package-archive");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                runOnUiThread(() -> startActivity(i));
            } catch (Exception e) {
                state("hata", 0);
            } finally {
                downloading = false;
            }
        }).start();
    }

    private void state(String st, int pct) {
        js("window.__updState&&window.__updState(" + JSONObject.quote(st) + "," + pct + ")");
    }

    private HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "Rastgele/" + versionName() + " (Android; github.com/eLMlfo/T-rk-e)");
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
        runOnUiThread(() -> web.evaluateJavascript(code, null));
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
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == REQ_LOC && pendingGeo != null) {
            boolean ok = false;
            for (int r : res) ok |= r == PackageManager.PERMISSION_GRANTED;
            pendingGeo.invoke(pendingOrigin, ok, false);
            pendingGeo = null;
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
        web.evaluateJavascript("window.dispatchEvent(new Event('appresume'))", null);
        if (pendingInstallUrl != null && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || getPackageManager().canRequestPackageInstalls())) {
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
            if (web.canGoBack()) web.goBack();
            else MainActivity.super.onBackPressed();
        });
    }
}
