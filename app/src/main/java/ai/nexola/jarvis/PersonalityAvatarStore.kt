package ai.nexola.jarvis

import android.content.Context

/** Canonical persona preference with legacy-key mirroring for compatibility. */
object PersonalityAvatarStore {
    private const val APP_PREFS = "nexolaai"
    private const val JARVIS_PREFS = "nexola_jarvis"
    private const val KEY_PERSONA = "assistant_persona"
    private const val KEY_LEGACY_PERSONALITY = "personality_mode"
    private const val KEY_LEGACY_AVATAR = "avatar"
    private val supported = setOf("JARVIS", "ULTRON", "FRIDAY", "PROFESSIONAL", "FRIENDLY", "WITTY", "CONCISE")

    fun current(context: Context): String {
        val app = context.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE)
        val saved = app.getString(KEY_PERSONA, null) ?: app.getString(KEY_LEGACY_PERSONALITY, null)
        if (!saved.isNullOrBlank() && saved.uppercase() in supported) return saved.uppercase()
        val legacyAvatar = context.getSharedPreferences(JARVIS_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LEGACY_AVATAR, "JARVIS") ?: "JARVIS"
        return legacyAvatar.uppercase().takeIf { it in supported } ?: "JARVIS"
    }

    fun set(context: Context, persona: String) {
        val key = persona.trim().uppercase().takeIf { it in supported } ?: "JARVIS"
        val avatar = when (key) {
            "ULTRON" -> "ULTRON"
            "FRIDAY" -> "FRIDAY"
            else -> "JARVIS"
        }
        context.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PERSONA, key).putString(KEY_LEGACY_PERSONALITY, key).apply()
        context.getSharedPreferences(JARVIS_PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_LEGACY_AVATAR, avatar).apply()
        OrbStateHolder.setAvatar(Avatar.valueOf(avatar))
    }

    fun avatar(context: Context): Avatar = when (current(context)) {
        "ULTRON" -> Avatar.ULTRON
        "FRIDAY" -> Avatar.FRIDAY
        else -> Avatar.JARVIS
    }

    fun setAvatar(context: Context, avatar: Avatar) = set(context, avatar.name)
}
