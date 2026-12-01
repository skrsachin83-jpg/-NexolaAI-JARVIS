package ai.nexola

/**
 * Stable UI/persona identifiers for the five cloud-locked speaking avatars.
 *
 * This file intentionally contains no Android TextToSpeech implementation,
 * device voice selection, offline speech, or fallback playback.
 */
enum class Avatar(val displayName: String) {
    JARVIS("Jarvis"),
    FRIDAY("Friday"),
    ULTRON("Ultron"),
    NEXULA("Nexula"),
    RIYA("Riya")
}
