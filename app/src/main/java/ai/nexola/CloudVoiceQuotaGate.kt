package ai.nexola

internal class CloudVoiceQuotaGate(
    private val clockMillis: () -> Long,
    initialBlockedUntilMillis: Long = 0L,
    private val blockDurationMillis: Long = DEFAULT_BLOCK_DURATION_MS
) {
    @Volatile var blockedUntilMillis: Long = initialBlockedUntilMillis
        private set
    private var probeInFlight = false
    val hasBlockHistory: Boolean get() = blockedUntilMillis > 0L

    @Synchronized fun shouldUseOffline(): Boolean {
        if (blockedUntilMillis <= 0L) return false
        if (clockMillis() < blockedUntilMillis || probeInFlight) return true
        probeInFlight = true
        return false
    }
    @Synchronized fun onQuotaReached() {
        blockedUntilMillis = clockMillis() + blockDurationMillis
        probeInFlight = false
    }
    @Synchronized fun onCloudSuccess() {
        blockedUntilMillis = 0L
        probeInFlight = false
    }
    @Synchronized fun onCloudFailure() { probeInFlight = false }
    @Synchronized fun isBlockedNow(): Boolean = blockedUntilMillis > clockMillis()

    companion object { const val DEFAULT_BLOCK_DURATION_MS = 30L * 60L * 1000L }
}

internal object AvatarVoiceRouting {
    fun voiceAvatarFor(avatar: ai.nexola.jarvis.Avatar): Avatar = when (avatar) {
        ai.nexola.jarvis.Avatar.JARVIS -> Avatar.JARVIS
        ai.nexola.jarvis.Avatar.FRIDAY -> Avatar.FRIDAY
        ai.nexola.jarvis.Avatar.ULTRON -> Avatar.ULTRON
        ai.nexola.jarvis.Avatar.NEXULA -> Avatar.NEXULA
        ai.nexola.jarvis.Avatar.RIYA -> Avatar.RIYA
        ai.nexola.jarvis.Avatar.DEVICE -> Avatar.NEXULA
    }
    fun canFallbackFor(requested: Avatar, fallback: Avatar): Boolean = requested == fallback
}
