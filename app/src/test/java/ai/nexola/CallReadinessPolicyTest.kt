package ai.nexola
import org.junit.Assert.*
import org.junit.Test
class CallReadinessPolicyTest {
 @Test fun readinessRequiresEveryPrerequisite(){val s=ReadinessSnapshot(true,true,true,true,true,true,true);assertTrue(s.allReady());assertFalse(s.copy(overlay=false).allReady());assertFalse(s.copy(modelsArmed=false).isReady(ReadinessItem.MODELS))}
 @Test fun micBusyPausesAndOnlyRetriesWhenWakeIsEnabled(){assertEquals(MicState.BUSY,MicAvailabilityPolicy.onRecorderUnavailable(true));assertEquals(MicState.PAUSED,MicAvailabilityPolicy.onRecorderUnavailable(false));assertTrue(MicAvailabilityPolicy.shouldRetry(true,true,false));assertFalse(MicAvailabilityPolicy.shouldRetry(false,true,false));assertFalse(MicAvailabilityPolicy.shouldRetry(true,true,true));assertEquals(MicState.LISTENING,MicAvailabilityPolicy.onRecorderAvailable(true))}
 @Test fun overlayFallbackIsOrdered(){assertEquals(CallSurface.HEADS_UP_AND_LOCK,CallFallbackPolicy.next(CallSurface.OVERLAY));assertEquals(CallSurface.IN_APP,CallFallbackPolicy.next(CallSurface.HEADS_UP_AND_LOCK));assertNull(CallFallbackPolicy.next(CallSurface.IN_APP))}
}
