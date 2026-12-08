// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.service.voice

import com.couchsubs.mobile.core.GamePack
import com.couchsubs.mobile.core.PackKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Dublajın ses ölçümleri, metin hazırlığı ve sıradaki replik tahmini. */
class DubbingTest {
    private val rate = 24_000

    /** Sesli konuşmaya benzer sinyal: temel frekans ve azalan harmonikler, hafif perde titremesi, istenen şiddet. */
    private fun voice(f0: Double, seconds: Double, amplitude: Double, vibrato: Double = 0.02, decay: Double = 1.0): ShortArray {
        val n = (seconds * rate).toInt()
        var phase = 0.0
        return ShortArray(n) { i ->
            val f = f0 * (1 + vibrato * sin(2 * PI * 5 * i / rate))
            phase += 2 * PI * f / rate
            var v = 0.0
            for (h in 1..8) v += sin(h * phase) / Math.pow(h.toDouble(), decay)
            (v * amplitude).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    @Test fun maleAndFemalePitch() {
        val male = VoiceAnalysis.analyze(voice(115.0, 1.0, 6000.0), rate)
        val female = VoiceAnalysis.analyze(voice(225.0, 1.0, 6000.0), rate)
        assertEquals(115.0, male.pitchHz, 8.0)
        assertEquals(225.0, female.pitchHz, 12.0)
        assertEquals(false, male.female)
        assertEquals(true, female.female)
    }

    @Test fun shoutingManIsNotWoman() {
        val calm = VoiceAnalysis.analyze(voice(120.0, 1.0, 3000.0), rate)
        val shout = VoiceAnalysis.analyze(voice(205.0, 1.0, 12000.0), rate)
        // Sakin eşikle kadın görünür ama olağan şiddetin çok üstünde: bağıran erkek olabilir, karar verilmez.
        assertEquals(true, shout.female)
        assertNull(shout.gender(calm.loudnessDb))
    }

    @Test fun silenceHasNoPitch() {
        val result = VoiceAnalysis.analyze(ShortArray(rate), rate)
        assertEquals(0.0, result.pitchHz, 0.0)
        assertNull(result.female)
    }

    @Test fun louderAndHigherIsAngry() {
        val usual = VoiceAnalysis.analyze(voice(120.0, 1.0, 3000.0), rate)
        val shout = VoiceAnalysis.analyze(voice(160.0, 1.0, 12000.0), rate)
        assertEquals(LocalEmotion.ANGRY, VoiceAnalysis.emotion(shout, usual, null, false))
        assertEquals(LocalEmotion.SURPRISED, VoiceAnalysis.emotion(shout, usual, null, true))
        assertEquals(LocalEmotion.HAPPY, VoiceAnalysis.emotion(shout, usual, LocalEmotion.HAPPY, false))
        val quiet = VoiceAnalysis.analyze(voice(118.0, 1.0, 1000.0, vibrato = 0.0), rate)
        assertEquals(LocalEmotion.CALM, VoiceAnalysis.emotion(quiet, usual, null, false))
        val delivery = VoiceAnalysis.delivery(shout, usual)
        assertTrue(delivery.gain > 1.5)
        assertTrue(delivery.pitch > 1f)
    }

    @Test fun textEmotion() {
        assertEquals(LocalEmotion.ANGRY, TurkishSpeech.guess("Get out of my car, now!"))
        assertEquals(LocalEmotion.ANGRY, TurkishSpeech.guess("GET DOWN"))
        assertEquals(LocalEmotion.SAD, TurkishSpeech.guess("I'm sorry. It's my fault."))
        assertEquals(LocalEmotion.SURPRISED, TurkishSpeech.guess("What?!"))
        assertNull(TurkishSpeech.guess("We go in through the back door."))
        assertEquals(LocalEmotion.ANGRY, TurkishSpeech.guessTurkish("Siktir git buradan!"))
        assertEquals(LocalEmotion.HAPPY, TurkishSpeech.guessTurkish("Başardık!"))
    }

    @Test fun textPreparation() {
        assertEquals("[kızgın] arabaya bin, hemen!", TurkishSpeech.prepare("Arabaya bin, hemen!!", LocalEmotion.ANGRY))
        assertEquals("bin iki yüz elli dolar.", TurkishSpeech.prepare("1.250 dolar.", null))
        assertEquals("saat on dört otuz.", TurkishSpeech.prepare("Saat 14:30.", null))
        assertEquals("yere yat!", TurkishSpeech.prepare("YERE YAT!", null))
    }

    @Test fun packKeepsConversationOrder() {
        val lines = listOf("Hey, you ready?", "Yeah. Let's go.", "Stay close to me.", "Cops! Move!")
        val turkish = listOf("Hey, hazır mısın?", "Evet. Gidelim.", "Yakınımda kal.", "Polis! Kımılda!")
        val entries = lines.zip(turkish).joinToString(",") { (en, tr) -> "\"${PackKey.key(en)}\":\"$tr\"" }
        val json = "{\"format\":1,\"id\":\"test\",\"title\":\"Test\",\"entries\":{$entries}}"
        val pack = GamePack.decode(json.toByteArray(), "test")
        assertEquals(listOf("Evet. Gidelim.", "Yakınımda kal."), pack.following(PackKey.keyNumber("Hey, you ready?")!!, 2))
        assertEquals(listOf("Polis! Kımılda!"), pack.following(PackKey.keyNumber("Stay close to me.")!!, 2))
        assertTrue(pack.following(PackKey.keyNumber("Cops! Move!")!!, 2).isEmpty())
        assertFalse(pack.following(12345L, 1).isNotEmpty())
    }

    @Test fun dialogueIsolationRemovesMusic() {
        val speech = voice(150.0, 1.5, 4000.0)
        val random = java.util.Random(7)
        // Kanallarda farklı (ilişkisiz) müzik/gürültü, ortada aynı konuşma.
        val left = FloatArray(speech.size) { (speech[it] + random.nextGaussian() * 2500).toFloat() }
        val right = FloatArray(speech.size) { (speech[it] + random.nextGaussian() * 2500).toFloat() }
        val isolated = DialogueIsolation.center(left, right, rate)
        fun error(signal: (Int) -> Double): Double {
            var e = 0.0
            for (i in 2048 until speech.size - 2048) { val d = signal(i) - speech[i]; e += d * d }
            return e
        }
        val mid = error { (left[it] + right[it]) / 2.0 }
        val iso = error { isolated[it].toDouble() }
        assertTrue("ayırma ortalamadan iyi olmalı: $iso / $mid", iso < mid * 0.6)
    }

    @Test fun fftRoundTrip() {
        val re = DoubleArray(256) { sin(it * 0.3) * 100 }
        val im = DoubleArray(256)
        val copy = re.copyOf()
        DialogueIsolation.fft(re, im, false)
        DialogueIsolation.fft(re, im, true)
        for (i in re.indices) assertEquals(copy[i], re[i], 1e-6)
    }

    @Test fun speakerBookRecognizesSameVoice() {
        val book = SpeakerBook(threshold = 6.0)
        fun print(pcm: ShortArray, f0: Double) = SpeakerPrint.of(pcm, rate, f0)!!
        val a = book.identify(print(voice(115.0, 1.0, 5000.0), 115.0))
        val again = book.identify(print(voice(115.0, 1.0, 3000.0, vibrato = 0.03), 115.0))
        val other = book.identify(print(voice(230.0, 1.0, 5000.0, decay = 1.5), 230.0))
        assertEquals(a, again)
        assertTrue(a != other)
    }

    @Test fun radioVoiceIsRejectedAsPrompt() {
        val rate = GameAudio.OUT_RATE
        val rnd = java.util.Random(3)
        // Geniş bantlı ses: harmonikler + hışırtı (s, ş gibi üst bant içeriği).
        val wide = ShortArray(rate * 2) { i ->
            var v = 0.0
            for (h in 1..30) v += sin(2 * PI * 140.0 * h * i / rate) / h
            (v * 4000 + rnd.nextGaussian() * 600).toInt().coerceIn(-32768, 32767).toShort()
        }
        assertFalse(GameAudio.isRadio(wide))
        // Telsiz/telefon: 3,4 kHz üstü kesilmiş (basit tekrarlı alçak geçiren).
        var x = wide.map { it.toDouble() }.toDoubleArray()
        repeat(6) { x = DoubleArray(x.size) { i -> (x[maxOf(i - 1, 0)] + 2 * x[i] + x[minOf(i + 1, x.size - 1)]) / 4 } }
        repeat(4) { val k = 3; x = DoubleArray(x.size) { i -> var s = 0.0; for (j in -k..k) s += x[(i + j).coerceIn(0, x.size - 1)]; s / (2 * k + 1) } }
        val radio = ShortArray(x.size) { x[it].toInt().coerceIn(-32768, 32767).toShort() }
        assertTrue(GameAudio.isRadio(radio))
        assertFalse(GameAudio.Clip(wide, wide, 0.3).promptable)
        assertTrue(GameAudio.Clip(wide, wide, 0.9).promptable)
    }

    @Test fun updaterReadsBuildNumber() {
        assertEquals(42, com.couchsubs.mobile.service.Updater.build("sürüm: sesli-42. Telefon"))
        assertNull(com.couchsubs.mobile.service.Updater.build("0.1.0-beta.37"))
    }

    @Test fun pcmChunksStayOnSampleBoundaries() {
        // 44 bayt başlık + 1000 örnek; ağ okumaları gibi rastgele (tek sayılı da) parçalara bölünür.
        val samples = ShortArray(1000) { (it * 37 - 9000).toShort() }
        val bytes = ByteArray(44) + ByteArray(2000).also { for (i in samples.indices) { it[2 * i] = samples[i].toByte(); it[2 * i + 1] = (samples[i].toInt() shr 8).toByte() } }
        val rnd = java.util.Random(7)
        val pcm = PcmChunks(44)
        val out = java.io.ByteArrayOutputStream()
        var p = 0
        while (p < bytes.size) {
            val n = minOf(1 + rnd.nextInt(9), bytes.size - p)
            val chunk = pcm.feed(bytes.copyOfRange(p, p + n), n)
            if (chunk != null) { assertEquals(0, chunk.size % 2); out.write(chunk) }
            p += n
        }
        val got = out.toByteArray()
        assertEquals(2000, got.size)
        for (i in samples.indices) assertEquals(samples[i], ((got[2 * i].toInt() and 0xff) or (got[2 * i + 1].toInt() shl 8)).toShort())
    }

    @Test fun capitalWordsAreSpokenNotSpelled() {
        assertEquals("hey, bu kız bizi FBI'ya satacak".let { TurkishSpeech.speakableCaps("HEY, bu KIZ bizi FBI'ya satacak") },
            "hey, bu kız bizi efbiay'ya satacak")
        assertEquals("tamam, gidiyoruz.", TurkishSpeech.speakableCaps("TAMAM, gidiyoruz."))
        assertEquals("Ne oldu?", TurkishSpeech.speakableCaps("Ne oldu?"))
        assertTrue(TurkishSpeech.prepare("Jason, BURAYA GEL!", null).contains("buraya gel"))
    }
}
