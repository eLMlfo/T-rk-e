// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.service.voice

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Oyundaki asıl repliğin sesinden ölçümler (Android'e bağlı değil; JVM testleriyle denetlenir): perde (F0), perdenin
 * dalgalanması, ses şiddeti ve konuşma oranı. Bunlarla konuşanın cinsiyeti ve repliğin duygusu/tonu kestirilir.
 */
object VoiceAnalysis {
    data class Result(
        /** Konuşulan karelerde perdenin ortancası (Hz); konuşma bulunamazsa 0. */
        val pitchHz: Double,
        /** Perdenin yarım ton cinsinden standart sapması (tonlamanın canlılığı). */
        val pitchSpreadSemitones: Double,
        /** Konuşulan karelerin ortalama şiddeti (dBFS). */
        val loudnessDb: Double,
        /** Konuşulan (perdeli) karelerin oranı. */
        val voicedRatio: Double,
    ) {
        /** true kadın, false erkek, null emin değil (sakin konuşma eşikleri; bağıran erkek perdesi yükselir). */
        val female: Boolean? get() = gender(null)

        /**
         * Cinsiyet: perde 150 Hz'in altı erkek, 195 Hz'in üstü kadın; arası belirsiz. Replik olağan şiddetin ([usualDb])
         * 4 dB üstündeyse (bağırma) erkek sesi de tizleşir: kadın için 235 Hz aranır. Emin olunmayan replik oy vermez.
         */
        fun gender(usualDb: Double?): Boolean? {
            if (pitchHz <= 0 || voicedRatio < 0.15) return null
            val shouting = usualDb != null && loudnessDb - usualDb >= 4
            return when {
                pitchHz <= 150 -> false
                pitchHz >= (if (shouting) 235.0 else 195.0) -> true
                else -> null
            }
        }
    }

    private const val FRAME = 1024
    private const val HOP = 512

    fun analyze(pcm: ShortArray, rate: Int): Result {
        if (pcm.size < FRAME) return Result(0.0, 0.0, -90.0, 0.0)
        val minLag = rate / 330 // ~330 Hz üst sınır
        val maxLag = rate / 70  // ~70 Hz alt sınır
        val pitches = ArrayList<Double>()
        val loud = ArrayList<Double>()
        var frames = 0
        val x = DoubleArray(FRAME)
        var start = 0
        while (start + FRAME <= pcm.size) {
            frames++
            var energy = 0.0
            var mean = 0.0
            for (i in 0 until FRAME) mean += pcm[start + i]
            mean /= FRAME
            for (i in 0 until FRAME) { x[i] = pcm[start + i] - mean; energy += x[i] * x[i] }
            val rms = sqrt(energy / FRAME)
            if (rms > 300) {
                // Normalleştirilmiş özilinti: en güçlü periyot.
                var bestLag = 0
                var best = 0.0
                for (lag in minLag..minOf(maxLag, FRAME - 1)) {
                    var num = 0.0; var e1 = 0.0; var e2 = 0.0
                    var i = 0
                    while (i + lag < FRAME) {
                        num += x[i] * x[i + lag]; e1 += x[i] * x[i]; e2 += x[i + lag] * x[i + lag]
                        i += 2
                    }
                    val r = if (e1 > 0 && e2 > 0) num / sqrt(e1 * e2) else 0.0
                    if (r > best) { best = r; bestLag = lag }
                }
                if (best > 0.55 && bestLag > 0) {
                    // Oktav hatası: yarı periyotta da güçlü tepe varsa yüksek perde doğrudur.
                    val half = bestLag / 2
                    if (half >= minLag) {
                        var num = 0.0; var e1 = 0.0; var e2 = 0.0
                        var i = 0
                        while (i + half < FRAME) { num += x[i] * x[i + half]; e1 += x[i] * x[i]; e2 += x[i + half] * x[i + half]; i += 2 }
                        val r = if (e1 > 0 && e2 > 0) num / sqrt(e1 * e2) else 0.0
                        if (r > best * 0.92) bestLag = half
                    }
                    pitches += rate.toDouble() / bestLag
                    loud += 20 * log10(rms / 32768.0)
                }
            }
            start += HOP
        }
        if (pitches.isEmpty()) return Result(0.0, 0.0, -90.0, 0.0)
        val sorted = pitches.sorted()
        val median = sorted[sorted.size / 2]
        val semis = pitches.map { 12 * log2(it / median) }
        val meanSemi = semis.average()
        val spread = sqrt(semis.sumOf { (it - meanSemi) * (it - meanSemi) } / semis.size)
        return Result(median, spread, loud.average(), pitches.size.toDouble() / frames)
    }

    private fun log2(v: Double) = Math.log(v) / Math.log(2.0)

    /**
     * Repliğin sesinden duygu: karakterin olağan sesine ([baseline]) göre daha yüksek/alçak perde, daha gür/kısık ses,
     * daha canlı/düz tonlama. Metinden gelen tahmin ([text]) çelişmiyorsa onu güçlendirir, ses açıkça başka şey
     * söylüyorsa ses kazanır.
     */
    fun emotion(line: Result, baseline: Result?, text: LocalEmotion?, question: Boolean): LocalEmotion? {
        if (line.pitchHz <= 0) return text
        val basePitch = baseline?.pitchHz?.takeIf { it > 0 } ?: line.pitchHz
        val baseLoud = baseline?.loudnessDb?.takeIf { it > -80 } ?: -24.0
        val pitchUp = 12 * log2(line.pitchHz / basePitch) // yarım ton
        val louder = line.loudnessDb - baseLoud
        val lively = line.pitchSpreadSemitones
        return when {
            louder >= 5 && pitchUp >= 2 -> when {
                text == LocalEmotion.HAPPY -> LocalEmotion.HAPPY
                question || text == LocalEmotion.SURPRISED -> LocalEmotion.SURPRISED
                else -> LocalEmotion.ANGRY
            }
            louder >= 7 -> if (text == LocalEmotion.HAPPY) LocalEmotion.HAPPY else LocalEmotion.ANGRY
            pitchUp >= 3 && lively >= 3 -> if (question) LocalEmotion.SURPRISED else text ?: LocalEmotion.HAPPY
            louder <= -6 && lively < 2 -> if (text == LocalEmotion.SAD) LocalEmotion.SAD else LocalEmotion.CALM
            louder <= -4 && pitchUp <= -1 -> LocalEmotion.SAD
            else -> text
        }
    }

    /** Dublajın sesini asıl repliğe yaklaştıran ayarlar: şiddet (kat), perde ve hız çarpanı. */
    data class Delivery(val gain: Double, val pitch: Float, val speed: Float)

    fun delivery(line: Result, baseline: Result?): Delivery {
        if (line.pitchHz <= 0 || baseline == null || baseline.pitchHz <= 0) return Delivery(1.0, 1f, 1f)
        val louder = (line.loudnessDb - baseline.loudnessDb).coerceIn(-8.0, 8.0)
        val pitchUp = (12 * log2(line.pitchHz / baseline.pitchHz)).coerceIn(-3.0, 3.0)
        val gain = Math.pow(10.0, louder * 0.6 / 20)
        // Perde kaydırma ölçülü: karakterin sesi bozulmasın.
        val pitch = Math.pow(2.0, pitchUp * 0.35 / 12).toFloat()
        val speed = (1.0 + (louder.coerceAtLeast(0.0) / 8.0) * 0.08).toFloat()
        return Delivery(gain, pitch, speed)
    }

    /** Uzun süreli ortalama (karakterin olağan sesi): yeni ölçüm %20 ağırlıkla katılır. */
    fun blend(old: Result?, new: Result): Result {
        if (old == null || old.pitchHz <= 0) return new
        if (new.pitchHz <= 0) return old
        fun mix(a: Double, b: Double) = a * 0.8 + b * 0.2
        return Result(mix(old.pitchHz, new.pitchHz), mix(old.pitchSpreadSemitones, new.pitchSpreadSemitones),
            mix(old.loudnessDb, new.loudnessDb), mix(old.voicedRatio, new.voicedRatio))
    }

    @Suppress("unused")
    private fun absMax(a: ShortArray) = a.maxOfOrNull { abs(it.toInt()) } ?: 0
}
