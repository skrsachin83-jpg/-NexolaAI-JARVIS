package ai.nexola

import java.util.Locale

enum class PreferredVoiceGender { FEMALE, MALE }

data class AvatarFreeVoiceProfile(
    val gender: PreferredVoiceGender,
    val language: String,
    val pitch: Float,
    val rate: Float
)

data class FreeVoiceCandidate(
    val name: String,
    val localeTag: String,
    val features: Set<String> = emptySet(),
    val quality: Int = 0,
    val requiresNetwork: Boolean = false
)

/**
 * Android's TextToSpeech.Voice has no gender property. Match only explicit
 * gender hints exposed in the voice name/features; otherwise rank by language
 * and let the avatar's pitch/rate preserve its character.
 */
object FreeVoiceMatcher {
    fun profile(avatar: Avatar): AvatarFreeVoiceProfile = when (avatar) {
        Avatar.NEXULA -> AvatarFreeVoiceProfile(PreferredVoiceGender.FEMALE, "hi", 1.12f, 1.0f)
        Avatar.RIYA -> AvatarFreeVoiceProfile(PreferredVoiceGender.FEMALE, "hi", 1.22f, 0.98f)
        Avatar.JARVIS -> AvatarFreeVoiceProfile(PreferredVoiceGender.MALE, "en", 0.88f, 0.92f)
        Avatar.FRIDAY -> AvatarFreeVoiceProfile(PreferredVoiceGender.FEMALE, "en", 1.15f, 1.12f)
        Avatar.ULTRON -> AvatarFreeVoiceProfile(PreferredVoiceGender.MALE, "en", 0.72f, 0.85f)
    }

    fun preferredLanguage(avatar: Avatar, text: String): String {
        if (text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.DEVANAGARI }) return "hi"
        val latinWords = text.lowercase(Locale.ROOT).split(Regex("[^a-z]+")).filter { it.isNotBlank() }
        if (latinWords.isEmpty()) return profile(avatar).language
        if (latinWords.any { it in HINGLISH_HINTS }) return "hi"
        return "en"
    }

    fun rank(candidates: List<FreeVoiceCandidate>, avatar: Avatar, text: String): List<FreeVoiceCandidate> {
        val profile = profile(avatar)
        val language = preferredLanguage(avatar, text)
        return candidates.asSequence()
            .filterNot { it.requiresNetwork }
            .sortedWith(
                compareByDescending<FreeVoiceCandidate> { score(it, profile, language) }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
            .toList()
    }

    private fun score(candidate: FreeVoiceCandidate, profile: AvatarFreeVoiceProfile, language: String): Int {
        val locale = Locale.forLanguageTag(candidate.localeTag)
        val metadata = (candidate.name + " " + candidate.features.joinToString(" ")).lowercase(Locale.ROOT)
        val gender = when {
            FEMALE_HINT.containsMatchIn(metadata) -> PreferredVoiceGender.FEMALE
            MALE_HINT.containsMatchIn(metadata) -> PreferredVoiceGender.MALE
            else -> null
        }
        val genderScore = when (gender) {
            profile.gender -> 24
            null -> 0
            else -> -12
        }
        val languageScore = if (locale.language.equals(language, true)) 40 else 0
        val countryScore = when {
            language == "hi" && locale.country.equals("IN", true) -> 8
            language == "en" && locale.country.equals("IN", true) -> 6
            language == "en" && locale.country.equals("GB", true) && profile.gender == PreferredVoiceGender.MALE -> 5
            else -> 0
        }
        return languageScore + countryScore + genderScore + candidate.quality.coerceIn(0, 500) / 100
    }

    private val HINGLISH_HINTS = setOf(
        "aap", "apka", "apki", "hai", "hain", "ho", "hun", "hu", "haan",
        "kya", "kaise", "kaisa", "kaisi", "kyun", "kyuki", "nahi", "nahin",
        "mujhe", "mujhko", "mera", "meri", "mere", "tum", "tumhara", "tumhari",
        "main", "mai", "hum", "ham", "kar", "karo", "karein", "batao", "boliye",
        "ji", "achha", "accha", "theek", "thik", "rahi", "raha", "rahe"
    )
    private val FEMALE_HINT = Regex("(?:^|[^a-z])(?:female|woman|feminine)(?:$|[^a-z])")
    private val MALE_HINT = Regex("(?:^|[^a-z])(?:male|man|masculine)(?:$|[^a-z])")
}
