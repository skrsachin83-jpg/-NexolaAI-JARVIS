package ai.nexola
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
/** Minimal session host required for Android to offer NexolaAI as a selectable assistant. */
class NexolaVoiceInteractionSessionService:VoiceInteractionSessionService(){
 override fun onNewSession(args:android.os.Bundle?):VoiceInteractionSession=VoiceInteractionSession(this)
}
