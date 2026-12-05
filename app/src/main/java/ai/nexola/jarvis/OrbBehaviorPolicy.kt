package ai.nexola.jarvis

/** Pure policy shared by runtime entry points and JVM tests. */
object OrbBehaviorPolicy {
    const val ORB_HIDE_DELAY_MS: Long = 2_500L

    enum class Trigger { NEXULA_WAKE_WORD, IN_APP_MIC, CHARACTER_NAME, SHAKE }
    enum class VoiceRoute { CLOUD, OFFLINE, SILENT }

    fun canActivateFromIdle(trigger: Trigger, shakeEnabled: Boolean = false): Boolean = when (trigger) {
        Trigger.NEXULA_WAKE_WORD, Trigger.IN_APP_MIC -> true
        Trigger.SHAKE -> shakeEnabled
        Trigger.CHARACTER_NAME -> false
    }

    fun isExactWakeWord(text: String): Boolean =
        text.trim().equals("nexula", ignoreCase = true)

    fun canSwitchCharacter(sessionActive: Boolean, explicitlyNamed: Boolean, requested: Avatar): Boolean =
        sessionActive && explicitlyNamed && requested != Avatar.DEVICE

    fun voiceRoute(cloudVoiceSaved: Boolean, offlineVoiceSaved: Boolean): VoiceRoute = when {
        cloudVoiceSaved -> VoiceRoute.CLOUD
        offlineVoiceSaved -> VoiceRoute.OFFLINE
        else -> VoiceRoute.SILENT
    }

    fun hideAt(idleAtMillis: Long): Long = idleAtMillis + ORB_HIDE_DELAY_MS

    fun shouldHide(nowMillis: Long, idleAtMillis: Long, callGenerationUnchanged: Boolean): Boolean =
        callGenerationUnchanged && nowMillis >= hideAt(idleAtMillis)

    fun shouldInterrupt(state: OrbState, newCommandArrived: Boolean): Boolean =
        state == OrbState.SPEAKING && newCommandArrived

    fun mayRunSensitivePhoneAction(deviceLocked: Boolean, userConfirmed: Boolean): Boolean =
        !deviceLocked && userConfirmed

    fun shouldDraw(state: OrbState): Boolean = state != OrbState.IDLE
}
