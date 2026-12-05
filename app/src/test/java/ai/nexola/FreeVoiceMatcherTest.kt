package ai.nexola

import org.junit.Assert.assertEquals
import org.junit.Test

class FreeVoiceMatcherTest {
    @Test fun ranksHindiFemaleVoiceForNexula() {
        val voices = listOf(
            FreeVoiceCandidate("en-us-male", "en-US", setOf("gender=male")),
            FreeVoiceCandidate("hi-in-female", "hi-IN", setOf("gender=female")),
            FreeVoiceCandidate("hi-in-male", "hi-IN", setOf("gender=male"))
        )
        assertEquals("hi-in-female", FreeVoiceMatcher.rank(voices, Avatar.NEXULA, "नमस्ते सर").first().name)
    }

    @Test fun ranksMaleEnglishVoiceForJarvis() {
        val voices = listOf(
            FreeVoiceCandidate("en-IN-female", "en-IN", setOf("female")),
            FreeVoiceCandidate("en-GB-male", "en-GB", setOf("male"))
        )
        assertEquals("en-GB-male", FreeVoiceMatcher.rank(voices, Avatar.JARVIS, "Good morning, Sir").first().name)
    }

    @Test fun languageFallbackWorksWithoutGenderMetadata() {
        val voices = listOf(FreeVoiceCandidate("en-local", "en-IN"), FreeVoiceCandidate("hi-local", "hi-IN"))
        assertEquals("hi-local", FreeVoiceMatcher.rank(voices, Avatar.RIYA, "नमस्ते").first().name)
    }

    @Test fun EnglishOnlyNexulaReplySelectsEnglishVoice() {
        val voices = listOf(
            FreeVoiceCandidate("hi-local-female", "hi-IN", setOf("female")),
            FreeVoiceCandidate("en-local-female", "en-IN", setOf("female"))
        )
        assertEquals("en-local-female", FreeVoiceMatcher.rank(voices, Avatar.NEXULA, "Welcome Sir, I am online").first().name)
    }

    @Test fun RomanizedHindiSelectsHindiVoice() {
        val voices = listOf(
            FreeVoiceCandidate("en-local-female", "en-IN", setOf("female")),
            FreeVoiceCandidate("hi-local-female", "hi-IN", setOf("female"))
        )
        assertEquals("hi-local-female", FreeVoiceMatcher.rank(voices, Avatar.NEXULA, "Ji Sir, main sun rahi hoon").first().name)
    }

    @Test fun networkVoicesAreNeverSelected() {
        val voices = listOf(
            FreeVoiceCandidate("hi-network", "hi-IN", requiresNetwork = true),
            FreeVoiceCandidate("hi-local", "hi-IN")
        )
        assertEquals("hi-local", FreeVoiceMatcher.rank(voices, Avatar.RIYA, "नमस्ते").first().name)
    }

    @Test fun avatarProfilesUseRequestedRateAndPitch() {
        assertEquals(1.12f, FreeVoiceMatcher.profile(Avatar.NEXULA).pitch)
        assertEquals(1.0f, FreeVoiceMatcher.profile(Avatar.NEXULA).rate)
        assertEquals(1.22f, FreeVoiceMatcher.profile(Avatar.RIYA).pitch)
        assertEquals(0.98f, FreeVoiceMatcher.profile(Avatar.RIYA).rate)
        assertEquals(0.88f, FreeVoiceMatcher.profile(Avatar.JARVIS).pitch)
        assertEquals(0.92f, FreeVoiceMatcher.profile(Avatar.JARVIS).rate)
        assertEquals(1.15f, FreeVoiceMatcher.profile(Avatar.FRIDAY).pitch)
        assertEquals(1.12f, FreeVoiceMatcher.profile(Avatar.FRIDAY).rate)
        assertEquals(0.72f, FreeVoiceMatcher.profile(Avatar.ULTRON).pitch)
        assertEquals(0.85f, FreeVoiceMatcher.profile(Avatar.ULTRON).rate)
    }
}

class VoiceEngineModeTest {
    @Test fun defaultsToAutoForUnsetOrUnknownPreference() {
        assertEquals(VoiceEngineMode.AUTO, VoiceEngineMode.fromPreference(null))
        assertEquals(VoiceEngineMode.AUTO, VoiceEngineMode.fromPreference("unknown"))
    }

    @Test fun restoresManualModes() {
        assertEquals(VoiceEngineMode.VOICE_STUDIO_ONLY, VoiceEngineMode.fromPreference("voice_studio_only"))
        assertEquals(VoiceEngineMode.FREE_TTS_ONLY, VoiceEngineMode.fromPreference("free_tts_only"))
    }
}
