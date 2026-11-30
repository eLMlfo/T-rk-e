// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.service.voice

import android.content.Context
import android.util.Log
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Oyundaki asıl seslerden dublaj sesi. Kayıtlar yalnız bu telefonda kalır, hiçbir yere gönderilmez.
 *
 * - Karakter sesi: konuşan adı olan her replikte, replik bitince oyuncunun o andaki sesi örnek olarak saklanır;
 *   karakter sonraki repliklerinde Türkçeyi kendi sesiyle söyler (bekleme yok).
 * - Birebir duygu: repliğin ilk saniyesi dinlenir ve bu replik o kayıtla (aynı ton, aynı şiddet) seslendirilir;
 *   Türkçe, asıl repliğin hemen arkasından gelir.
 */
class VoiceClone(context: Context, private val genderOf: (String) -> Boolean?) {
    private val dir = File(context.applicationContext.filesDir, "tts-clones").apply { mkdirs() }
    private val prefs = context.applicationContext.getSharedPreferences("voice-clone-3", Context.MODE_PRIVATE)
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var lineCounter = 0
    /** Son replik başlangıcı (sonraki replik gelince öncekinin kaydı orada biter). */
    @Volatile private var lastStart = 0L

    init {
        // Eski replik kayıtları birikmesin.
        dir.listFiles()?.filter { it.name.startsWith("l_") }?.forEach { it.delete() }
        // Adsız konuşmacılar ("_SES3") oturuma özel: önceki oturumun _SES3'ü başka biriydi.
        val stale = prefs.all.keys.filter { it.contains("._SES") }
        if (stale.isNotEmpty()) {
            val edit = prefs.edit()
            stale.forEach { key -> (prefs.all[key] as? String)?.let { File(dir, "$it.wav").delete() }; edit.remove(key) }
            edit.apply()
        }
        // Önceki sürümlerin örnekleri (cinsiyet denetimsiz, sonra ayırma cızırtılı) bir kez silinir.
        for (old in listOf("voice-clone", "voice-clone-2")) {
            val prefsOld = context.applicationContext.getSharedPreferences(old, Context.MODE_PRIVATE)
            if (prefsOld.all.isNotEmpty()) {
                prefsOld.all.values.filterIsInstance<String>().forEach { File(dir, "$it.wav").delete() }
                prefsOld.edit().clear().apply()
            }
        }
    }

    /**
     * Karakterin oyundan kopyalanan sesi (dosya adı, uzantısız) ya da null. [female] verilirse (bu replikte ölçülen ya da
     * karakterin bilinen cinsiyeti) kaydın cinsiyeti tutmuyorsa kullanılmaz: erkeğe kadın sesi çıkmaz.
     */
    fun characterVoice(speaker: String?, female: Boolean? = null): String? {
        val key = speaker?.let(::key) ?: return null
        val name = prefs.getString("voice.$key", null) ?: return null
        if (!File(dir, "$name.wav").exists()) return null
        val recorded = if (prefs.contains("female.$key")) prefs.getBoolean("female.$key", false) else null
        if (female != null && recorded != null && female != recorded) return null
        return name
    }

    /**
     * Replik ekrana geldi: [startMs] oyun sesi saatinde repliğin tahmini başlangıcı. Replik bitince (sonraki replik
     * gelince ya da en geç 6 sn sonra) karakterin örneği güncellenir.
     */
    fun lineStarted(speaker: String?, startMs: Long) {
        val previous = lastStart
        lastStart = startMs
        if (speaker == null) return
        val key = key(speaker)
        scheduler.schedule({ capture(key, startMs) }, 6, TimeUnit.SECONDS)
        if (previous == 0L) return
    }

    /** Adı sonradan (ses izinden) bulunan konuşmacı için örnek kaydını planlar. */
    fun schedule(speaker: String, startMs: Long) {
        val key = key(speaker)
        scheduler.schedule({ capture(key, startMs) }, 6, TimeUnit.SECONDS)
    }

