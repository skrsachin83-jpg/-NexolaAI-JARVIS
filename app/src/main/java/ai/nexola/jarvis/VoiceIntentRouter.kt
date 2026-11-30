package ai.nexola.jarvis

import java.util.Locale

sealed class VoiceIntent {
    data class SwitchAvatar(val avatar: Avatar) : VoiceIntent()
    object Time : VoiceIntent()
    object Weather : VoiceIntent()
    object News : VoiceIntent()
    object SystemCheck : VoiceIntent()
    object Dismiss : VoiceIntent()
    data class Chat(val text: String) : VoiceIntent()
}

/**
 * Turns what the user said (Hindi, Hinglish or English) into an action, with no buttons.
 * Anything that is not recognised goes to the AI as normal chat.
 */
object VoiceIntentRouter {

    private val ci = RegexOption.IGNORE_CASE

    private val modeWords = Regex(
        "(mode|मोड|बनो|बात|baat|आओ|aao|बुलाओ|bulao|switch|चालू|बन जाओ|आ जाओ|चाहिए|चेंज|talk|talk to|activate|select|change to|switch to|come here|मेरे साथ|बात करना|बात करो|बुला दो|लाओ|बोल रहा|बोल रही|मैं हूँ|मैं हूं|i am|this is)", ci
    )
    private val dismissWords = Regex(
        "^(बस|रुको|रुक जाओ|चुप|चुप हो जाओ|stop|cancel|ठीक है|ठीक है धन्यवाद|धन्यवाद|शुक्रिया|thanks|thank you|bye|बाय|जाओ|हो गया|that'?s all|nothing|कुछ नहीं)$", ci
    )
    private val system = Regex(
        "(सिस्टम चेक|system check|डायग्नोस्टिक|diagnostic|बैटरी कितनी|स्टोरेज कितना|फ़ोन का हाल|फोन का हाल|फोन कैसा है|फ़ोन कैसा है)", ci
    )
    private val weather = Regex(
        "(मौसम|weather|तापमान|temperature|बारिश होगी|कितनी गर्मी|कितनी ठंड)", ci
    )
    private val news = Regex("(खबर|खबरें|न्यूज़|न्यूज|news|समाचार|headlines)", ci)
    private val time = Regex(
        "(कितने बजे|टाइम क्या|समय क्या|समय बताओ|टाइम बताओ|what('?s| is) the time|what time|आज की तारीख|आज कौन सा दिन|date today)", ci
    )

    fun route(raw: String): VoiceIntent {
        val t = raw.lowercase(Locale.ROOT).trim().trimEnd('.', '?', '!', '।')
        val words = t.split(Regex("\\s+")).filter { it.isNotEmpty() }.size

        for (a in Avatar.values()) {
            if (a.triggers.any { t.contains(it) }) {
                if (words <= 3 || modeWords.containsMatchIn(t)) return VoiceIntent.SwitchAvatar(a)
            }
        }
        if (words <= 4 && dismissWords.containsMatchIn(t)) return VoiceIntent.Dismiss
        if (system.containsMatchIn(t)) return VoiceIntent.SystemCheck
        if (weather.containsMatchIn(t)) return VoiceIntent.Weather
        if (news.containsMatchIn(t)) return VoiceIntent.News
        if (time.containsMatchIn(t)) return VoiceIntent.Time
        return VoiceIntent.Chat(raw.trim())
    }
}
