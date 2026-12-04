package ai.nexola
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
/** Session is invoked only by the explicit system-assistant gesture. */
class NexolaVoiceInteractionSessionService:VoiceInteractionSessionService(){
 override fun onNewSession(args:Bundle?):VoiceInteractionSession=NexolaAssistantSession(this)
}
private class NexolaAssistantSession(private val appContext:Context):VoiceInteractionSession(appContext){
 override fun onShow(args:Bundle?,showFlags:Int){
  super.onShow(args,showFlags)
  val p=appContext.getSharedPreferences("nexolaai",Context.MODE_PRIVATE)
  val last=p.getString("last_called_avatar",p.getString("selected_avatar","JARVIS"))?:"JARVIS"
  appContext.startActivity(Intent(appContext,MainActivity::class.java)
   .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
   .putExtra(CallPickerActivity.EXTRA_CALL_LAUNCH,true)
   .putExtra(WakeWordService.EXTRA_AVATAR_ID,last)
   .putExtra(CallPickerActivity.EXTRA_CALL_SOURCE,"ASSISTANT"))
 }
}