    private fun capture(key: String, startMs: Long) {
        try {
            val next = lastStart.takeIf { it > startMs } ?: Long.MAX_VALUE
            val end = minOf(startMs + 6_000, next - 100)
            if (end - startMs < 1_200) return
            val clip = GameAudio.clip(startMs, end) ?: return
            if (clip.seconds < 1.5 || clip.voicedRatio < 0.5 || clip.rms < 1_200) return
            // Arkada müzik/efekt varsa ya da telsiz sesiyse örnek yapılmaz: motor o sesleri de kopyalar.
            if (!clip.promptable) return
            // Kayıttaki sesin cinsiyeti karakterinkiyle tutmalı: araya giren başka konuşmacı ya da müzik kaydedilmez.
            val analysis = VoiceAnalysis.analyze(clip.pcm, GameAudio.OUT_RATE)
            // Sakin eşiklerle ölçülür; belirsiz kayıt saklanmaz.
            val female = analysis.female ?: return
            val known = genderOf(key)
            if (known != null && known != female) return
            if (analysis.voicedRatio < 0.3) return
            // Örnek birikir: aynı karakterin temiz replikleri 8 saniyeye kadar art arda eklenir (uzun örnek = daha
            // doğru ses). Dolunca ses sabitlenir, oyun boyunca değişmez.
            val score = minOf(clip.seconds, 6.0) * clip.voicedRatio * analysis.voicedRatio
            val versions = prefs.getInt("ver.$key", 0)
            val previous = prefs.getString("voice.$key", null)?.let { GameAudio.readWav(File(dir, "$it.wav")) }
            if (previous != null && previous.seconds >= 7.5) return
            val combined = if (previous != null) {
                val gap = ShortArray(GameAudio.OUT_RATE / 5)
                val room = (8.0 * GameAudio.OUT_RATE).toInt() - previous.pcm.size - gap.size
                if (room < GameAudio.OUT_RATE) return
                val fresh = clip.prompt ?: clip.pcm
                GameAudio.Clip(previous.pcm + gap + fresh.copyOf(minOf(fresh.size, room)))
            } else clip
            val version = versions + 1
            val name = "c_${abs(key.hashCode())}_$version"
            GameAudio.writeWav(combined, File(dir, "$name.wav"))
            prefs.getString("voice.$key", null)?.let { File(dir, "$it.wav").delete() }
            prefs.edit().putString("voice.$key", name).putInt("ver.$key", version).putFloat("score.$key", score.toFloat())
                .putBoolean("female.$key", female).apply()
            Log.i(TAG, "$key sesi güncellendi (${"%.1f".format(combined.seconds)} sn, puan ${"%.2f".format(score)})")
        } catch (error: Throwable) {
            Log.w(TAG, "örnek", error)
        }
    }

    /**
     * Birebir duygu: repliğin ilk [listenMs]'i gelene kadar bekler ve o kaydı bu repliğin sesi yapar. Kayıt
     * konuşma içermiyorsa null (karakter sesi ya da hazır ses kullanılır).
     */
    fun lineVoice(startMs: Long, listenMs: Long = 1_400): String? {
        val until = startMs + listenMs
        while (GameAudio.nowMs() < until) Thread.sleep(40)
        val clip = GameAudio.clip(startMs, until) ?: return null
        if (clip.seconds < 0.8 || clip.voicedRatio < 0.4 || clip.rms < 1_000 || !clip.promptable) return null
        val name = "l_${++lineCounter % 50}"
        GameAudio.writeWav(clip, File(dir, "$name.wav"))
        return "$name-$lineCounter"
    }

    /** Birebir duygu: bu repliğin zaten alınmış kaydını sesin örneği yapar. */
    fun lineVoiceFrom(clip: GameAudio.Clip): String? {
        if (clip.seconds < 0.6 || !clip.promptable) return null
        val name = "l_${++lineCounter % 50}"
        GameAudio.writeWav(clip, File(dir, "$name.wav"))
        return "$name-$lineCounter"
    }

    /** Ses sunucusu için: adın dosyası (l_x-sayaç adresi önbellek için benzersiz, dosya l_x). */
    fun file(name: String): File? {
        val base = name.substringBefore('-')
        if (!base.startsWith("c_") && !base.startsWith("l_")) return null
        return File(dir, "$base.wav").takeIf { it.exists() }
    }

    fun forget() {
        dir.listFiles()?.forEach { it.delete() }
        prefs.edit().clear().apply()
    }

    fun close() = scheduler.shutdownNow()

    private fun key(speaker: String) = speaker.uppercase(Locale.ROOT).trim()

    companion object {
        private const val TAG = "VoiceClone"
        @Volatile var current: VoiceClone? = null
    }
}
