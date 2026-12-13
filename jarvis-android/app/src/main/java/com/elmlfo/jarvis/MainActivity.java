package com.elmlfo.jarvis;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Tek ekran: Jarvis'i aç, izinleri ver, Gemini anahtarını gir, olanları gör. */
public class MainActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private TextView status, log, perms;
    private Button power;
    private EditText key, model, beyinUrl, beyinPass;
    private CheckBox readIncoming, confirm;

    private static final int FG = Color.parseColor("#E5E9F0"), DIM = Color.parseColor("#94A3B8"), ACCENT = Color.parseColor("#38BDF8");

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        l.setPadding(pad, dp(28), pad, pad);
        sv.addView(l);
        setContentView(sv);

        TextView title = text(l, "Jarvis", 30, FG);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        status = text(l, "", 16, ACCENT);

        power = button(l, "Jarvis'i aç", true);
        power.setOnClickListener(v -> togglePower());
        Button talk = button(l, "Konuş", false);
        talk.setOnClickListener(v -> {
            if (JarvisService.instance == null) togglePower();
            h.postDelayed(() -> startService(new Intent(this, JarvisService.class).setAction(JarvisService.ACTION_LISTEN)), 600);
        });
        text(l, "Kaskta: interkomun müzik (oynat/durdur) tuşuna bas, bip sesinden sonra konuş. Başka uygulamada müzik çalıyorsa tuş ona gidebilir.", 13, DIM);

        header(l, "İzinler");
        perms = text(l, "", 14, FG);
        if (BuildConfig.MESAJ) {
            Button notif = button(l, "Mesajları okuma izni ver", false);
            notif.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        } else {
            text(l, "Bu temel sürüm mesaj okumaz. Mesaj okuyan sürüm Jarvis-Tam.apk.", 13, DIM);
        }
        Button battery = button(l, "Pil kısıtlamasını kaldır", false);
        battery.setOnClickListener(v -> {
            android.widget.Toast.makeText(this, "Listede Jarvis'i bul, \"Kısıtlama yok\" ya da \"Optimize etme\" seç", android.widget.Toast.LENGTH_LONG).show();
            try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
            catch (Exception e) { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); }
        });

        header(l, "Beyin (ücretsiz Gemini)");
        text(l, "Gemini anahtarını Google AI Studio'dan alırsın. Lead botundaki anahtar da olur ama ikisi aynı günlük sınırı paylaşır.", 13, DIM);
        key = field(l, "Gemini API anahtarı", true);
        model = field(l, "Model (boş bırak: otomatik)", false);
        text(l, "Jarvis Beyin kurulunca (isteğe bağlı) adresini ve şifresini yaz; o zaman anahtar telefonda durmaz.", 13, DIM);
        beyinUrl = field(l, "Jarvis Beyin adresi (https://...)", false);
        beyinPass = field(l, "Jarvis Beyin şifresi", true);
        readIncoming = check(l, "Gelen mesajları sesli oku");
        if (!BuildConfig.MESAJ) readIncoming.setVisibility(android.view.View.GONE);
        confirm = check(l, "Mesaj göndermeden önce bana sor");
        Button save = button(l, "Kaydet", true);
        save.setOnClickListener(v -> { saveSettings(); status.setText("Kaydedildi"); });
        text(l, "Gizlilik: Gemini'nin ücretsiz katmanında giden metni Google okuyabilir. Jarvis kişi adlarını \"Kişi 1\" gibi takma adla, telefon, e-posta ve IBAN'ları etiketle değiştirip öyle gönderir.", 12, DIM);

        header(l, "Olanlar");
        log = text(l, "", 13, FG);
        log.setTextIsSelectable(true);

        loadSettings();
        askRuntimePermissions();
    }

    @Override protected void onResume() { super.onResume(); tick(); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacksAndMessages(null); saveSettings(); }

    private void tick() {
        boolean on = JarvisService.instance != null;
        status.setText("Durum: " + JarvisService.state);
        power.setText(on ? "Jarvis'i kapat" : "Jarvis'i aç");
        perms.setText(permLine());
        log.setText(JLog.text());
        h.postDelayed(this::tick, 1000);
    }

    private String permLine() {
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        String enabled = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        boolean notif = enabled != null && enabled.contains(new ComponentName(this, NotifListener.class).flattenToString());
        String notifPart = BuildConfig.MESAJ ? (notif ? "✓" : "✗") + " Mesajları okuma   " : "";
        PowerManager pm = getSystemService(PowerManager.class);
        boolean bat = pm.isIgnoringBatteryOptimizations(getPackageName());
        return (mic ? "✓" : "✗") + " Mikrofon   " + notifPart + (bat ? "✓" : "✗") + " Pil";
    }

    private void togglePower() {
        if (JarvisService.instance != null) {
            stopService(new Intent(this, JarvisService.class));
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askRuntimePermissions();
            status.setText("Önce mikrofon iznini ver");
            return;
        }
        saveSettings();
        startForegroundService(new Intent(this, JarvisService.class));
    }

    private void askRuntimePermissions() {
        List<String> need = new ArrayList<>();
        need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (Build.VERSION.SDK_INT >= 31) need.add(Manifest.permission.BLUETOOTH_CONNECT);
        List<String> missing = new ArrayList<>();
        for (String p : need) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) missing.add(p);
        if (!missing.isEmpty()) requestPermissions(missing.toArray(new String[0]), 7);
    }

    private void loadSettings() {
        SharedPreferences p = Prefs.p(this);
        key.setText(p.getString("key", ""));
        model.setText(p.getString("model", ""));
        beyinUrl.setText(p.getString("beyin_url", ""));
        beyinPass.setText(p.getString("beyin_pass", ""));
        readIncoming.setChecked(p.getBoolean("read_incoming", true));
        confirm.setChecked(p.getBoolean("confirm_send", false));
    }

    private void saveSettings() {
        Prefs.p(this).edit()
            .putString("key", key.getText().toString().trim())
            .putString("model", model.getText().toString().trim())
            .putString("beyin_url", beyinUrl.getText().toString().trim())
            .putString("beyin_pass", beyinPass.getText().toString().trim())
            .putBoolean("read_incoming", readIncoming.isChecked())
            .putBoolean("confirm_send", confirm.isChecked())
            .apply();
    }

    // ---------- küçük görünüm yardımcıları ----------

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(LinearLayout l, String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setPadding(0, dp(4), 0, dp(4));
        l.addView(t);
        return t;
    }

    private void header(LinearLayout l, String s) {
        TextView t = text(l, s, 18, FG);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(22), 0, dp(6));
    }

    private Button button(LinearLayout l, String s, boolean main) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(main ? Color.parseColor("#0A0E14") : FG);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        if (main) bg.setColor(ACCENT); else { bg.setColor(Color.parseColor("#14202E")); bg.setStroke(dp(1), Color.parseColor("#334155")); }
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        b.setGravity(Gravity.CENTER);
        l.addView(b);
        return b;
    }

    private EditText field(LinearLayout l, String hint, boolean secret) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(DIM);
        e.setTextColor(FG);
        e.setSingleLine(true);
        e.setInputType(secret ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        l.addView(e);
        return e;
    }

    private CheckBox check(LinearLayout l, String s) {
        CheckBox c = new CheckBox(this);
        c.setText(s);
        c.setTextColor(FG);
        c.setTextSize(15);
        l.addView(c);
        return c;
    }
}
