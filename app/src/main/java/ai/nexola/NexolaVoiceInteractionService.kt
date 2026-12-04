package ai.nexola
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
/** Assistant gesture is an explicit user action; call the last explicitly used character. */
class NexolaVoiceInteractionService:VoiceInteractionService(){
 override fun onLaunchVoiceAssist(args:Bundle?){
  super.onLaunchVoiceAssist(args)
  val p=getSharedPreferences("nexolaai",MODE_PRIVATE)
  val last=p.getString("last_called_avatar",p.getString("selected_avatar","JARVIS"))?:"JARVIS"
  startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
   .putExtra(CallPickerActivity.EXTRA_CALL_LAUNCH,true)
   .putExtra(WakeWordService.EXTRA_AVATAR_ID,last)
   .putExtra(CallPickerActivity.EXTRA_CALL_SOURCE,"ASSISTANT"))
 }
}
