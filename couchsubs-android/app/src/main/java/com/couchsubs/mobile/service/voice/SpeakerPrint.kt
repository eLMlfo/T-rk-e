// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.service.voice

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Ses izi: konuşanı adı olmadan tanımak için (sokaktaki insanlar, telsiz, adsız altyazılar). Konuşulan karelerin
 * log-mel tayfından kepstrum ortalaması (sesin "rengi") ve perde. Aynı kişinin replikleri birbirine yakın düşer;
 * [SpeakerBook] yakın izleri aynı kişi sayar ve hep aynı Türkçe sesi verir. Android'e bağlı değil (JVM testli).
 */
object SpeakerPrint {
    private const val N = 512
    private const val HOP = 256
    private const val MELS = 24
    private const val CEPS = 12

    class Print(val cepstrum: DoubleArray, val pitchHz: Double)

    fun of(pcm: ShortArray, rate: Int, pitchHz: Double): Print? {
        if (pcm.size < N * 4) return null
        val window = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) }
        val filters = melFilters(rate)
        val sum = DoubleArray(CEPS)
        var frames = 0
        val re = DoubleArray(N); val im = DoubleArray(N)
        var start = 0
        while (start + N <= pcm.size) {
            var energy = 0.0
            for (i in 0 until N) { re[i] = pcm[start + i] * window[i]; im[i] = 0.0; energy += re[i] * re[i] }
            if (sqrt(energy / N) > 400) {
                DialogueIsolation.fft(re, im, false)
                val mel = DoubleArray(MELS)
                for (m in 0 until MELS) {
                    var e = 0.0
                    for ((k, w) in filters[m]) e += w * (re[k] * re[k] + im[k] * im[k])
                    mel[m] = ln(e + 1e-6)
                }
                // DCT-II, ilk katsayı (genel şiddet) atlanır: ses ne kadar gür olursa olsun aynı iz.
                for (c in 1..CEPS) {
                    var v = 0.0
                    for (m in 0 until MELS) v += mel[m] * cos(PI * c * (m + 0.5) / MELS)
                    sum[c - 1] += v
                }
                frames++
            }
            start += HOP
        }
        if (frames < 8) return null
        return Print(DoubleArray(CEPS) { sum[it] / frames }, pitchHz)
    }

    /** İki iz arasındaki uzaklık: tayf rengi farkı ve yarım ton cinsinden perde farkı birlikte. */
    fun distance(a: Print, b: Print): Double {
        var d = 0.0
        for (i in a.cepstrum.indices) { val x = a.cepstrum[i] - b.cepstrum[i]; d += x * x }
        val timbre = sqrt(d / a.cepstrum.size)
        val pitch = if (a.pitchHz > 0 && b.pitchHz > 0) kotlin.math.abs(12 * ln(a.pitchHz / b.pitchHz) / ln(2.0)) else 0.0
        return timbre + pitch * 0.35
    }

    private fun melFilters(rate: Int): Array<List<Pair<Int, Double>>> {
        fun mel(f: Double) = 2595 * log10(1 + f / 700)
        fun hz(m: Double) = 700 * (Math.pow(10.0, m / 2595) - 1)
        val low = mel(90.0); val high = mel(7_000.0)
        val points = DoubleArray(MELS + 2) { hz(low + (high - low) * it / (MELS + 1)) * N / rate }
        return Array(MELS) { m ->
            val list = ArrayList<Pair<Int, Double>>()
            for (k in points[m].toInt()..points[m + 2].toInt().coerceAtMost(N / 2)) {
                val w = if (k <= points[m + 1]) (k - points[m]) / (points[m + 1] - points[m]) else (points[m + 2] - k) / (points[m + 2] - points[m + 1])
                if (w > 0) list += k to w
            }
            list
        }
    }
}

/** Adsız konuşmacıların defteri: yakın iz aynı kişi ("_SES3"), uzak iz yeni kişi. Oturum boyunca tutulur. */
class SpeakerBook(private val threshold: Double = 2.2) {
    private class Entry(val name: String, var print: SpeakerPrint.Print, var count: Int)
    private val entries = ArrayList<Entry>()

    @Synchronized
    fun identify(print: SpeakerPrint.Print): String {
        val best = entries.minByOrNull { SpeakerPrint.distance(it.print, print) }
        if (best != null && SpeakerPrint.distance(best.print, print) < threshold) {
            // İz yavaşça güncellenir (aynı kişinin farklı repliklerine uyum).
            val w = 1.0 / (best.count + 1).coerceAtMost(8)
            best.print = SpeakerPrint.Print(DoubleArray(print.cepstrum.size) { best.print.cepstrum[it] * (1 - w) + print.cepstrum[it] * w },
                if (best.print.pitchHz > 0 && print.pitchHz > 0) best.print.pitchHz * (1 - w) + print.pitchHz * w else best.print.pitchHz)
            best.count++
            return best.name
        }
        val entry = Entry("_SES${entries.size + 1}", print, 1)
        entries += entry
        if (entries.size > 40) entries.removeAt(0)
        return entry.name
    }
}
