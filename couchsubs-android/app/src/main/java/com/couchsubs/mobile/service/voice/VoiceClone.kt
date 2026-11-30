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
class VoiceClone(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "tts-clones").apply { mkdirs() }
    private val prefs = context.applicationContext.getSharedPreferences("voice-clone", Context.MODE_PRIVATE)
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var lineCounter = 0
    /** Son replik başlangıcı (sonraki replik gelince öncekinin kaydı orada biter). */
    @Volatile private var lastStart = 0L

    init {
        // Eski replik kayıtları birikmesin.
        dir.listFiles()?.filter { it.name.startsWith("l_") }?.forEach { it.delete() }
    }

    /** Karakterin kayıtlı sesi (dosya adı, uzantısız) ya da null. */
    fun characterVoice(speaker: String?): String? {
        val key = speaker?.let(::key) ?: return null
        val name = prefs.getString("voice.$key", null) ?: return null
        return name.takeIf { File(dir, "$it.wav").exists() }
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

    private fun capture(key: String, startMs: Long) {
        try {
            val next = lastStart.takeIf { it > startMs } ?: Long.MAX_VALUE
            val end = minOf(startMs + 6_000, next - 100)
            if (end - startMs < 1_200) return
            val clip = GameAudio.clip(startMs, end) ?: return
            if (clip.seconds < 1.2 || clip.voicedRatio < 0.45 || clip.rms < 1_200) return
            // Daha uzun ve daha dolu örnek daha iyi ses verir: eskisinden kötüyse saklanmaz.
            val score = minOf(clip.seconds, 6.0) * clip.voicedRatio
            val old = prefs.getFloat("score.$key", 0f)
            if (score < old * 0.85) return
            val version = prefs.getInt("ver.$key", 0) + 1
            val name = "c_${abs(key.hashCode())}_$version"
            GameAudio.writeWav(clip, File(dir, "$name.wav"))
            prefs.getString("voice.$key", null)?.let { File(dir, "$it.wav").delete() }
            prefs.edit().putString("voice.$key", name).putInt("ver.$key", version).putFloat("score.$key", score.toFloat()).apply()
            Log.i(TAG, "$key sesi güncellendi (${"%.1f".format(clip.seconds)} sn, puan ${"%.2f".format(score)})")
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
        if (clip.seconds < 0.8 || clip.voicedRatio < 0.4 || clip.rms < 1_000) return null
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
