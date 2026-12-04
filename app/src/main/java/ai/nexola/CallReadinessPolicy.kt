package ai.nexola
enum class ReadinessItem { MICROPHONE, NOTIFICATIONS, OVERLAY, FULL_SCREEN_INTENT, BATTERY, SERVICE, MODELS }
data class ReadinessSnapshot(val microphone:Boolean,val notifications:Boolean,val overlay:Boolean,val fullScreenIntent:Boolean,val batteryExempt:Boolean,val serviceRunning:Boolean,val modelsArmed:Boolean) {
 fun isReady(item:ReadinessItem)=when(item){ReadinessItem.MICROPHONE->microphone;ReadinessItem.NOTIFICATIONS->notifications;ReadinessItem.OVERLAY->overlay;ReadinessItem.FULL_SCREEN_INTENT->fullScreenIntent;ReadinessItem.BATTERY->batteryExempt;ReadinessItem.SERVICE->serviceRunning;ReadinessItem.MODELS->modelsArmed}
 fun allReady()=ReadinessItem.values().all(::isReady)
}
enum class MicState { LISTENING, BUSY, PAUSED }
object MicAvailabilityPolicy {
 fun onRecorderUnavailable(wakeEnabled:Boolean)=if(wakeEnabled) MicState.BUSY else MicState.PAUSED
 fun shouldRetry(wakeEnabled:Boolean,serviceActive:Boolean,sessionOwnsMic:Boolean)=wakeEnabled&&serviceActive&&!sessionOwnsMic
 fun onRecorderAvailable(wakeEnabled:Boolean)=if(wakeEnabled) MicState.LISTENING else MicState.PAUSED
}
enum class CallSurface { OVERLAY, HEADS_UP_AND_LOCK, IN_APP }
object CallFallbackPolicy { fun next(after:CallSurface):CallSurface?=when(after){CallSurface.OVERLAY->CallSurface.HEADS_UP_AND_LOCK;CallSurface.HEADS_UP_AND_LOCK->CallSurface.IN_APP;CallSurface.IN_APP->null} }
