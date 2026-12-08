// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import android.widget.Toast
import com.couchsubs.mobile.service.voice.CharacterCast
import com.couchsubs.mobile.service.voice.GeminiSpeech
import com.couchsubs.mobile.service.voice.LocalCast
import com.couchsubs.mobile.service.voice.LocalTts
import com.couchsubs.mobile.service.voice.TurkishSpeech
import java.io.ByteArrayOutputStream
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Türkçe çeviriyi sesli okur (telefon modunda gözü TV'de tutmak için).
 *
 * Sıra, kesme yok: her satır sıraya girer ve sonuna kadar okunur; yeni satır eskisini kesmez. Sıra birikirse okuma
 * hızlanır (yapay zekâ sesinde perde korunarak); çok birikirse en eski bekleyen satır bütünüyle atlanır, çalan cümle
 * yarıda kalmaz. Çok bekleyip bayatlamış satır da atlanır.
 *
 * İki ses motoru:
 * - Yapay zekâ (Gemini TTS, anahtar gerekir): her karaktere ayrı gerçekçi ses, oyundaki İngilizce repliğin duygusuyla
 *   oyunculuk; ses akışlı gelir ve sıradaki satır önceden hazırlanır, gecikme kısalır.
 * - Telefon (Android TextToSpeech): internetsiz, ücretsiz; yapay zekâ kotası dolarsa ya da hata verirse otomatik
 *   olarak buna dönülür.
 */
class SubtitleVoice(context: Context, private val settings: Settings) {
    interface Settings {
        /** 0 normal, 1 hızlı, 2 çok hızlı (taban hız; birikince ayrıca hızlanır). */
        val speed: Int
        val characterVoices: Boolean
        /** 0 telefon, 1 Gemini hızlı, 2 Gemini en kaliteli, 3 telefon içi yapay zekâ (internetsiz, Pocket TTS Turkish). */
        val engine: Int
        val geminiKey: String?
        /** Oyundaki asıl seslerden: 0 kapalı, 1 karakterin kendi sesi (anında), 2 birebir duygu (asıl repliğin arkasından). */
        val clone: Int
    }

    private class Line(
        val speaker: String?, val text: String, val source: String, val game: String?, val context: List<String>,
        val newTurn: Boolean = false,
        /** Oyun sesi saatinde repliğin tahmini başlangıcı (0: bilinmiyor). */
        val startMs: Long = 0,
    ) {
        val at: Long = SystemClock.elapsedRealtime()
        /** Yapay zekâ sesinin PCM'i üretildikçe buraya yazılır. */
        val pcm = ByteArrayOutputStream()
        @Volatile var requested = false
        @Volatile var done = false
        @Volatile var failed = false
        @Volatile var cancelled = false
        @Volatile var started = false
        /** Asıl repliğe göre çalma ayarı (perde, hız çarpanı). */
        @Volatile var pitch = 1f
        @Volatile var speedFactor = 1f
        val lock = Object()
    }

    private val app = context.applicationContext
    private val queue = ArrayDeque<Line>()
    private val recent = ArrayDeque<String>()
    private val queueLock = Object()
    @Volatile private var running = true
    @Volatile private var aiPausedUntil = 0L
    @Volatile private var lastLineAt = 0L
    @Volatile private var gapMs = 3_500.0
    private fun averageGap() = gapMs
    private val synth = Executors.newFixedThreadPool(3)
    /** Telefon içi motor: işlemciyi paylaşmasın diye cümleler tek tek (sıradaki, çalan sırasında hazırlanır). */
    private val localSynth = Executors.newSingleThreadExecutor()
    private val localCast = LocalCast(app)
    private val clone = com.couchsubs.mobile.service.voice.VoiceClone(app) { localCast.genderOf(it) }
        .also { com.couchsubs.mobile.service.voice.VoiceClone.current = it }
    /** Karakterin (adsızsa cinsiyetin) olağan sesi: duyguyu buna göre ölçeriz. */
    private val baselines = HashMap<String, com.couchsubs.mobile.service.voice.VoiceAnalysis.Result>()
    /** Adsız konuşmacıların ses izi defteri (oturum boyunca). */
    private val book = com.couchsubs.mobile.service.voice.SpeakerBook(threshold = 6.0)
    /** Diyalog sesi kapalı mı: art arda konuşmasız gelen replik sayısı. */
    @Volatile private var silentLines = 0
    private val cast = CharacterCast(app) { settings.geminiKey?.takeIf { it.isNotBlank() } }

    // Telefon sesi
    @Volatile private var phoneReady = false
    private var phoneVoices: List<Voice> = emptyList()
    private var phoneMain: Voice? = null
    @Volatile private var utteranceDone: CountDownLatch? = null
    private val tts: TextToSpeech = TextToSpeech(app) { status -> onPhoneInit(status) }

    // Yapay zekâ sesi
    private var track: AudioTrack? = null
    private var framesWritten = 0L

    init {
        Thread({ playLoop() }, "CouchSubs voice").apply { isDaemon = true; start() }
        LocalTts.init(app)
        // Telefon içi motor seçiliyse çeviri başlarken açılır; ilk cümle beklemesin.
        if (settings.engine == 3 && LocalTts.modelReady()) localSynth.execute { LocalTts.start() }
    }

    private fun warn(message: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(app, message, Toast.LENGTH_LONG).show() }
    }

    private fun onPhoneInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            Log.w(TAG, "TextToSpeech başlatılamadı: $status")
            if (!aiUsable()) warn("Sesli okuma açılamadı: telefonda konuşma motoru yok. Play Store'dan \"Google Konuşma Hizmetleri\"ni kur.")
            return
        }
        val result = tts.setLanguage(TURKISH)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            if (!aiUsable()) warn("Türkçe ses yüklü değil: Ayarlar > Metin okuma > Google > Türkçe sesi indir.")
            return
        }
        phoneVoices = runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet())
            .filter { it.locale.language == "tr" && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
            .sortedWith(compareByDescending<Voice> { it.quality }.thenByDescending { it.isNetworkConnectionRequired }.thenBy { it.name })
        phoneMain = phoneVoices.firstOrNull()
        phoneMain?.let { runCatching { tts.voice = it } }
        tts.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { utteranceDone?.countDown() }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { utteranceDone?.countDown() }
            override fun onError(utteranceId: String?, errorCode: Int) { utteranceDone?.countDown() }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { utteranceDone?.countDown() }
        })
        phoneReady = true
    }

    private fun aiUsable() = when (settings.engine) {
        0 -> false
        3 -> LocalTts.modelReady()
        else -> !settings.geminiKey.isNullOrBlank() && SystemClock.elapsedRealtime() >= aiPausedUntil
    }

    /** [source] oyundaki İngilizce satır (konuşan adı buradan alınır), [translation] Türkçesi, [game] paketin adı. */
    fun say(source: String, translation: String, game: String? = null, latencyMs: Int? = null) {
        if (!running) return
        val now = SystemClock.elapsedRealtime()
        if (lastLineAt > 0) gapMs = gapMs * 0.6 + (now - lastLineAt).coerceIn(1_000L, 8_000L) * 0.4
        lastLineAt = now
        val speaker = speakerOf(source) ?: speakerOf(translation)
        val text = stripLabel(translation)
        if (text.isEmpty()) return
        val line: Line
        synchronized(queueLock) {
            val dash = source.trimStart().let { it.startsWith("-") || it.startsWith("–") || it.startsWith("—") }
            // Replik, altyazının ekrana geldiği kareden biraz önce başlamıştır.
            val audioNow = com.couchsubs.mobile.service.voice.GameAudio.nowMs()
            val start = if (audioNow > 0) audioNow - (latencyMs ?: 300) - 250 else 0L
            line = Line(speaker, text.trimStart('-', '–', '—', ' '), stripLabel(source), game, recent.toList(), dash, start)
            if (settings.engine == 3 && settings.clone > 0 && start > 0) clone.lineStarted(speaker, start)
            if (speaker != null && speaker != lastSpeaker) { otherSpeaker = lastSpeaker; lastSpeaker = speaker }
            recent.addLast((speaker?.let { "$it: " } ?: "") + stripLabel(source))
            while (recent.size > 3) recent.removeFirst()
            queue.addLast(line)
            // Çok birikirse en eski bekleyen (henüz çalmaya başlamamış) satır atlanır.
            while (queue.count { !it.started } > MAX_WAITING) {
                val oldest = queue.firstOrNull { !it.started } ?: break
                oldest.cancelled = true
                queue.remove(oldest)
            }
            queueLock.notifyAll()
        }
        if (aiUsable()) startSynthesis(line)
    }

    private fun startSynthesis(line: Line) {
        if (settings.engine == 3) return startLocal(line)
        val key = settings.geminiKey ?: return
        val model = if (settings.engine == 2) GeminiSpeech.MODEL else GeminiSpeech.MODEL_FAST
        val voice = if (settings.characterVoices) cast.voiceFor(line.speaker, line.game) else cast.narrator
        val style = styleFor(line)
        line.requested = true
        synth.execute {
            try {
                if (!line.cancelled) {
                    GeminiSpeech.stream(key, model, voice, Emotion.of(line.source).tag + line.text, style, { line.cancelled || !running }) { chunk ->
                        synchronized(line.lock) { line.pcm.write(chunk); line.lock.notifyAll() }
                    }
                }
            } catch (error: GeminiSpeech.RateLimited) {
                Log.w(TAG, "Gemini kota: ${error.message}")
                if (SystemClock.elapsedRealtime() >= aiPausedUntil) warn("Yapay zekâ sesinin ücretsiz kotası doldu; bir dakikalığına telefon sesi kullanılıyor.")
                aiPausedUntil = SystemClock.elapsedRealtime() + 60_000
                line.failed = true
            } catch (error: GeminiSpeech.Rejected) {
                Log.w(TAG, "Gemini red ${error.status}: ${error.message}")
                if (error.status == 400 || error.status == 401 || error.status == 403 || error.status == 404) {
                    val detail = Regex("\"message\"\\s*:\\s*\"([^\"]{0,120})").find(error.message.orEmpty())?.groupValues?.get(1).orEmpty()
                    if (SystemClock.elapsedRealtime() >= aiPausedUntil) warn("Yapay zekâ sesi çalışmadı (${error.status}), telefon sesi kullanılıyor. $detail")
                    aiPausedUntil = SystemClock.elapsedRealtime() + 5 * 60_000
                }
                line.failed = true
            } catch (error: Throwable) {
                Log.w(TAG, "Gemini ses", error)
                line.failed = true
            } finally {
                synchronized(line.lock) { line.done = true; line.lock.notifyAll() }
            }
        }
    }

    /** Telefon içi motor: duygu etiketi İngilizce asıl replikten, ses karakter kadrosundan. */
    /**
     * Telefon içi dublaj. "Akıllı" modda (varsayılan) repliğin asıl sesinin ilk ~0,7 saniyesi dinlenir: perdeden
     * konuşanın cinsiyeti (erkeğe kadın sesi çıkmaz), karakterin olağan sesine göre şiddet ve perdeden duygu çıkarılır;
     * Türkçe o duygunun etiketiyle, karakterin kendi sesiyle üretilir ve asıl repliğin şiddetine/perdesine yaklaştırılır.
     * "Birebir duygu" modunda repliğin kendi kaydı sesin örneği olur. "Hızlı" modda hiç beklenmez.
     */
    private fun startLocal(line: Line) {
        // Oyun sesi alınmıyorsa (kapalı ya da bağlantı için kapatıldı) dinleme beklemesi yapılmaz.
        val mode = if (com.couchsubs.mobile.service.voice.GameAudio.active) settings.clone else 0
        val textEmotion = TurkishSpeech.guess(line.source)
        val question = line.source.trimEnd().endsWith("?")
        if (mode == 0 || line.startMs <= 0) {
            val female = localCast.genderOf(line.speaker)
            val voice = if (settings.characterVoices) localCast.voiceFor(line.speaker, female) else LocalCast.MALE_NARRATOR
            if (useReady(line, voice, textEmotion)) return
            synthesize(line, voice, TurkishSpeech.prepare(line.text, textEmotion), 1.0)
            return
        }
        line.requested = true
        localSynth.execute {
            try {
                if (line.cancelled || !running) return@execute
                val listen = if (mode == 2) 1_400L else 700L
                val until = line.startMs + listen
                val deadline = android.os.SystemClock.elapsedRealtime() + listen + 1_500
                while (com.couchsubs.mobile.service.voice.GameAudio.nowMs() < until &&
                    android.os.SystemClock.elapsedRealtime() < deadline && running) Thread.sleep(30)
                val clipAudio = com.couchsubs.mobile.service.voice.GameAudio.clip(line.startMs, until)
                val analysis = clipAudio?.let { com.couchsubs.mobile.service.voice.VoiceAnalysis.analyze(it.pcm, com.couchsubs.mobile.service.voice.GameAudio.OUT_RATE) }
                // Bütün repliklerin olağan şiddeti: bağırmada erkek perdesinin tizleşmesini hesaba katmak için.
                val usual = synchronized(baselines) { baselines["_tümü"] }?.loudnessDb
                val measured = analysis?.gender(usual)
                // Adsız replik: ses izinden kim olduğu bulunur ("_SES3"), aynı kişi hep aynı sesle konuşur.
                val speaker = line.speaker ?: if (clipAudio != null && analysis != null && analysis.voicedRatio >= 0.3) {
                    com.couchsubs.mobile.service.voice.SpeakerPrint.of(clipAudio.pcm, com.couchsubs.mobile.service.voice.GameAudio.OUT_RATE, analysis.pitchHz)
                        ?.let { book.identify(it) }?.also { clone.schedule(it, line.startMs) }
                } else null
                // Oyunda diyalog sesi kapalıysa öğrenecek ses yok: kullanıcı bir kez uyarılır.
                if (clipAudio != null) {
                    silentLines = if ((analysis?.voicedRatio ?: 0.0) < 0.08) silentLines + 1 else 0
                    if (silentLines == 8) warnOnce("Oyunun diyalog sesi kapalı ya da çok kısık görünüyor. Karakter sesleri ve duygu oyunun sesinden öğrenildiği için GTA'da diyalog sesini sıfıra indirme (%30 yeterli).")
                }
                val female = measured ?: localCast.genderOf(speaker)
                val baseKey = speaker ?: if (female == true) "_kadın" else "_erkek"
                val baseline = synchronized(baselines) { baselines[baseKey] }
                val emotion = if (analysis != null) com.couchsubs.mobile.service.voice.VoiceAnalysis.emotion(analysis, baseline, textEmotion, question) else textEmotion
                var gain = 1.0
                if (analysis != null && analysis.pitchHz > 0) {
                    val delivery = com.couchsubs.mobile.service.voice.VoiceAnalysis.delivery(analysis, baseline)
                    line.pitch = delivery.pitch
                    line.speedFactor = delivery.speed
                    synchronized(baselines) {
                        baselines[baseKey] = com.couchsubs.mobile.service.voice.VoiceAnalysis.blend(baseline, analysis)
                        baselines["_tümü"] = com.couchsubs.mobile.service.voice.VoiceAnalysis.blend(baselines["_tümü"], analysis)
                    }
                    gain = delivery.gain
                }
                val cast = when {
                    !settings.characterVoices -> if (female == true) LocalCast.FEMALE_NARRATOR else LocalCast.MALE_NARRATOR
                    speaker != null && speaker.startsWith("_SES") -> pseudoVoice(speaker, female)
                    else -> localCast.voiceFor(speaker, measured)
                }
                val character = clone.characterVoice(speaker, female) ?: cast
                // Repliğin kendi kaydı sesin örneği olur: birebir modda hep, akıllı modda güçlü duygularda (bağırma,
                // şaşkınlık, üzüntü) — o anki ton ve şiddet en iyi böyle aktarılır. Kayıt temiz ve cinsiyeti tutmalı.
                val strong = emotion == com.couchsubs.mobile.service.voice.LocalEmotion.ANGRY ||
                    emotion == com.couchsubs.mobile.service.voice.LocalEmotion.SURPRISED ||
                    emotion == com.couchsubs.mobile.service.voice.LocalEmotion.SAD
                val useOwn = (mode == 2 || strong) && clipAudio != null && analysis != null &&
                    analysis.voicedRatio >= (if (mode == 2) 0.35 else 0.5) && (female == null || measured == null || measured == female)
                val voice = if (useOwn) clone.lineVoiceFrom(clipAudio!!) ?: character else character
                if (useReady(line, voice, emotion)) return@execute
                streamInto(line, voice, TurkishSpeech.prepare(line.text, emotion), gain)
            } catch (error: Throwable) {
                Log.w(TAG, "telefon içi ses", error)
                line.failed = true
                (LocalTts.state.value as? LocalTts.State.Failed)?.let { warnOnce(it.message) }
            } finally {
                synchronized(line.lock) { line.done = true; line.lock.notifyAll() }
            }
        }
    }

    /** Adsız (ses izinden bulunan) konuşmacıya cinsiyetine uygun, oturum boyunca sabit bir hazır ses. */
    private val pseudo = HashMap<String, String>()
    private fun pseudoVoice(name: String, female: Boolean?): String = synchronized(pseudo) {
        pseudo[name]?.takeIf { female == null || LocalCast.isFemale(it) == female }?.let { return it }
        val pool = if (female == true) LocalCast.FEMALE_POOL else LocalCast.MALE_POOL
        val used = pseudo.values.toSet()
        val voice = pool.firstOrNull { it !in used } ?: pool[(name.removePrefix("_SES").toIntOrNull() ?: 0) % pool.size]
        pseudo[name] = voice
        voice
    }

    private fun synthesize(line: Line, voice: String, text: String, gainValue: Double) {
        line.requested = true
        localSynth.execute {
            try {
                if (!line.cancelled && running) streamInto(line, voice, text, gainValue)
            } catch (error: Throwable) {
                Log.w(TAG, "telefon içi ses", error)
                line.failed = true
                (LocalTts.state.value as? LocalTts.State.Failed)?.let { warnOnce(it.message) }
            } finally {
                synchronized(line.lock) { line.done = true; line.lock.notifyAll() }
            }
        }
    }

    /** Motorun ürettiği PCM'i [gainValue] ile (asıl repliğin şiddetine göre) satıra yazar. */
    private fun streamInto(line: Line, voice: String, text: String, gainValue: Double) {
        LocalTts.stream(text, voice, { line.cancelled || !running }) { chunk ->
            val out = if (gainValue in 0.97..1.03) chunk else applyGain(chunk, gainValue)
            synchronized(line.lock) { line.pcm.write(out); line.lock.notifyAll() }
        }
    }

    private fun applyGain(chunk: ByteArray, g: Double): ByteArray {
        val out = chunk.copyOf()
        var i = 0
        while (i + 1 < out.size) {
            val v = ((out[i].toInt() and 0xff) or (out[i + 1].toInt() shl 8)).toShort()
            val scaled = (v * g).toInt().coerceIn(-32768, 32767)
            out[i] = scaled.toByte(); out[i + 1] = (scaled shr 8).toByte()
            i += 2
        }
        return out
    }

    // ---- Sıradaki replikleri önceden seslendirme (paket sırası) ----
    private class Ready(val key: String, val emotion: com.couchsubs.mobile.service.voice.LocalEmotion?) {
        val pcm = ByteArrayOutputStream()
        @Volatile var done = false
        @Volatile var failed = false
    }
    private val readyLock = Object()
    private val ready = LinkedHashMap<String, Ready>()
    @Volatile private var lastSpeaker: String? = null
    @Volatile private var otherSpeaker: String? = null

    private fun readyKey(text: String, voice: String) = voice + "|" + text.trim().lowercase(Locale.ROOT)

    private fun predictVoice(speaker: String?): String? =
        (if (settings.clone >= 1) clone.characterVoice(speaker, localCast.genderOf(speaker)) else null) ?: localCast.peek(speaker)

    /**
     * Paketteki sıradaki replikler ([next], Türkçe): oyunlar konuşmaları dosyada sırayla tuttuğu için bunlar büyük
     * ihtimalle birazdan ekrana gelecek. Konuşmada sıra karşıdakine geçer: ilk tahmin karşı konuşmacının, ikincisi şimdiki
     * konuşmacının sesiyle önceden üretilir. Tahmin tutarsa ses ekrana gelir gelmez başlar.
     */
    fun prefetch(next: List<String>) {
        if (!running || settings.engine != 3 || settings.clone == 2 || !LocalTts.ready || next.isEmpty()) return
        val speakers = listOf(otherSpeaker ?: lastSpeaker, lastSpeaker)
        next.take(2).forEachIndexed { i, turkish ->
            val clean = stripLabel(turkish)
            val voice = predictVoice(speakers[i]) ?: return@forEachIndexed
            val key = readyKey(clean, voice)
            val guessed = TurkishSpeech.guessTurkish(clean)
            val entry = synchronized(readyLock) {
                if (ready.containsKey(key)) return@forEachIndexed
                Ready(key, guessed).also {
                    ready[key] = it
                    while (ready.size > 8) ready.remove(ready.keys.first())
                }
            }
            val text = TurkishSpeech.prepare(clean, guessed)
            localSynth.execute {
                try {
                    if (running) LocalTts.stream(text, voice, { !running }) { chunk -> synchronized(entry) { entry.pcm.write(chunk) } }
                } catch (error: Throwable) {
                    entry.failed = true
                } finally {
                    entry.done = true
                }
            }
        }
    }

    /** Önceden hazırlanmış ses varsa satıra kopyalar. */
    private fun useReady(line: Line, voice: String, emotion: com.couchsubs.mobile.service.voice.LocalEmotion?): Boolean {
        val key = readyKey(line.text, voice)
        val entry = synchronized(readyLock) { ready[key] } ?: return false
        // Önceden hazırlanan ses, asıl replikten ölçülen duyguyla tutmuyorsa kullanılmaz (duygu önce gelir).
        if (!entry.done || entry.failed || entry.emotion != emotion) return false
        synchronized(readyLock) { ready.remove(key) }
        val bytes = synchronized(entry) { entry.pcm.toByteArray() }
        if (bytes.isEmpty()) return false
        line.requested = true
        synchronized(line.lock) { line.pcm.write(bytes); line.done = true; line.lock.notifyAll() }
        return true
    }

    @Volatile private var lastWarning = ""
    private fun warnOnce(message: String) {
        if (message == lastWarning) return
        lastWarning = message
        warn(message)
    }

    /**
     * Oyunculuk talimatı: kısa ve net (uzun talimat hem gecikmeyi artırır hem modeli şaşırtır). Duygu, oyundaki
     * İngilizce asıl repliğin noktalamasından ve sözcüklerinden çıkarılır ([Emotion]).
     */
    private fun styleFor(line: Line): String {
        val emotion = Emotion.of(line.source)
        val who = line.speaker?.let { "as $it, " } ?: ""
        return "${emotion.style}; ${who}real person in a gritty crime drama, natural spoken Turkish, fast pace, no pauses"
    }

    private fun playLoop() {
        while (running) {
            val line: Line = synchronized(queueLock) {
                while (running && queue.isEmpty()) queueLock.wait()
                if (!running) return
                queue.first().also { it.started = true }
            }
            try {
                val age = SystemClock.elapsedRealtime() - line.at
                if (!line.cancelled && age < STALE_MS) {
                    val waiting = synchronized(queueLock) { queue.size - 1 }
                    val tryAi = line.requested && !(line.done && line.failed && line.pcm.size() == 0)
                    if (!(tryAi && playAi(line, waiting))) speakPhone(line, waiting)
                }
            } catch (error: InterruptedException) {
                return
            } catch (error: Throwable) {
                Log.w(TAG, "oynatma", error)
            } finally {
                synchronized(queueLock) { queue.remove(line) }
            }
        }
    }

    /** Akışlı PCM'i çalar; hiç ses gelmezse false (satır telefon sesiyle okunur). */
    private fun playAi(line: Line, waiting: Int): Boolean {
        val out = ensureTrack() ?: return false
        val base = when (settings.speed) { 1 -> 1.1f; 2 -> 1.2f; else -> 1.0f }
        val speed = (base + waiting * 0.2f).coerceAtMost(1.5f)
        runCatching { out.playbackParams = PlaybackParams().setSpeed((speed * line.speedFactor).coerceIn(0.8f, 1.6f)).setPitch(1f) }
        var offset = 0
        val firstDeadline = SystemClock.elapsedRealtime() +
            if (settings.engine == 3) (if (LocalTts.ready) LOCAL_FIRST_AUDIO_TIMEOUT_MS else LOCAL_START_TIMEOUT_MS) else FIRST_AUDIO_TIMEOUT_MS
        while (running && !line.cancelled) {
            var timedOut = false
            val chunk: ByteArray = synchronized(line.lock) {
                while (running && !line.done && line.pcm.size() <= offset) {
                    if (offset == 0 && SystemClock.elapsedRealtime() > firstDeadline) { timedOut = true; break }
                    line.lock.wait(50)
                }
                val all = line.pcm.toByteArray()
                if (all.size > offset) all.copyOfRange(offset, all.size) else ByteArray(0)
            }
            if (timedOut) { line.cancelled = true; return false }
            if (chunk.isEmpty()) break
            val even = chunk.size - chunk.size % 2
            if (even == 0) { if (line.done) break else continue }
            out.write(chunk, 0, even)
            offset += even
            framesWritten += even / 2
        }
        if (offset == 0) return false
        drain(out)
        return true
    }

    private fun ensureTrack(): AudioTrack? {
        track?.let { return it }
        return runCatching {
            val min = AudioTrack.getMinBufferSize(GeminiSpeech.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(GeminiSpeech.SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(min * 2, GeminiSpeech.SAMPLE_RATE))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build().also { it.play(); track = it; framesWritten = 0 }
        }.onFailure { Log.w(TAG, "AudioTrack", it) }.getOrNull()
    }

    /** Yazılan ses bitene kadar bekler (sonraki satır üstüne binmesin). */
    private fun drain(out: AudioTrack) {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        while (running && SystemClock.elapsedRealtime() < deadline) {
            val head = out.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            if (head >= framesWritten) break
            Thread.sleep(20)
        }
    }

    private fun speakPhone(line: Line, waiting: Int) {
        if (!phoneReady) return
        val base = when (settings.speed) { 1 -> 1.15f; 2 -> 1.3f; else -> 1.0f }
        val gap = averageGap()
        val needed = line.text.length / 14.0 * 1000.0
        val catchUp = if (gap > 0) (needed / (gap * 0.9)).toFloat() else 1f
        var rate = maxOf(base + waiting * 0.25f, base * catchUp).coerceAtMost(MAX_PHONE_RATE)
        var pitch = 1.0f
        var voice = phoneMain
        if (line.speaker != null && settings.characterVoices) {
            val hash = abs(line.speaker.hashCode())
            pitch = PITCHES[hash % PITCHES.size]
            val good = phoneVoices.filter { it.quality >= (phoneMain?.quality ?: 0) && it.isNetworkConnectionRequired == phoneMain?.isNetworkConnectionRequired }
            if (good.size > 1) voice = good[hash % good.size]
        }
        val sentence = line.text
        val letters = sentence.filter { it.isLetter() }
        val shouting = letters.length >= 4 && letters.count { it.isUpperCase() } > letters.length * 0.8
        when {
            shouting || sentence.endsWith("!") -> { pitch *= 1.12f; rate *= 1.08f }
            sentence.endsWith("?") -> pitch *= 1.06f
            sentence.endsWith("...") || sentence.endsWith("…") -> { pitch *= 0.95f; rate *= 0.92f }
        }
        val spoken = if (shouting) sentence.lowercase(TURKISH).replaceFirstChar { it.titlecase(TURKISH) } else sentence
        if (voice != null && voice != tts.voice) runCatching { tts.voice = voice }
        tts.setSpeechRate(rate.coerceIn(0.8f, MAX_PHONE_RATE + 0.1f))
        tts.setPitch(pitch.coerceIn(0.75f, 1.35f))
        val latch = CountDownLatch(1)
        utteranceDone = latch
        tts.speak(spoken, TextToSpeech.QUEUE_ADD, Bundle(), "line-${line.at}")
        latch.await(20, TimeUnit.SECONDS)
    }

    /** Konuşan adı ("Jason: …", "JASON: …", "Old Man: …"): uygulamanın altyazı kurallarıyla (SpeakerPrefix). */
    private fun speakerOf(text: String): String? =
        com.couchsubs.mobile.core.SpeakerPrefix.split(text)?.name?.uppercase(Locale.ROOT)

    private fun stripLabel(text: String): String =
        (com.couchsubs.mobile.core.SpeakerPrefix.split(text)?.body ?: text).trim()

    fun close() {
        running = false
        synchronized(queueLock) { queue.forEach { it.cancelled = true }; queueLock.notifyAll() }
        utteranceDone?.countDown()
        synth.shutdownNow()
        localSynth.shutdownNow()
        clone.close()
        cast.close()
        runCatching { tts.stop(); tts.shutdown() }
        runCatching { track?.pause(); track?.flush(); track?.release() }
        track = null
    }

    private companion object {
        const val TAG = "SubtitleVoice"
        val TURKISH = Locale("tr", "TR")
        const val MAX_PHONE_RATE = 1.75f
        /** Çalan satırın arkasında en çok bu kadar satır bekler; fazlası (en eskisi) atlanır. */
        const val MAX_WAITING = 1
        /** Bu kadar beklemiş satır artık sahneyle uyuşmaz, okunmaz. */
        const val STALE_MS = 5_000L
        /** Yapay zekâ sesi bu sürede başlamazsa satır telefon sesiyle okunur. */
        const val FIRST_AUDIO_TIMEOUT_MS = 3_500L
        const val LOCAL_FIRST_AUDIO_TIMEOUT_MS = 4_000L
        /** Motor ilk kez açılırken (model belleğe yüklenir) ilk satır biraz daha beklenebilir. */
        const val LOCAL_START_TIMEOUT_MS = 20_000L
        val PITCHES = floatArrayOf(1.0f, 0.88f, 1.12f, 0.94f, 1.06f, 0.82f, 1.18f)
    }
}
