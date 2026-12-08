// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.service.voice

import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import com.couchsubs.mobile.remoteplay.NativeBridge
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Oyunun kendi sesi (Remote Play ses akışı, Opus): son birkaç saniye telefonda arabellekte durur (couchsubs-jni.c).
 * Dublajda karakterin sesini ve repliğin tonunu kopyalamak için istenen aralık çözülüp 24 kHz mono WAV'a yazılır.
 */
object GameAudio {
    private const val TAG = "GameAudio"
    const val OUT_RATE = 24_000

    fun nowMs(): Long = runCatching { NativeBridge.audioNowMs() }.getOrDefault(0L)

    /** Dublaj oyun sesini istiyor mu (Akıllı/Birebir mod, telefon içi motor). */
    @Volatile var wanted = false
    /** Bağlantı sık koptu: oyun sesi bu çalışma boyunca alınmaz (PS5 akışı hafifler). */
    @Volatile var offForDrops = false
    /** Açık oturum oyun sesini alıyor mu. */
    @Volatile var active = false
        private set

    /** Oturum açılmadan hemen önce çağrılır. */
    fun beforeSession() {
        active = wanted && !offForDrops
        runCatching { NativeBridge.setAudioEnabled(active) }
    }

    /**
     * [pcm]: ayrılmış konuşma (müzik bastırılmış; ölçümler için). [prompt]: sesin örneği olarak verilecek doğal hâli
     * (iki kanalın ortalaması): ayırmanın yan etkisi olan cızırtı/metalik ses örneğe girerse motor onu da kopyalar.
     * [clean]: ayrılmış konuşmanın toplam sese oranı (1'e yakınsa arkada müzik yok). [radio]: telsiz/telefon sesi gibi
     * dar bantlı (motor o hışırtıyı da kopyalar, örnek yapılmaz).
     */
    class Clip(val pcm: ShortArray, val prompt: ShortArray? = null, val clean: Double = 1.0, val radio: Boolean = false) {
        /** Sesin örneği olmaya uygun mu: arkada belirgin müzik/efekt yok, telsiz sesi değil. */
        val promptable get() = clean >= 0.6 && !radio
        val seconds get() = pcm.size.toDouble() / OUT_RATE
        val rms: Double get() = if (pcm.isEmpty()) 0.0 else sqrt(pcm.sumOf { it.toDouble() * it } / pcm.size)
        /** Konuşma var mı: yeterince yüksek ve sessiz olmayan kısım oranı. */
        val voicedRatio: Double get() {
            if (pcm.isEmpty()) return 0.0
            val window = OUT_RATE / 50
            var voiced = 0; var total = 0
            var i = 0
            while (i + window <= pcm.size) {
                var sum = 0.0
                for (j in i until i + window) sum += pcm[j].toDouble() * pcm[j]
                if (sqrt(sum / window) > 900) voiced++
                total++
                i += window
            }
            return if (total == 0) 0.0 else voiced.toDouble() / total
        }
    }

    /** [fromMs, toMs] aralığındaki oyun sesi; ses yoksa ya da çözülemezse null. */
    fun clip(fromMs: Long, toMs: Long): Clip? {
        val raw = runCatching { NativeBridge.audioSnapshot(fromMs, toMs) }.getOrNull() ?: return null
        return runCatching { decode(raw) }.onFailure { Log.w(TAG, "çözme", it) }.getOrNull()
    }

