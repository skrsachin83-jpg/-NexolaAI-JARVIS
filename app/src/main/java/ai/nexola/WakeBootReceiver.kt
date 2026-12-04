package ai.nexola
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.graphics.drawable.Icon
import android.os.Build
/** Reboot recovery is notification-only: never starts microphone or shows a character from boot. */
class WakeBootReceiver:BroadcastReceiver(){
 override fun onReceive(context:Context,intent:Intent?){
  if(intent?.action!=Intent.ACTION_BOOT_COMPLETED)return
  val enabled=context.getSharedPreferences(WakeWordService.PREFS,Context.MODE_PRIVATE)
   .getBoolean(WakeWordService.PREF_SERVICE_WAKE_ENABLED,false)
  if(!enabled)return
  try{
   val nm=context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
   val channel="nexola_wake_recovery"
   if(Build.VERSION.SDK_INT>=26){val ch=NotificationChannel(channel,"Wake Word recovery",NotificationManager.IMPORTANCE_DEFAULT);ch.setSound(null,null);ch.enableVibration(false);nm.createNotificationChannel(ch)}
   val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
   val resume=PendingIntent.getForegroundService(context,912,Intent(context,WakeWordService::class.java).setAction(WakeWordService.ACTION_START),flags)
   val b=if(Build.VERSION.SDK_INT>=26)Notification.Builder(context,channel) else Notification.Builder(context)
   nm.notify(4102,b.setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("Nexola Wake Word")
    .setContentText("Wake Word was ON before reboot — tap Resume to restart listening")
    .setAutoCancel(true).addAction(Notification.Action.Builder(Icon.createWithResource(context,android.R.drawable.ic_media_play),"Resume",resume).build()).build())
  }catch(_:Exception){}
 }
}
