package ai.nexola.jarvis

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceIntentRouterTest {
    @Test
    fun switchesToUltronFromHindiVoiceCommand() {
        val result = VoiceIntentRouter.route("अल्ट्रॉन से बात करना है मुझे")
        assertEquals(Avatar.ULTRON, (result as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test
    fun fridaySpeechRecognitionAliasesAreAccepted() {
        val result = VoiceIntentRouter.route("प्राइड से बात करो")
        assertEquals(Avatar.FRIDAY, (result as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test
    fun nexulaSelectsDefaultJarvisAvatar() {
        val result = VoiceIntentRouter.route("Nexula")
        assertEquals(Avatar.JARVIS, (result as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test
    fun naturalEnglishPhraseSwitchesToUltron() {
        val result = VoiceIntentRouter.route("I want to talk to Ultron")
        assertEquals(Avatar.ULTRON, (result as VoiceIntent.SwitchAvatar).avatar)
    }
}
