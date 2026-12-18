package com.elmlfo.ingilizce;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Sıfırdan İngilizce: dersler assets/www/index.html içinde.
 * Bu sınıf sayfayı açar; sesi Android'in kendi konuşma motoruyla (TextToSpeech) çalar,
 * güncellemeyi indirip kurar, yedek dosyasını kaydeder.
 */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String START = "https://" + HOST + "/assets/www/index.html";
    private static final String GOOGLE_TTS = "com.google.android.tts";
    private static final int REQ_SAVE = 11, REQ_FILE = 12;

    private WebView web;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextToSpeech tts;
    private volatile String ttsState = "init";
    private boolean triedDefault = false;
    private int uttN = 0;

    private String pendingSave;
    private ValueCallback<Uri[]> fileCb;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        web = new WebView(this);
        web.setBackgroundColor(0xFFFFFFFF);
        final android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.addView(web, new android.widget.FrameLayout.LayoutParams(-1, -1));
        setContentView(box);
        if (Build.VERSION.SDK_INT >= 30) {
            box.setOnApplyWindowInsetsListener((v, in) -> {
                android.graphics.Insets bars = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = in.getInsets(android.view.WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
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
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        s.setUserAgentString(s.getUserAgentString() + " SifirdanIngilizce/" + versionCode());

        web.addJavascriptInterface(new Bridge(), "Android");
        web.addJavascriptInterface(new TtsBridge(), "AndroidTTS");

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

        startTts(isInstalled(GOOGLE_TTS) ? GOOGLE_TTS : null);
        web.loadUrl(START);
    }

    // ---------- ses (TextToSpeech) ----------

    private boolean isInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** engine null ise telefonun varsayılan motoru kullanılır. */
    private void startTts(final String engine) {
        ttsState = "init";
        TextToSpeech.OnInitListener l = status -> {
            if (status != TextToSpeech.SUCCESS) {
                if (engine != null && !triedDefault) {
                    triedDefault = true;
                    try { tts.shutdown(); } catch (Exception ignored) {}
                    startTts(null);
                } else ttsState = "none";
                return;
            }
            int r = setEnglish();
            if (r < 0 && engine != null && !triedDefault) {
                // Google motorunda İngilizce yoksa varsayılan motoru dene (ör. Samsung)
                triedDefault = true;
                try { tts.shutdown(); } catch (Exception ignored) {}
                startTts(null);
                return;
            }
            ttsState = r >= 0 ? "ok" : (r == TextToSpeech.LANG_MISSING_DATA ? "nodata" : "nolang");
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {
                    if (id != null && !id.startsWith("u-")) js("window.onTtsStart && onTtsStart(" + JSONObject.quote(id) + ")");
                }
                @Override public void onDone(String id) {
                    js("window.onTtsDone && onTtsDone(" + JSONObject.quote(id == null ? "" : id) + ")");
                }
                @Override public void onError(String id) {
                    js("window.onTtsDone && onTtsDone(" + JSONObject.quote(id == null ? "" : id) + ")");
                }
            });
        };
        tts = engine == null ? new TextToSpeech(this, l) : new TextToSpeech(this, l, engine);
    }

    private int setEnglish() {
        int r = TextToSpeech.LANG_NOT_SUPPORTED;
        for (Locale loc : new Locale[]{Locale.US, Locale.UK, Locale.ENGLISH}) {
            try {
                r = tts.setLanguage(loc);
            } catch (Exception e) {
                r = TextToSpeech.LANG_NOT_SUPPORTED;
            }
            if (r >= 0) break;
        }
        return r;
    }

    private class TtsBridge {
        @JavascriptInterface
        public String status() {
            // Kullanıcı ses paketini sonradan yüklediyse tekrar dene
            if (("nodata".equals(ttsState) || "nolang".equals(ttsState)) && tts != null) {
                int r = setEnglish();
                if (r >= 0) ttsState = "ok";
            }
            return ttsState;
        }

        @JavascriptInterface
        public void speak(String text, float rate, String id, float pitch, boolean flush) {
            if (tts == null || !"ok".equals(ttsState) || text == null) return;
            try {
                tts.setSpeechRate(rate <= 0 ? 1f : rate);
                tts.setPitch(pitch <= 0 ? 1f : pitch);
                Bundle p = new Bundle();
                p.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC);
                String uid = (id == null || id.isEmpty()) ? "u-" + (uttN++) : id;
                tts.speak(text, flush ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, p, uid);
            } catch (Exception ignored) {
            }
        }

        @JavascriptInterface
        public void stop() {
            try { if (tts != null) tts.stop(); } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public int volume() {
            try {
                return ((AudioManager) getSystemService(AUDIO_SERVICE)).getStreamVolume(AudioManager.STREAM_MUSIC);
            } catch (Exception e) {
                return -1;
            }
        }

        @JavascriptInterface
        public void installVoice() {
            ui.post(() -> {
                try {
                    Intent i = new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA);
                    if (isInstalled(GOOGLE_TTS)) i.setPackage(GOOGLE_TTS);
                    startActivity(i);
                } catch (Exception e) {
                    openExternal(Uri.parse("market://details?id=" + GOOGLE_TTS));
                }
            });
        }

        @JavascriptInterface
        public void openSettings() {
            ui.post(() -> {
                try {
                    startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
                } catch (Exception e) {
                    try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) {}
                }
            });
        }
    }

    // ---------- yardımcılar ----------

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
                File f = new File(dir, "SifirdanIngilizce.apk");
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
                Uri uri = FileProvider.getUriForFile(this, "com.elmlfo.ingilizce.files", f);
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
                cm.setPrimaryClip(ClipData.newPlainText("Notlarım", text));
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
        try { if (tts != null) tts.stop(); } catch (Exception ignored) {}
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        try { if (tts != null) tts.shutdown(); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.onBack ? onBack() : false", v -> {
            if (!"true".equals(v)) MainActivity.super.onBackPressed();
        });
    }
}
