package ai.nexola
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
/** Android invokes this only after the user explicitly selects NexolaAI as device assistant and launches it. */
class NexolaVoiceInteractionService:VoiceInteractionService(){
 override fun onLaunchVoiceAssist(args:Bundle?){super.onLaunchVoiceAssist(args);startActivity(Intent(this,CallPickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(CallPickerActivity.EXTRA_CALL_SOURCE,"ASSISTANT"))}
}
