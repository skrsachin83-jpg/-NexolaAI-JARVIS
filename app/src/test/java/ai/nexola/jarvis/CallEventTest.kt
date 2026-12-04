package ai.nexola.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallEventTest {
    @Test fun eachWakeModelMapsToExactlyItsAvatar() {
        assertEquals(Avatar.NEXULA, CallEvent.fromWakeModel("NEXULA")?.avatarId)
        assertEquals(Avatar.JARVIS, CallEvent.fromWakeModel("jarvis")?.avatarId)
        assertEquals(Avatar.ULTRON, CallEvent.fromWakeModel("Ultron")?.avatarId)
        assertEquals(Avatar.FRIDAY, CallEvent.fromWakeModel("friday")?.avatarId)
        assertEquals(Avatar.RIYA, CallEvent.fromWakeModel("Riya")?.avatarId)
        assertNull(CallEvent.fromWakeModel("unknown"))
    }

    @Test fun wakeModelCallSourceIsWakeWord() {
        assertEquals(CallSource.WAKE_WORD, CallEvent.fromWakeModel("Friday")?.source)
    }

    @Test fun voiceNameAndButtonUseTheSameTypedCallEvent() {
        assertEquals(CallSource.VOICE_NAME, CallEvent(Avatar.ULTRON, CallSource.VOICE_NAME).source)
        assertEquals(Avatar.ULTRON, CallEvent(Avatar.ULTRON, CallSource.VOICE_NAME).avatarId)
        assertEquals(CallSource.BUTTON, CallEvent(Avatar.RIYA, CallSource.BUTTON).source)
        assertEquals(CallSource.TILE, CallEvent(Avatar.JARVIS, CallSource.TILE).source)
        assertEquals(CallSource.NOTIFICATION, CallEvent(Avatar.NEXULA, CallSource.NOTIFICATION).source)
        assertEquals(CallSource.ASSISTANT, CallEvent(Avatar.FRIDAY, CallSource.ASSISTANT).source)
        assertEquals(Avatar.RIYA, CallEvent(Avatar.RIYA, CallSource.BUTTON).avatarId)
    }
}
