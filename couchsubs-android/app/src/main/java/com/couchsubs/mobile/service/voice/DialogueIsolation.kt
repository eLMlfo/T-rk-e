// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.service.voice

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Oyun sesinden konuşmayı ayırır (Android'e bağlı değil; JVM testleriyle denetlenir). Oyunlarda diyalog stereo sesin
 * ortasındadır (iki kanalda aynı), müzik ve efektler ise kanallar arasında farklıdır. Her frekans dilimi için iki
 * kanalın ne kadar "aynı" olduğu ölçülür; ortada olan kısım tutulur, yanlara dağılan kısım bastırılır. Konuşma bandı
 * dışı (90 Hz altı, 7,5 kHz üstü) atılır. Böylece karakterin sesi müzik/silah sesi karışmadan kopyalanır ve perde/şiddet
 * ölçümleri doğru çıkar.
 */
object DialogueIsolation {
    private const val N = 1024
    private const val HOP = 256

    private val window = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) }

    /** [left]/[right]: aynı uzunlukta kanallar ([rate] Hz). Dönen: ayrılmış mono konuşma. */
    fun center(left: FloatArray, right: FloatArray, rate: Int): FloatArray {
        val n = minOf(left.size, right.size)
        val out = FloatArray(n)
        val norm = DoubleArray(n)
        if (n < N) {
            for (i in 0 until n) out[i] = (left[i] + right[i]) / 2
            return out
        }
        val lowBin = (90.0 * N / rate).toInt()
        val highBin = (7_500.0 * N / rate).toInt().coerceAtMost(N / 2)
        val lr = DoubleArray(N); val li = DoubleArray(N)
        val rr = DoubleArray(N); val ri = DoubleArray(N)
        val mr = DoubleArray(N); val mi = DoubleArray(N)
        var start = 0
        while (start + N <= n) {
            for (i in 0 until N) {
                lr[i] = left[start + i] * window[i]; li[i] = 0.0
                rr[i] = right[start + i] * window[i]; ri[i] = 0.0
            }
            fft(lr, li, false); fft(rr, ri, false)
            for (k in 0..N / 2) {
                val pl = lr[k] * lr[k] + li[k] * li[k]
                val pr = rr[k] * rr[k] + ri[k] * ri[k]
                var weight = 0.0
                if (k in lowBin..highBin && pl > 1e-12 && pr > 1e-12) {
                    val crossRe = lr[k] * rr[k] + li[k] * ri[k]
                    val phase = (crossRe / sqrt(pl * pr)).coerceIn(0.0, 1.0) // aynı fazda mı
                    val balance = 2 * sqrt(pl * pr) / (pl + pr)              // aynı şiddette mi
                    val c = phase * balance
                    weight = c * c * c
                }
                mr[k] = (lr[k] + rr[k]) / 2 * weight
                mi[k] = (li[k] + ri[k]) / 2 * weight
                if (k in 1 until N / 2) { mr[N - k] = mr[k]; mi[N - k] = -mi[k] }
            }
            fft(mr, mi, true)
            for (i in 0 until N) {
                out[start + i] += (mr[i] * window[i]).toFloat()
                norm[start + i] += window[i] * window[i]
            }
            start += HOP
        }
        for (i in 0 until n) if (norm[i] > 1e-6) out[i] = (out[i] / norm[i]).toFloat()
        return out
    }

    /** Yerinde radix-2 FFT; [inverse] ise 1/N ölçekli ters dönüşüm. */
    fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val angle = 2 * PI / len * (if (inverse) 1 else -1)
            val wr = cos(angle); val wi = sin(angle)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val ar = re[i + k]; val ai = im[i + k]
                    val br = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val bi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ar + br; im[i + k] = ai + bi
                    re[i + k + len / 2] = ar - br; im[i + k + len / 2] = ai - bi
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) for (i in 0 until n) { re[i] /= n; im[i] /= n }
    }
}
