package ai.nexola.jarvis

import java.util.Locale

sealed class VoiceIntent {
    data class SwitchAvatar(val avatar: Avatar) : VoiceIntent()
    object Time : VoiceIntent()
    object Weather : VoiceIntent()
    object News : VoiceIntent()
    object SystemCheck : VoiceIntent()
    object Silence : VoiceIntent()
    object EndSession : VoiceIntent()
    object Dismiss : VoiceIntent()
    data class Chat(val text: String) : VoiceIntent()
}

/** Routes Hindi, Hinglish and English commands. Avatar names are matched before generic chat. */
object VoiceIntentRouter {
    private val ci = RegexOption.IGNORE_CASE

    private val activationWords = Regex(
        "(mode|मोड|बनो|बात|baat|आओ|aao|बुलाओ|bulao|switch|चालू|बन जाओ|आ जाओ|चाहिए|चेंज|talk|activate|select|change to|switch to|come here|मेरे साथ|बात करना|बात करो|बात करनी है|बात करना है|बुला दो|लाओ|बोल|बोलो|बोल रहा|बोल रही|मैं हूँ|मैं हूं|i am|this is|करनी है|करना है)", ci
    )
    private val silenceWords = Regex(
        "(चुप हो जाओ|चुप हो जाए|चुप रहो|चुप|खामोश|शांत हो जाओ|बोलना बंद करो|बोलना बंद|बोलना रोक दो|stop talking|be quiet|mute|quiet)", ci
    )
    private val endSessionWords = Regex(
        "(बातचीत बंद करो|बातचीत बंद|बात बंद करो|लाइव वॉइस बंद करो|लाइव वॉइस बंद|live voice बंद|voice बंद करो|बंद हो जाओ|बंद हो जाए|बंद कर दो|बंद करो|रुक जाओ|रुको|stop listening|stop voice|end session|end conversation|turn off live voice)", ci
    )
    private val dismissWords = Regex(
        "^(बस|cancel|ठीक है|ठीक है धन्यवाद|धन्यवाद|शुक्रिया|thanks|thank you|bye|बाय|जाओ|हो गया|thats all|nothing|कुछ नहीं)$", ci
    )
    private val system = Regex(
        "(सिस्टम चेक|system check|डायग्नोस्टिक|diagnostic|बैटरी कितनी|स्टोरेज कितना|फ़ोन का हाल|फोन का हाल|फोन कैसा है|फ़ोन कैसा है)", ci
    )
    private val weather = Regex("(मौसम|weather|तापमान|temperature|बारिश होगी|कितनी गर्मी|कितनी ठंड)", ci)
    private val news = Regex("(खबर|खबरें|न्यूज़|न्यूज|news|समाचार|headlines)", ci)
    private val time = Regex("(कितने बजे|टाइम क्या|समय क्या|समय बताओ|टाइम बताओ|what('?s| is) the time|what time|आज की तारीख|आज कौन सा दिन|date today)", ci)

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun containsAlias(text: String, alias: String): Boolean {
        val key = normalize(alias)
        if (key.isEmpty()) return false
        // Match complete spoken names only (including Devanagari), never accidental substrings.
        return Regex("(^|\\s)" + Regex.escape(key) + "($|\\s)", ci).containsMatchIn(text)
    }

    fun route(raw: String): VoiceIntent {
        val t = normalize(raw)
        if (t.isEmpty()) return VoiceIntent.Chat(raw.trim())

        val words = t.split(Regex("\\s+")).size
        // Longest aliases first, then the exact spoken name / natural activation phrase.
        val matches = Avatar.values().mapNotNull { avatar ->
            val alias = avatar.triggers.sortedByDescending { normalize(it).length }
                .firstOrNull { containsAlias(t, it) }
            if (alias == null) null else avatar to alias
        }.sortedByDescending { normalize(it.second).length }

        // Prefer an explicitly named non-default character if several names were spoken.
        val avatarMatch = matches.firstOrNull { it.first != Avatar.NEXULA } ?: matches.firstOrNull()
        val exactNameOnly = avatarMatch != null && t == normalize(avatarMatch.second)
        // Saying "Nexula, open WhatsApp" is an ordinary command addressed to Nexula,
        // not a request to switch personas. Switch only on the exact name or an explicit mode/activation phrase.
        if (avatarMatch != null && (exactNameOnly || activationWords.containsMatchIn(t))) {
            return VoiceIntent.SwitchAvatar(avatarMatch.first)
        }

        if (silenceWords.containsMatchIn(t)) return VoiceIntent.Silence
        if (endSessionWords.containsMatchIn(t)) return VoiceIntent.EndSession
        if (words <= 4 && dismissWords.containsMatchIn(t)) return VoiceIntent.Dismiss
        if (system.containsMatchIn(t)) return VoiceIntent.SystemCheck
        if (weather.containsMatchIn(t)) return VoiceIntent.Weather
        if (news.containsMatchIn(t)) return VoiceIntent.News
        if (time.containsMatchIn(t)) return VoiceIntent.Time
        return VoiceIntent.Chat(raw.trim())
    }
}
