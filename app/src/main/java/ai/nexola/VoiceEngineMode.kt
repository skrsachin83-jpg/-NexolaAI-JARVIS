package ai.nexola

enum class VoiceEngineMode(val preferenceValue: String, val label: String) {
    AUTO("auto", "Auto (Voice Studio → Free TTS)"),
    VOICE_STUDIO_ONLY("voice_studio_only", "Voice Studio Only"),
    FREE_TTS_ONLY("free_tts_only", "Free TTS Only");

    companion object {
        const val PREF_KEY = "voice_engine_mode"
        fun fromPreference(value: String?): VoiceEngineMode =
            entries.firstOrNull { it.preferenceValue == value } ?: AUTO
    }
}
