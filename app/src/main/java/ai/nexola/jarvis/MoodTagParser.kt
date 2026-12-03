package ai.nexola.jarvis

data class MoodTaggedText(
    val mood: OrbMood?,
    val cleanText: String
)

/** Extract the first recognised mood and remove every mood tag from the reply. */
object MoodTagParser {
    private val tagPattern = Regex(
        """\[\s*mood\s*:\s*([a-z]+)\s*\]""",
        RegexOption.IGNORE_CASE
    )

    fun parse(input: String): MoodTaggedText {
        var mood: OrbMood? = null
        val withoutTags = tagPattern.replace(input) { match ->
            if (mood == null) {
                mood = when (match.groupValues[1].uppercase()) {
                    "CALM" -> OrbMood.CALM
                    "HAPPY" -> OrbMood.HAPPY
                    "SERIOUS" -> OrbMood.SERIOUS
                    "WITTY" -> OrbMood.WITTY
                    "ALERT" -> OrbMood.ALERT
                    else -> null
                }
            }
            " "
        }
        return MoodTaggedText(
            mood = mood,
            cleanText = withoutTags.replace(Regex("\\s+"), " ").trim()
        )
    }
}