    private fun decode(raw: ByteArray): Clip? {
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.BIG_ENDIAN)
        val channels = buf.int.coerceIn(1, 2)
        val rate = buf.int.takeIf { it in 8_000..96_000 } ?: 48_000
        buf.int // kare boyu
        val packets = ArrayList<ByteArray>()
        while (buf.remaining() >= 12) {
            buf.long
            val len = buf.int
            if (len <= 0 || len > buf.remaining()) break
            packets += ByteArray(len).also { buf.get(it) }
        }
        if (packets.isEmpty()) return null

        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 48_000, channels)
        val preSkip = 312
        val head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("OpusHead".toByteArray()); put(1); put(channels.toByte()); putShort(preSkip.toShort())
            putInt(rate); putShort(0); put(0)
        }.array()
        format.setByteBuffer("csd-0", ByteBuffer.wrap(head))
        format.setByteBuffer("csd-1", ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(preSkip * 1_000_000_000L / 48_000).apply { flip() })
        format.setByteBuffer("csd-2", ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(80_000_000L).apply { flip() })
        val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        val out = java.io.ByteArrayOutputStream(packets.size * 3840)
        var outChannels = channels
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var index = 0
            var inputDone = false
            var pts = 0L
            val deadline = System.currentTimeMillis() + 4_000
            while (System.currentTimeMillis() < deadline) {
                if (!inputDone) {
                    val input = codec.dequeueInputBuffer(5_000)
                    if (input >= 0) {
                        if (index < packets.size) {
                            val packet = packets[index++]
                            codec.getInputBuffer(input)!!.apply { clear(); put(packet) }
                            codec.queueInputBuffer(input, 0, packet.size, pts, 0)
                            pts += 10_000
                        } else {
                            codec.queueInputBuffer(input, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        }
                    }
                }
                val output = codec.dequeueOutputBuffer(info, 5_000)
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    outChannels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (output >= 0) {
                    val data = codec.getOutputBuffer(output)!!
                    val chunk = ByteArray(info.size)
                    data.position(info.offset); data.get(chunk, 0, info.size)
                    out.write(chunk)
                    codec.releaseOutputBuffer(output, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                } else if (inputDone && output == MediaCodec.INFO_TRY_AGAIN_LATER && index >= packets.size) {
                    // Bazı çözücüler son çıktıda EOS bayrağı vermez.
                    if (out.size() > 0) break
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
        val samples = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val all = ShortArray(samples.remaining()).also { samples.get(it) }
        val frames = all.size / outChannels
        // Stereo ise diyalog ortadan ayrılır (müzik/efekt bastırılır); sonra 48 kHz → 24 kHz.
        val speech: FloatArray = if (outChannels >= 2) {
            val left = FloatArray(frames) { all[it * outChannels].toFloat() }
            val right = FloatArray(frames) { all[it * outChannels + 1].toFloat() }
            DialogueIsolation.center(left, right, 48_000)
        } else FloatArray(frames) { all[it].toFloat() }
        val mid = FloatArray(frames) { f -> var sum = 0f; for (c in 0 until outChannels) sum += all[f * outChannels + c]; sum / outChannels }
        val isolated = downsample(speech)
        val natural = downsample(mid)
        var eIso = 0.0; var eMid = 0.0
        for (i in isolated.indices) { eIso += isolated[i].toDouble() * isolated[i]; eMid += natural[i].toDouble() * natural[i] }
        val clean = if (eMid > 0) (eIso / eMid).coerceIn(0.0, 1.0) else 0.0
        return Clip(isolated, natural, if (outChannels >= 2) clean else 1.0, isRadio(natural))
    }

    /** 48 kHz → 24 kHz; 4 örneklik ağırlıklı ortalama (katlanmayı azaltan basit alçak geçiren). */
    private fun downsample(speech: FloatArray): ShortArray {
        val frames = speech.size
        val mono = ShortArray(frames / 2)
        for (i in mono.indices) {
            val a0 = speech[(i * 2 - 1).coerceAtLeast(0)]; val a1 = speech[i * 2]
            val a2 = speech[(i * 2 + 1).coerceAtMost(frames - 1)]; val a3 = speech[(i * 2 + 2).coerceAtMost(frames - 1)]
            mono[i] = ((a0 + 3 * a1 + 3 * a2 + a3) / 8).toInt().coerceIn(-32768, 32767).toShort()
        }
        return mono
    }

    /**
     * Telsiz/telefon sesi mi: konuşmada 3,5–7,5 kHz bandında doğal olarak enerji vardır; telsiz ve telefon bu bandı
     * keser. Üst bandın konuşma bandına oranı %0,6'nın altındaysa dar bantlı sayılır.
     */
    fun isRadio(pcm: ShortArray): Boolean {
        val n = 512
        if (pcm.size < n * 4) return false
        val re = DoubleArray(n); val im = DoubleArray(n)
        var speech = 0.0; var high = 0.0
        val low1 = 300 * n / OUT_RATE; val low2 = 3_400 * n / OUT_RATE
        val high1 = 3_500 * n / OUT_RATE; val high2 = 7_500 * n / OUT_RATE
        var start = 0
        while (start + n <= pcm.size) {
            for (i in 0 until n) { re[i] = pcm[start + i].toDouble(); im[i] = 0.0 }
            DialogueIsolation.fft(re, im, false)
            for (k in low1..low2) speech += re[k] * re[k] + im[k] * im[k]
            for (k in high1..high2) high += re[k] * re[k] + im[k] * im[k]
            start += n
        }
        return speech > 0 && high / speech < 0.006
    }

    /** Kendi yazdığımız 24 kHz mono WAV'ı okur (örnek biriktirmek için). */
    fun readWav(file: File): Clip? = runCatching {
        val bytes = file.readBytes()
        if (bytes.size <= 44) return null
        val buf = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        Clip(ShortArray(buf.remaining()).also { buf.get(it) })
    }.getOrNull()

    /** Konuşma örneği olarak WAV: tepe -3 dB'e çekilir (motor çok kısık örnekte sesi tanımaz). */
    fun writeWav(clip: Clip, file: File) {
        val pcm = clip.prompt ?: clip.pcm
        val peak = pcm.maxOfOrNull { abs(it.toInt()) }?.coerceAtLeast(1) ?: 1
        val gain = (23_000.0 / peak).coerceAtMost(6.0)
        val bytes = ByteBuffer.allocate(44 + pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("RIFF".toByteArray()); bytes.putInt(36 + pcm.size * 2); bytes.put("WAVE".toByteArray())
        bytes.put("fmt ".toByteArray()); bytes.putInt(16); bytes.putShort(1); bytes.putShort(1)
        bytes.putInt(OUT_RATE); bytes.putInt(OUT_RATE * 2); bytes.putShort(2); bytes.putShort(16)
        bytes.put("data".toByteArray()); bytes.putInt(pcm.size * 2)
        for (s in pcm) bytes.putShort((s * gain).toInt().coerceIn(-32768, 32767).toShort())
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(bytes.array())
        tmp.renameTo(file)
    }
}
