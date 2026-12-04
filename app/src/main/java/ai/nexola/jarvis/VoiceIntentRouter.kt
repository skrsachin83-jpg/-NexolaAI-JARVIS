package ai.nexola.jarvis

import java.util.Locale

sealed class VoiceIntent {
    data class SwitchAvatar(val avatar: Avatar) : VoiceIntent()
    object Time : VoiceIntent()
    object Weather : VoiceIntent()
    object News : VoiceIntent()
    object SystemCheck : VoiceIntent()
    data class YouTubeSearch(val query: String) : VoiceIntent()
    data class CalendarRead(val range: CalendarReadRange) : VoiceIntent()
    object Silence : VoiceIntent()
    object EndSession : VoiceIntent()
    object Dismiss : VoiceIntent()
    data class Chat(val text: String) : VoiceIntent()
}

/** Routes Hindi, Hinglish and English commands. Avatar names are matched before generic chat. */
object VoiceIntentRouter {
    private val ci = RegexOption.IGNORE_CASE

    private val silenceWords = Regex(
        "(चुप हो जाओ|चुप हो जाए|चुप रहो|चुप|खामोश|शांत हो जाओ|बोलना बंद करो|बोलना बंद|बोलना रोक दो|stop|cancel|बंद|be quiet|mute|quiet)", ci
    )
    private val endSessionWords = Regex(
        "(बातचीत बंद करो|बातचीत बंद|बात बंद करो|लाइव वॉइस बंद करो|लाइव वॉइस बंद|live voice बंद|voice बंद करो|बंद हो जाओ|बंद हो जाए|रुक जाओ|रुको|stop listening|stop voice|end session|end conversation|turn off live voice)", ci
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

    fun route(raw: String, sessionActive: Boolean = false): VoiceIntent {
        val t = normalize(raw)
        if (t.isEmpty()) return VoiceIntent.Chat(raw.trim())

        val words = t.split(Regex("\\s+")).size
        // Longest aliases first, then the exact spoken name / natural activation phrase.
        val matches = Avatar.values().mapNotNull { avatar ->
            val alias = avatar.triggers.sortedByDescending { normalize(it).length }
                .firstOrNull { containsAlias(t, it) }
            if (alias == null) null else avatar to alias
        }.sortedByDescending { normalize(it.second).length }

        val youtubeQuery = Regex(
            """(?:youtube(?:\s+pe)?|यूट्यूब(?:\s+पर)?)\s+(.+?)\s+(?:chalao|चलाओ|search(?:\s+karo)?|खोजो|dikhao|दिखाओ|play|चलाना)""",
            ci
        ).find(raw)?.groupValues?.getOrNull(1)?.trim()
            ?: Regex("""(?:play|search|show)\s+(.+?)\s+on\s+youtube""", ci)
                .find(raw)?.groupValues?.getOrNull(1)?.trim()
        if (!youtubeQuery.isNullOrBlank()) return VoiceIntent.YouTubeSearch(youtubeQuery)

        if (Regex("(next event|अगला इवेंट|अगली मीटिंग|अगला कार्यक्रम)", ci).containsMatchIn(t)) {
            return VoiceIntent.CalendarRead(CalendarReadRange.NEXT_EVENT)
        }
        if (Regex("(कल|kal|tomorrow).*(schedule|meeting|मीटिंग|बैठक|कार्यक्रम)|(?:schedule|meeting|मीटिंग|बैठक).*(कल|kal|tomorrow)", ci).containsMatchIn(t)) {
            return VoiceIntent.CalendarRead(CalendarReadRange.TOMORROW)
        }
        if (Regex("(आज|aaj|today).*(schedule|meeting|मीटिंग|बैठक|कार्यक्रम)|(?:schedule|meeting|मीटिंग|बैठक).*(आज|aaj|today)", ci).containsMatchIn(t)) {
            return VoiceIntent.CalendarRead(CalendarReadRange.TODAY)
        }

        val avatarMatch = matches.firstOrNull()
        if (avatarMatch != null && sessionActive && OrbBehaviorPolicy.canSwitchCharacter(true, explicitlyNamed = true, requested = avatarMatch.first)) {
            return VoiceIntent.SwitchAvatar(avatarMatch.first)
        }

        if (endSessionWords.containsMatchIn(t)) return VoiceIntent.EndSession
        if (silenceWords.containsMatchIn(t)) return VoiceIntent.Silence
        if (words <= 4 && dismissWords.containsMatchIn(t)) return VoiceIntent.Dismiss
        if (system.containsMatchIn(t)) return VoiceIntent.SystemCheck
        if (weather.containsMatchIn(t)) return VoiceIntent.Weather
        if (news.containsMatchIn(t)) return VoiceIntent.News
        if (time.containsMatchIn(t)) return VoiceIntent.Time
        return VoiceIntent.Chat(raw.trim())
    }
}
