package ai.nexola.jarvis
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import ai.nexola.CallPickerActivity
object CallDebugLog {
 fun record(ctx:Context,reason:String){
  val p=ctx.getSharedPreferences("nexola_call_debug",Context.MODE_PRIVATE)
  val old=p.getString("entries","")?: ""
  val lines=(old.lines()+(System.currentTimeMillis().toString()+" | "+reason)).filter{it.isNotBlank()}.takeLast(40)
  p.edit().putString("entries",lines.joinToString("\n")).apply()
 }
}
object CallFallbackNotifier {
 private const val CHANNEL="nexola_call_fallback"
 fun post(ctx:Context,avatarId:String){
  try{
   val nm=ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
   if(Build.VERSION.SDK_INT>=26){val ch=NotificationChannel(CHANNEL,"Character call fallback",NotificationManager.IMPORTANCE_HIGH);ch.setSound(null,null);ch.enableVibration(false);nm.createNotificationChannel(ch)}
   val flags=PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
   val lock=PendingIntent.getActivity(ctx,710,Intent(ctx,VoiceLockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),flags)
   val picker=PendingIntent.getActivity(ctx,711,Intent(ctx,CallPickerActivity::class.java).putExtra(CallPickerActivity.EXTRA_CALL_SOURCE,"NOTIFICATION").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),flags)
   val b=if(Build.VERSION.SDK_INT>=26)Notification.Builder(ctx,CHANNEL) else Notification.Builder(ctx)
   val n=b.setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("NexolaAI call")
    .setContentText("Overlay unavailable — "+avatarId+" is ready")
    .setCategory(Notification.CATEGORY_CALL).setAutoCancel(true).setFullScreenIntent(lock,true)
    .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(ctx,android.R.drawable.ic_btn_speak_now),"Call character",picker).build()).build()
   nm.notify(7712,n)
  }catch(e:Exception){CallDebugLog.record(ctx,"Call fallback notification failed: "+e.javaClass.simpleName)}
 }
}
