package ai.nexola.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceIntentRouterTest {
    @Test fun switchesToUltronFromHindiVoiceCommand() {
        assertEquals(Avatar.ULTRON, (VoiceIntentRouter.route("अल्ट्रॉन से बात करना है मुझे") as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test fun fridaySpeechRecognitionAliasIsAccepted() {
        assertEquals(Avatar.FRIDAY, (VoiceIntentRouter.route("प्राइड से बात करो") as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test fun nexulaSelectsCoreAvatar() {
        assertEquals(Avatar.NEXULA, (VoiceIntentRouter.route("Nexula") as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test fun eachMainCharacterHasDistinctPersonalityAndVoiceProfile() {
        assertTrue(Avatar.JARVIS.personalityPrompt.contains("butler") || Avatar.JARVIS.personalityPrompt.contains("JARVIS"))
        assertTrue(Avatar.ULTRON.personalityPrompt.contains("savage sarcasm"))
        assertTrue(Avatar.ULTRON.personalityPrompt.contains("dark devil attitude"))
        assertTrue(Avatar.ULTRON.address != "इंसान")
        assertTrue(Avatar.ULTRON.wakeLines.first().contains("बोलिए"))
        assertEquals("सर", Avatar.ULTRON.address)
        assertTrue(Avatar.ULTRON.speechPitch > 0.7f)
        assertTrue(Avatar.ULTRON.speechRate > 0.85f)
        assertTrue(Avatar.FRIDAY.personalityPrompt.contains("playful"))
        assertTrue(Avatar.JARVIS.personalityPrompt != Avatar.ULTRON.personalityPrompt)
        assertTrue(Avatar.JARVIS.personalityPrompt != Avatar.FRIDAY.personalityPrompt)
        assertTrue(Avatar.ULTRON.personalityPrompt != Avatar.FRIDAY.personalityPrompt)
        assertTrue(Avatar.JARVIS.speechRate != Avatar.ULTRON.speechRate)
        assertTrue(Avatar.FRIDAY.speechPitch != Avatar.JARVIS.speechPitch)
    }

    @Test fun spokenNamesActivateImmediately() {
        assertEquals(Avatar.JARVIS, (VoiceIntentRouter.route("Jarvis") as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.ULTRON, (VoiceIntentRouter.route("Ultron") as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.FRIDAY, (VoiceIntentRouter.route("Friday") as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.NEXULA, (VoiceIntentRouter.route("नेक्सोला") as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.FRIDAY, (VoiceIntentRouter.route("प्राइडो") as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test fun bareNameAliasesDoNotNeedExtraCommandWords() {
        assertEquals(Avatar.JARVIS, (VoiceIntentRouter.route("जार्विस") as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.ULTRON, (VoiceIntentRouter.route("अल्ट्रॉन") as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.FRIDAY, (VoiceIntentRouter.route("प्राइडो") as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.NEXULA, (VoiceIntentRouter.route("Nexola") as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test fun naturalHindiAndEnglishPhrasesActivateAvatars() {
        assertEquals(Avatar.ULTRON, (VoiceIntentRouter.route("Ultron से बात करनी है") as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.JARVIS, (VoiceIntentRouter.route("Jarvis बोलो") as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.FRIDAY, (VoiceIntentRouter.route("मैं Friday बोल रही हूँ") as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.ULTRON, (VoiceIntentRouter.route("I am Ultron") as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test fun falseFridayAliasIsNotAccepted() {
        assertTrue(VoiceIntentRouter.route("एडिट") is VoiceIntent.Chat)
    }

    @Test fun unrelatedWordsDoNotActivateAnAvatar() {
        assertTrue(VoiceIntentRouter.route("आज का दिन अच्छा है") is VoiceIntent.Chat)
        assertTrue(VoiceIntentRouter.route("I need a jar") is VoiceIntent.Chat)
    }

    @Test fun silenceCommandStopsSpeechWithoutEndingSession() {
        assertEquals(VoiceIntent.Silence, VoiceIntentRouter.route("चुप हो जाओ"))
        assertEquals(VoiceIntent.Silence, VoiceIntentRouter.route("stop talking"))
        assertEquals(VoiceIntent.Silence, VoiceIntentRouter.route("बोलना बंद करो"))
    }

    @Test fun endSessionCommandStopsLiveVoice() {
        assertEquals(VoiceIntent.EndSession, VoiceIntentRouter.route("Live Voice बंद करो"))
        assertEquals(VoiceIntent.EndSession, VoiceIntentRouter.route("बंद हो जाओ"))
        assertEquals(VoiceIntent.EndSession, VoiceIntentRouter.route("end session"))
    }
}
