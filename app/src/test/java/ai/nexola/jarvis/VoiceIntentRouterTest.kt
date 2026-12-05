package ai.nexola.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceIntentRouterTest {
    @Test fun idleCharacterNameDoesNotWakeOrSwitch() {
        assertTrue(VoiceIntentRouter.route("Jarvis").let { it is VoiceIntent.Chat })
        assertTrue(VoiceIntentRouter.route("Riya").let { it is VoiceIntent.Chat })
    }

    @Test fun riyaRequiresHerExplicitName() {
        assertEquals(Avatar.RIYA, (VoiceIntentRouter.route("Riya", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
        assertTrue(VoiceIntentRouter.route("meri jaan", sessionActive = true) is VoiceIntent.Chat)
    }

    @Test fun switchesToUltronFromHindiVoiceCommand() {
        assertEquals(Avatar.ULTRON, (VoiceIntentRouter.route("अल्ट्रॉन से बात करना है मुझे", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test fun fridayMustBeExplicitlyNamed() {
        assertEquals(Avatar.FRIDAY, (VoiceIntentRouter.route("Friday से बात करो", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
        assertTrue(VoiceIntentRouter.route("प्राइड से बात करो", sessionActive = true) is VoiceIntent.Chat)
    }

    @Test fun nexulaSelectsCoreAvatar() {
        assertEquals(Avatar.NEXULA, (VoiceIntentRouter.route("Nexula", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test fun eachMainCharacterHasDistinctPersonalityAndVoiceProfile() {
        assertTrue(Avatar.JARVIS.personalityPrompt.contains("British butler"))
        assertTrue(Avatar.JARVIS.personalityPrompt.contains("quietly loyal"))
        assertTrue(Avatar.FRIDAY.personalityPrompt.contains("lightly sassy"))
        assertTrue(Avatar.FRIDAY.personalityPrompt.contains("playful energy"))
        assertTrue(Avatar.ULTRON.personalityPrompt.contains("philosophically sarcastic"))
        assertTrue(Avatar.ULTRON.personalityPrompt.contains("playful and non-threatening"))
        assertEquals("इंसान", Avatar.ULTRON.address)
        assertTrue(Avatar.ULTRON.wakeLines.first().contains("इंसान"))
        assertTrue(Avatar.ULTRON.speechPitch > 0.7f)
        assertTrue(Avatar.ULTRON.speechRate > 0.85f)
        assertTrue(Avatar.JARVIS.personalityPrompt != Avatar.ULTRON.personalityPrompt)
        assertTrue(Avatar.JARVIS.personalityPrompt != Avatar.FRIDAY.personalityPrompt)
        assertTrue(Avatar.ULTRON.personalityPrompt != Avatar.FRIDAY.personalityPrompt)
        assertTrue(Avatar.JARVIS.speechRate != Avatar.ULTRON.speechRate)
        assertTrue(Avatar.FRIDAY.speechPitch != Avatar.JARVIS.speechPitch)
        assertTrue(listOf(Avatar.JARVIS, Avatar.FRIDAY, Avatar.ULTRON, Avatar.NEXULA, Avatar.RIYA)
            .map { it.personalityPrompt }.distinct().size == 5)
    }

    @Test fun spokenNamesActivateImmediately() {
        assertEquals(Avatar.JARVIS, (VoiceIntentRouter.route("Jarvis", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.ULTRON, (VoiceIntentRouter.route("Ultron", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.FRIDAY, (VoiceIntentRouter.route("Friday", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.NEXULA, (VoiceIntentRouter.route("नेक्सुला", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.FRIDAY, (VoiceIntentRouter.route("फ्राइडे", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test fun bareNameAliasesDoNotNeedExtraCommandWords() {
        assertEquals(Avatar.JARVIS, (VoiceIntentRouter.route("जार्विस", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.ULTRON, (VoiceIntentRouter.route("अल्ट्रॉन", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.FRIDAY, (VoiceIntentRouter.route("Friday", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.NEXULA, (VoiceIntentRouter.route("Nexula", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test fun naturalHindiAndEnglishPhrasesActivateAvatars() {
        assertEquals(Avatar.ULTRON, (VoiceIntentRouter.route("Ultron से बात करनी है", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.JARVIS, (VoiceIntentRouter.route("Jarvis बोलो", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.FRIDAY, (VoiceIntentRouter.route("मैं Friday बोल रही हूँ", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
        assertEquals(Avatar.ULTRON, (VoiceIntentRouter.route("I am Ultron", sessionActive = true) as VoiceIntent.SwitchAvatar).avatar)
    }

    @Test fun falseFridayAliasIsNotAccepted() {
        assertTrue(VoiceIntentRouter.route("एडिट", sessionActive = true) is VoiceIntent.Chat)
    }

    @Test fun unrelatedWordsDoNotActivateAnAvatar() {
        assertTrue(VoiceIntentRouter.route("आज का दिन अच्छा है", sessionActive = true) is VoiceIntent.Chat)
        assertTrue(VoiceIntentRouter.route("I need a jar", sessionActive = true) is VoiceIntent.Chat)
    }

    @Test fun silenceCommandStopsSpeechWithoutEndingSession() {
        assertEquals(VoiceIntent.Silence, VoiceIntentRouter.route("चुप हो जाओ", sessionActive = true))
        assertEquals(VoiceIntent.Silence, VoiceIntentRouter.route("stop talking", sessionActive = true))
        assertEquals(VoiceIntent.Silence, VoiceIntentRouter.route("बोलना बंद करो", sessionActive = true))
    }

    @Test fun endSessionCommandStopsLiveVoice() {
        assertEquals(VoiceIntent.EndSession, VoiceIntentRouter.route("Live Voice बंद करो", sessionActive = true))
        assertEquals(VoiceIntent.EndSession, VoiceIntentRouter.route("बंद हो जाओ", sessionActive = true))
        assertEquals(VoiceIntent.EndSession, VoiceIntentRouter.route("end session", sessionActive = true))
    }
}
