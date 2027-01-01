package com.elmlfo.demir;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.content.FileProvider;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.graphics.Insets;
import androidx.webkit.WebViewAssetLoader;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Demir Defteri: uygulamanın kendisi assets/www içinde.
 * Bu sınıf sayfayı açar; dinlenme alarmı, titreşim, ekranı açık tutma ve güncelleme işini yapar.
 */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String START = "https://" + HOST + "/assets/www/index.html";
    private static final int REQ_SAVE = 11, REQ_FILE = 12;

    private WebView web;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private PowerManager.WakeLock wake;
    private TextToSpeech tts;
    private volatile boolean ttsOk;

    private float insTop, insBottom;
    private String pendingSave;
    private ValueCallback<Uri[]> fileCb;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        web = new WebView(this);
        web.setBackgroundColor(0xFF1646C9);
        final android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.addView(web, new android.widget.FrameLayout.LayoutParams(-1, -1));
        setContentView(box);
        // Tam ekran: çentik ve alt çubuk payını sayfaya bildir
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(0);
        getWindow().setNavigationBarColor(0);
        if (Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);
        ViewCompat.setOnApplyWindowInsetsListener(box, (v, in) -> {
            Insets b = in.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            int ime = in.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            v.setPadding(b.left, 0, b.right, ime);
            float d = getResources().getDisplayMetrics().density;
            insTop = b.top / d;
            insBottom = ime > 0 ? 0 : b.bottom / d;
            sendInsets();
            return WindowInsetsCompat.CONSUMED;
        });

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .setDomain(HOST)
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        s.setUserAgentString(s.getUserAgentString() + " DemirDefteri/" + versionCode());

        web.addJavascriptInterface(new Bridge(), "Android");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                return loader.shouldInterceptRequest(req.getUrl());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                sendInsets();
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (HOST.equals(u.getHost())) return false;
                // gömülü hoca videosunun kendi içindeki sayfaları
                if (!req.isForMainFrame() && "https".equals(u.getScheme())) return false;
                openExternal(u);
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            // "Yedekten geri yükle" için dosya seçici
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try {
                    startActivityForResult(Intent.createChooser(i, "Yedek dosyasını seç"), REQ_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });

        startTts("com.google.android.tts");
        web.loadUrl(START);
    }

    // ---------- dinlenme alarmı: başka uygulamadayken de çalar ----------

    private final Runnable restDone = () -> {
        try {
            Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            v.vibrate(VibrationEffect.createWaveform(new long[]{0, 250, 120, 250, 120, 400}, -1));
        } catch (Exception ignored) {}
        try {
            final ToneGenerator t = new ToneGenerator(AudioManager.STREAM_MUSIC, 90);
            for (int i = 0; i < 3; i++) ui.postDelayed(() -> t.startTone(ToneGenerator.TONE_PROP_BEEP, 180), i * 300L);
            ui.postDelayed(t::release, 1400);
        } catch (Exception ignored) {}
        release();
    };

    /** Dövüş rauntlarında komutları Türkçe söyler. Google sesi varsa onu, yoksa telefonunkini kullanır. */
    private void startTts(final String engine) {
        TextToSpeech.OnInitListener l = status -> ui.post(() -> {
            int q = TextToSpeech.ERROR;
            try { if (status == TextToSpeech.SUCCESS) q = tts.setLanguage(new java.util.Locale("tr", "TR")); } catch (Exception ignored) {}
            if (status == TextToSpeech.SUCCESS && q >= 0) { ttsOk = true; return; }
            if (engine != null) {
                try { tts.shutdown(); } catch (Exception ignored) {}
                startTts(null);
            }
        });
        try { tts = engine == null ? new TextToSpeech(this, l) : new TextToSpeech(this, l, engine); } catch (Exception ignored) {}
    }

    private void release() {
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Exception ignored) {}
    }

    // ---------- yardımcılar ----------

    private void sendInsets() {
        js("document.documentElement.style.setProperty('--st','" + insTop + "px');document.documentElement.style.setProperty('--sb','" + insBottom + "px')");
    }

    private void js(final String code) {
        ui.post(() -> { if (web != null) web.evaluateJavascript(code, null); });
    }

    private void toast(String m) {
        js("window.toastFromApp && toastFromApp(" + JSONObject.quote(m) + ")");
    }

    private void openExternal(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (ActivityNotFoundException ignored) {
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

    // ---------- dosya kaydet / seç ----------

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_SAVE) {
            String txt = pendingSave;
            pendingSave = null;
            boolean ok = false;
            if (res == RESULT_OK && data != null && data.getData() != null && txt != null) {
                try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
                    out.write(txt.getBytes(StandardCharsets.UTF_8));
                    ok = true;
                } catch (Exception ignored) {
                }
            }
            js("window.onSaved && onSaved(" + ok + ")");
        } else if (req == REQ_FILE) {
            if (fileCb != null) {
                Uri[] r = null;
                if (res == RESULT_OK && data != null && data.getData() != null) r = new Uri[]{data.getData()};
                fileCb.onReceiveValue(r);
                fileCb = null;
            }
        }
    }

    // ---------- güncelleme ----------

    private void downloadAndInstall(final String apkUrl) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            toast("Bir kerelik: \"Bu kaynaktan izin ver\"i aç, sonra geri gelip tekrar Güncelle'ye bas");
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {
            }
            js("window.onUpdateProgress && onUpdateProgress(-1)");
            return;
        }
        new Thread(() -> {
            try {
                File dir = new File(getCacheDir(), "update");
                dir.mkdirs();
                File f = new File(dir, "DemirDefteri.apk");
                HttpURLConnection c = (HttpURLConnection) new URL(apkUrl).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(20000);
                c.setReadTimeout(30000);
                int code = c.getResponseCode();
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
                            if (pct != last && pct < 100) {
                                last = pct;
                                js("window.onUpdateProgress && onUpdateProgress(" + pct + ")");
                            }
                        }
                    }
                }
                Uri uri = FileProvider.getUriForFile(this, "com.elmlfo.demir.files", f);
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(uri, "application/vnd.android.package-archive");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                ui.post(() -> startActivity(i));
                js("window.onUpdateProgress && onUpdateProgress(100)");
            } catch (Exception e) {
                js("window.onUpdateProgress && onUpdateProgress(-1)");
                toast("İndirme olmadı: " + e.getMessage());
            }
        }).start();
    }

    // ---------- JavaScript köprüsü ----------

    private class Bridge {
        @JavascriptInterface
        public boolean speak(String text, float rate) {
            if (!ttsOk || text == null) return false;
            try {
                tts.setSpeechRate(rate <= 0 ? 1f : rate);
                return tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "d") == TextToSpeech.SUCCESS;
            } catch (Exception e) { return false; }
        }

        @JavascriptInterface
        public void stopSpeak() {
            try { if (tts != null) tts.stop(); } catch (Exception ignored) {}
        }

        /** ms sonra çal; 0 iptal eder. */
        @JavascriptInterface
        public void rest(final int ms) {
            ui.post(() -> {
                ui.removeCallbacks(restDone);
                release();
                if (ms <= 0) return;
                try {
                    if (wake == null) wake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "demir:dinlenme");
                    wake.setReferenceCounted(false);
                    wake.acquire(Math.min(ms, 900000) + 3000L);
                } catch (Exception ignored) {}
                ui.postDelayed(restDone, ms);
            });
        }

        @JavascriptInterface
        public void buzz(int ms) {
            try {
                ((Vibrator) getSystemService(VIBRATOR_SERVICE)).vibrate(VibrationEffect.createOneShot(Math.max(1, Math.min(ms, 500)), VibrationEffect.DEFAULT_AMPLITUDE));
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void keepOn(final boolean on) {
            ui.post(() -> {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        /** Açık zeminli ekranda saat ve pil simgeleri koyu olsun. */
        @JavascriptInterface
        public void bars(final boolean light) {
            ui.post(() -> {
                androidx.core.view.WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), web);
                c.setAppearanceLightStatusBars(light);
                c.setAppearanceLightNavigationBars(light);
            });
        }

        @JavascriptInterface
        public int versionCode() {
            return MainActivity.this.versionCode();
        }

        @JavascriptInterface
        public String versionName() {
            return MainActivity.this.versionName();
        }

        @JavascriptInterface
        public void installUpdate(String url) {
            if (url == null || !url.startsWith("https://github.com/eLMlfo/T-rk-e/releases/download/")) {
                js("window.onUpdateProgress && onUpdateProgress(-1)");
                return;
            }
            downloadAndInstall(url);
        }

        @JavascriptInterface
        public void saveFile(final String name, final String mime, final String text) {
            ui.post(() -> {
                pendingSave = text;
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType(mime == null ? "text/plain" : mime);
                i.putExtra(Intent.EXTRA_TITLE, name);
                try {
                    startActivityForResult(i, REQ_SAVE);
                } catch (ActivityNotFoundException e) {
                    pendingSave = null;
                    js("window.onSaved && onSaved(false)");
                }
            });
        }

        @JavascriptInterface
        public void copy(String text) {
            ui.post(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("Demir Defteri yedeği", text));
            });
        }

        @JavascriptInterface
        public void open(String url) {
            if (url != null && url.startsWith("https://")) ui.post(() -> openExternal(Uri.parse(url)));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        web.evaluateJavascript("window.dispatchEvent(new Event('appresume'))", null);
    }

    @Override
    protected void onPause() {
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        try { if (tts != null) tts.shutdown(); } catch (Exception ignored) {}
        ui.removeCallbacks(restDone);
        release();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.onBack ? onBack() : false", v -> {
            if (!"true".equals(v)) MainActivity.super.onBackPressed();
        });
    }
}
