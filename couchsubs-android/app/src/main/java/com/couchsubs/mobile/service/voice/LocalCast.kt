// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.service.voice

import android.content.Context
import java.util.Locale

/**
 * Telefon içi seste karakter kadrosu. Her karakter oyun boyunca hep aynı sesle konuşur; ses, karakterin cinsiyetine
 * uygun havuzdan (18 ses: 6 hazır ses ve perdesi kaydırılmış ikişer çeşidi) en az kullanılanı olarak bir kez seçilir.
 *
 * Cinsiyet önce oyundaki asıl sesin perdesinden (replik replik oylanır), yoksa ad listesinden gelir. Ad yoksa satırlar
 * perdeye göre erkek ya da kadın anlatıcı sesiyle okunur; eskisi gibi tireyle sırayla değişmez (ses oynamasın).
 */
class LocalCast(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("voice-cast-local-2", Context.MODE_PRIVATE)
    @Volatile private var lastUnnamed = MALE_NARRATOR

    /** [female]: bu replikte asıl sesten ölçülen cinsiyet (emin değilse null). */
    @Synchronized
    fun voiceFor(speaker: String?, female: Boolean?): String {
        if (speaker == null) {
            if (female != null) lastUnnamed = if (female) FEMALE_NARRATOR else MALE_NARRATOR
            return lastUnnamed
        }
        val key = key(speaker)
        if (female != null) vote(key, female)
        FIXED[key]?.let { return it }
        val gender = genderOf(speaker)
        val stored = prefs.getString("voice.$key", null)
        if (stored != null && (gender == null || isFemale(stored) == gender)) return stored
        // İlk kez ya da oylar cinsiyetin yanlış seçildiğini gösterdi: uygun havuzdan bir kez yeniden seçilir.
        val voice = pick(gender ?: (female ?: false))
        prefs.edit().putString("voice.$key", voice).apply()
        return voice
    }

    /** Karakterin cinsiyeti: asıl sesten en az bir oy varsa çoğunluk, yoksa ad listesi; bilinmiyorsa null. */
    @Synchronized
    fun genderOf(speaker: String?): Boolean? {
        if (speaker == null) return null
        val key = key(speaker)
        FIXED[key]?.let { return isFemale(it) }
        val f = prefs.getInt("f.$key", 0)
        val m = prefs.getInt("m.$key", 0)
        // Ad listesi ancak sesten gelen açık bir çoğunlukla (en az 2 oy farkı) değişir; ad yoksa tek oy yeter.
        val named = byName(key)
        if (kotlin.math.abs(f - m) >= 2) return f > m
        if (named != null) return named
        return if (f != m) f > m else null
    }

    /** Kadroyu değiştirmeden tahmin (önceden seslendirme için). */
    @Synchronized
    fun peek(speaker: String?): String? {
        if (speaker == null) return lastUnnamed
        val key = key(speaker)
        return FIXED[key] ?: prefs.getString("voice.$key", null)
    }

    private fun vote(key: String, female: Boolean) {
        val name = if (female) "f.$key" else "m.$key"
        // Tek bir gürültülü ölçüm kadroyu bozmasın: oylar en çok 9'da tutulur, yeni ölçüm yavaş yavaş ağır basar.
        val count = (prefs.getInt(name, 0) + 1).coerceAtMost(9)
        prefs.edit().putInt(name, count).apply()
    }

    private fun pick(female: Boolean): String {
        val pool = if (female) FEMALE_POOL else MALE_POOL
        val uses = pool.associateWith { 0 }.toMutableMap()
        prefs.all.filterKeys { it.startsWith("voice.") }.values.filterIsInstance<String>().forEach { uses[it] = (uses[it] ?: 0) + 1 }
        FIXED.values.forEach { uses[it] = (uses[it] ?: 0) + 1 }
        uses[MALE_NARRATOR] = (uses[MALE_NARRATOR] ?: 0) + 1
        uses[FEMALE_NARRATOR] = (uses[FEMALE_NARRATOR] ?: 0) + 1
        return pool.sortedWith(compareBy<String> { uses[it] ?: 0 }.thenBy { pool.indexOf(it) }).first()
    }

    private fun byName(key: String): Boolean? {
        val lower = key.lowercase(Locale.ROOT)
        if (lower in FEMALE) return true
        if (lower in MALE) return false
        for (word in lower.split(' ', '-', '.').filter { it.isNotBlank() }) {
            if (word in FEMALE) return true
            if (word in MALE) return false
        }
        return null
    }

    fun forget() = prefs.edit().clear().apply()

    private fun key(speaker: String) = speaker.uppercase(Locale.ROOT).trim()

    companion object {
        const val MALE_NARRATOR = "male_1"
        const val FEMALE_NARRATOR = "female_1"
        fun isFemale(voice: String) = voice.startsWith("female")

        /** Hazır sesler ve perdesi kaydırılmış çeşitleri ([LocalTts.makeVariants]): her cinsiyette 9 ayrı ses. */
        val VARIANTS = listOf("", "_lo", "_hi")
        val FEMALE_POOL = listOf("female_3", "female_1_lo", "female_3_hi", "female_2_lo", "female_1_hi", "female_3_lo", "female_2_hi")
        val MALE_POOL = listOf("male_3", "male_1_lo", "male_3_lo", "male_2_hi", "male_1_hi", "male_3_hi", "male_2_lo")

        /** GTA 6'nın iki ana karakteri sabit seste. */
        val FIXED = mapOf("JASON" to "male_2", "LUCIA" to "female_2")

        val FEMALE = setOf(
            "lucia", "bae-luxe", "roxy", "maureen", "amanda", "tracey", "sadie", "abigail", "mary-beth", "karen", "tilly",
            "freya", "faye", "ellie", "abby", "dina", "tess", "riley", "aloy", "mary", "jane", "mj", "may", "lara", "jill",
            "claire", "ada", "ashley", "tifa", "aerith", "ciri", "yennefer", "triss", "kassandra", "evie", "lydia", "anna",
            "emma", "olivia", "sophia", "isabella", "mia", "amelia", "emily", "ella", "elizabeth", "sofia", "grace",
            "chloe", "victoria", "lily", "hannah", "zoe", "nora", "sarah", "rachel", "rebecca", "laura", "julia", "maria",
            "kate", "katie", "lucy", "alice", "eve", "helen", "linda", "susan", "nancy", "lisa", "betty", "margaret",
            "sandra", "kim", "mother", "mom", "mum", "queen", "princess", "lady", "girl", "woman", "sister", "aunt",
            "grandma", "daughter", "wife", "girlfriend", "dispatch", "operator", "waitress", "stripper", "dancer",
        )
        val MALE = setOf(
            "jason", "cal", "boobie", "dre'quan", "raul", "brian", "michael", "franklin", "trevor", "lamar", "lester",
            "jimmy", "kratos", "atreus", "joel", "tommy", "peter", "miles", "harry", "leon", "chris", "ethan", "cloud",
            "geralt", "ezio", "arthur", "dutch", "john", "micah", "hosea", "nathan", "nate", "james", "robert", "william",
            "david", "richard", "joseph", "thomas", "charles", "daniel", "matthew", "anthony", "mark", "paul", "steven",
            "andrew", "kevin", "george", "jack", "jacob", "luke", "max", "father", "dad", "boy", "king", "prince", "lord",
            "sir", "man", "guy", "dude", "brother", "uncle", "grandpa", "son", "husband", "boyfriend", "soldier", "guard",
            "captain", "commander", "general", "cop", "officer", "deputy", "sheriff", "thug", "dealer", "gangster",
            "bouncer", "bartender", "pilot", "driver", "trooper", "agent",
        )
    }
}
