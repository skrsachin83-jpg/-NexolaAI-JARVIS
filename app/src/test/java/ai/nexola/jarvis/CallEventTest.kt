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
}
