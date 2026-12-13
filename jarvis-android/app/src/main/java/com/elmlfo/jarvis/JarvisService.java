package com.elmlfo.jarvis;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Jarvis'in kalbi: arka planda çalışır, kask interkomunun tuşuyla ya da uygulamadaki düğmeyle dinler,
 * Gemini'ye sorar, cevabı sesli okur, istenirse WhatsApp/SMS bildirimine cevap yazar.
 */
public class JarvisService extends Service implements TextToSpeech.OnInitListener {
    static final String ACTION_LISTEN = "com.elmlfo.jarvis.LISTEN";
    static final String ACTION_STOP = "com.elmlfo.jarvis.STOP";
    static final String CH = "jarvis";
    static volatile JarvisService instance;
    static volatile String state = "Kapalı";

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService ex = Executors.newSingleThreadExecutor();
    private final List<JSONObject> history = new ArrayList<>();
    private TextToSpeech tts;
    private boolean ttsReady, listening, thinking, scoOn, listenAfterSpeech;
    private SpeechRecognizer sr;
    private MediaSession ms;
    private AudioManager am;
    private Inbox.Msg pendingReplyTo;
    private String pendingReplyText;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH, "Jarvis", NotificationManager.IMPORTANCE_LOW));
        Notification n = notification();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        else startForeground(1, n);
        tts = new TextToSpeech(this, this);
        setupMediaSession();
        state = "Hazır";
        JLog.add("Jarvis açıldı");
    }

    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent talk = PendingIntent.getService(this, 1, new Intent(this, JarvisService.class).setAction(ACTION_LISTEN), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 2, new Intent(this, JarvisService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Jarvis dinlemeye hazır")
            .setContentText("Kasktaki müzik tuşuna bas ve konuş")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Konuş", talk).build())
            .addAction(new Notification.Action.Builder(null, "Kapat", stop).build())
            .build();
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        String a = i == null ? null : i.getAction();
        if (ACTION_STOP.equals(a)) { stopSelf(); return START_NOT_STICKY; }
        if (ACTION_LISTEN.equals(a)) h.post(this::toggleListen);
        return START_STICKY;
    }

    @Override
    public void onInit(int status) {
        if (status != TextToSpeech.SUCCESS) { JLog.add("Sesli okuma motoru açılamadı"); return; }
        int r = tts.setLanguage(new Locale("tr", "TR"));
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) JLog.add("Türkçe ses paketi yok; ayarlardan indir");
        tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) {}
            @Override public void onError(String id) {}
            @Override public void onDone(String id) {
                if ("son".equals(id) && listenAfterSpeech) { listenAfterSpeech = false; h.postDelayed(() -> listen(), 300); }
            }
        });
        ttsReady = true;
        say("Jarvis hazır.", false);
    }

    private void setupMediaSession() {
        ms = new MediaSession(this, "Jarvis");
        ms.setCallback(new MediaSession.Callback() {
            @Override
            public boolean onMediaButtonEvent(Intent i) {
                KeyEvent e = Build.VERSION.SDK_INT >= 33 ? i.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class) : i.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if (e == null) return super.onMediaButtonEvent(i);
                int c = e.getKeyCode();
                boolean ours = c == KeyEvent.KEYCODE_HEADSETHOOK || c == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    || c == KeyEvent.KEYCODE_MEDIA_PLAY || c == KeyEvent.KEYCODE_MEDIA_PAUSE;
                if (!ours) return super.onMediaButtonEvent(i);
                if (e.getAction() == KeyEvent.ACTION_UP) h.post(JarvisService.this::toggleListen);
                return true;
            }
            @Override public void onPlay() { h.post(JarvisService.this::toggleListen); }
            @Override public void onPause() { h.post(JarvisService.this::toggleListen); }
        });
        ms.setPlaybackState(new PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE)
            .setState(PlaybackState.STATE_PLAYING, 0, 1f).build());
        ms.setActive(true);
    }

    // ---------- Dinleme ----------

    void toggleListen() {
        if (listening) { if (sr != null) sr.stopListening(); return; }
        if (tts != null && tts.isSpeaking()) { tts.stop(); listenAfterSpeech = false; }
        listen();
    }

    private void listen() {
        if (listening || thinking) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { say("Bu telefonda ses tanıma bulunamadı. Google uygulaması gerekli.", false); return; }
        listening = true;
        state = "Dinliyor";
        startSco();
        beep(ToneGenerator.TONE_PROP_BEEP);
        h.postDelayed(this::startRecognizer, scoOn ? 800 : 250);
    }

    private void startRecognizer() {
        if (sr == null) {
            sr = SpeechRecognizer.createSpeechRecognizer(this);
            sr.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {}
                @Override public void onPartialResults(Bundle b) {}
                @Override public void onEvent(int t, Bundle b) {}
                @Override public void onError(int err) {
                    listening = false;
                    stopSco();
                    state = "Hazır";
                    if (err == SpeechRecognizer.ERROR_NO_MATCH || err == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) beep(ToneGenerator.TONE_PROP_NACK);
                    else { JLog.add("Ses tanıma hatası " + err); say("Seni duyamadım.", false); }
                }
                @Override public void onResults(Bundle b) {
                    listening = false;
                    stopSco();
                    ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (r == null || r.isEmpty() || r.get(0).trim().isEmpty()) { state = "Hazır"; beep(ToneGenerator.TONE_PROP_NACK); return; }
                    handle(r.get(0).trim());
                }
            });
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L);
        try { sr.startListening(i); }
        catch (Exception e) { listening = false; stopSco(); state = "Hazır"; JLog.add("Dinleme başlamadı: " + e.getMessage()); }
    }

    private void startSco() {
        scoOn = false;
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                    if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                        am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                        scoOn = am.setCommunicationDevice(d);
                        break;
                    }
                }
            } else if (am.isBluetoothScoAvailableOffCall() && am.isBluetoothA2dpOn()) {
                am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                am.startBluetoothSco();
                am.setBluetoothScoOn(true);
                scoOn = true;
            }
        } catch (Exception e) { scoOn = false; }
    }

    private void stopSco() {
        if (!scoOn) return;
        try {
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice();
            else { am.setBluetoothScoOn(false); am.stopBluetoothSco(); }
            am.setMode(AudioManager.MODE_NORMAL);
        } catch (Exception ignored) {}
        scoOn = false;
    }

    private void beep(int tone) {
        try {
            ToneGenerator g = new ToneGenerator(scoOn ? AudioManager.STREAM_VOICE_CALL : AudioManager.STREAM_MUSIC, 70);
            g.startTone(tone, 150);
            h.postDelayed(g::release, 400);
        } catch (Exception ignored) {}
    }

    // ---------- Anlama ve eylem ----------

    private void handle(String text) {
        JLog.add("Sen: " + text);
        String low = text.toLowerCase(new Locale("tr", "TR"));

        if (pendingReplyTo != null) {
            Inbox.Msg to = pendingReplyTo;
            String msg = pendingReplyText;
            pendingReplyTo = null;
            pendingReplyText = null;
            if (low.matches(".*\\b(evet|gönder|tamam|olur)\\b.*")) { sendReply(to, msg); return; }
            say("Göndermedim.", false);
            return;
        }
        if (low.length() < 25 && low.matches(".*\\b(sus|dur|iptal|boş ver|kapat)\\b.*")) {
            if (tts != null) tts.stop();
            state = "Hazır";
            return;
        }
        if (low.length() < 40 && low.contains("mesaj") && (low.contains("oku") || low.contains("ne var") || low.contains("kim"))) {
            if (!BuildConfig.MESAJ) { say("Bu sürüm mesajları okuyamıyor. Mesaj okuyan sürüm Jarvis Tam.", false); return; }
            readMessages(null);
            return;
        }
        thinking = true;
        state = "Düşünüyor";
        ex.execute(() -> {
            Brain.Reply r = Brain.ask(this, text, history);
            h.post(() -> { thinking = false; apply(r); });
        });
    }

    private void apply(Brain.Reply r) {
        String say = Anon.unmask(r.say);
        JSONArray a = r.actions;
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject act = a.optJSONObject(i);
            if (act == null) continue;
            String type = act.optString("type");
            if ("reply".equals(type)) {
                String name = Anon.name(act.optString("to"));
                String msg = Anon.unmask(act.optString("text"));
                Inbox.Msg m = name == null ? null : Inbox.latestFrom(name);
                if (m == null) { say = name + " için cevap yazabileceğim bir mesaj bulamadım."; continue; }
                if (!m.canReply()) { say = name + " mesajının bildiriminde cevap düğmesi yok, yazamadım."; continue; }
                if (Prefs.confirmSend(this)) {
                    pendingReplyTo = m;
                    pendingReplyText = msg;
                    say(name + " kişisine şunu yazayım mı: " + msg, true);
                    return;
                }
                if (!sendReply(m, msg)) say = name + " kişisine gönderemedim.";
            } else if ("read".equals(type)) {
                String from = act.optString("from");
                readMessages(from.isEmpty() || "all".equalsIgnoreCase(from) ? null : Anon.name(from));
                return;
            } else if ("note".equals(type)) {
                Prefs.addNote(this, Anon.unmask(act.optString("text")));
                JLog.add("Not alındı");
            }
        }
        if (say == null || say.trim().isEmpty()) say = "Tamam.";
        say(say, r.listen);
    }

    private boolean sendReply(Inbox.Msg m, String text) {
        boolean ok = Inbox.reply(this, m, text);
        if (ok) { m.read = true; JLog.add("Gönderildi → " + m.sender + ": " + text); }
        return ok;
    }

    private void readMessages(String sender) {
        List<Inbox.Msg> list = Inbox.unread(sender);
        if (list.isEmpty()) { say(sender == null ? "Yeni mesaj yok." : sender + " kişisinden yeni mesaj yok.", false); return; }
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (Inbox.Msg m : list) {
            if (n++ >= 6) break;
            b.append(m.sender).append(" yazdı: ").append(m.text).append(". ");
            m.read = true;
        }
        say(b.toString(), false);
    }

    /** Bildirim dinleyicisi yeni mesaj getirdiğinde. */
    void onIncoming(Inbox.Msg m) {
        h.post(() -> {
            if (!Prefs.readIncoming(this) || listening || thinking) return;
            m.read = true;
            say(m.sender + " yazdı: " + m.text, false);
        });
    }

    void say(String text, boolean thenListen) {
        JLog.add("Jarvis: " + text);
        state = "Hazır";
        if (!ttsReady) return;
        listenAfterSpeech = thenListen;
        Bundle p = new Bundle();
        p.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC);
        tts.speak(text, TextToSpeech.QUEUE_ADD, p, "son");
    }

    @Override
    public void onDestroy() {
        instance = null;
        state = "Kapalı";
        stopSco();
        if (sr != null) sr.destroy();
        if (tts != null) tts.shutdown();
        if (ms != null) ms.release();
        ex.shutdownNow();
        JLog.add("Jarvis kapandı");
        super.onDestroy();
    }
}
