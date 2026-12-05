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
        assertTrue(Avatar.JARVIS.personalityPrompt.contains("butler") || Avatar.JARVIS.personalityPrompt.contains("JARVIS"))
        assertTrue(Avatar.ULTRON.personalityPrompt.contains("savage sarcasm"))
        assertTrue(Avatar.ULTRON.personalityPrompt.contains("dark devil attitude"))
        assertTrue(Avatar.ULTRON.address != "इंसान")
        assertTrue(Avatar.ULTRON.wakeLines.first().contains("बोलिए"))
        assertEquals("सर", Avatar.ULTRON.address)
        assertTrue(Avatar.ULTRON.speechPitch > 0.7f)
        assertTrue(Avatar.ULTRON.speechRate >= 0.85f)
        assertTrue(Avatar.FRIDAY.personalityPrompt.contains("playful"))
        assertTrue(Avatar.JARVIS.personalityPrompt != Avatar.ULTRON.personalityPrompt)
        assertTrue(Avatar.JARVIS.personalityPrompt != Avatar.FRIDAY.personalityPrompt)
        assertTrue(Avatar.ULTRON.personalityPrompt != Avatar.FRIDAY.personalityPrompt)
        assertTrue(Avatar.JARVIS.speechRate != Avatar.ULTRON.speechRate)
        assertTrue(Avatar.FRIDAY.speechPitch != Avatar.JARVIS.speechPitch)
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

    @Test fun youtubeVoiceCommandsExtractOnlyTheSearchQuery() {
        assertEquals("Arijit Singh songs", (VoiceIntentRouter.route("YouTube pe Arijit Singh songs chalao") as VoiceIntent.YouTubeSearch).query)
        assertEquals("Bhojpuri hits", (VoiceIntentRouter.route("यूट्यूब पर Bhojpuri hits दिखाओ") as VoiceIntent.YouTubeSearch).query)
        assertEquals("lofi mix", (VoiceIntentRouter.route("play lofi mix on YouTube") as VoiceIntent.YouTubeSearch).query)
        assertEquals("Friday hits", (VoiceIntentRouter.route("YouTube pe Friday hits chalao", sessionActive = true) as VoiceIntent.YouTubeSearch).query)
    }

    @Test fun calendarVoiceCommandsSelectTheRequestedWindow() {
        assertEquals(CalendarReadRange.TODAY, (VoiceIntentRouter.route("aaj meri meetings") as VoiceIntent.CalendarRead).range)
        assertEquals(CalendarReadRange.TOMORROW, (VoiceIntentRouter.route("kal ka schedule") as VoiceIntent.CalendarRead).range)
        assertEquals(CalendarReadRange.NEXT_EVENT, (VoiceIntentRouter.route("next event") as VoiceIntent.CalendarRead).range)
    }
}
