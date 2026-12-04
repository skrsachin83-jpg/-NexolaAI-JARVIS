package ai.nexola
import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
/** Live checklist; Fix actions never enable Wake Word or call a character. */
class CallReadinessActivity:Activity(){
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);refresh()}
 override fun onResume(){super.onResume();refresh()}
 private fun snapshot()=ReadinessSnapshot(
  checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED,
  Build.VERSION.SDK_INT<33||checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED,
  Build.VERSION.SDK_INT<23||Settings.canDrawOverlays(this),
  Build.VERSION.SDK_INT<34||(getSystemService(NOTIFICATION_SERVICE) as NotificationManager).canUseFullScreenIntent(),
  Build.VERSION.SDK_INT<23||(getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName),
  getSharedPreferences(WakeWordService.PREFS,MODE_PRIVATE).getBoolean(WakeWordService.PREF_SERVICE_WAKE_ENABLED,false)&&WakeWordService.state!=WakeWordService.STATE_OFF,
  WakeWordService.armedWakeNames.isNotEmpty())
 private fun refresh(){
  val s=snapshot();val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(26,28,26,24)}
  root.addView(TextView(this).apply{text="CALL READINESS";textSize=23f})
  root.addView(TextView(this).apply{text=if(s.allReady())"All checks passed" else "Some call paths may be limited";textSize=15f;setPadding(0,8,0,16)})
  val rows=listOf(Triple(ReadinessItem.MICROPHONE,"Microphone permission","Grant microphone"),Triple(ReadinessItem.NOTIFICATIONS,"Notification permission","Allow notifications"),Triple(ReadinessItem.OVERLAY,"Display over other apps","Allow overlay"),Triple(ReadinessItem.FULL_SCREEN_INTENT,"Full-screen intent","Allow full-screen alerts"),Triple(ReadinessItem.BATTERY,"Battery optimization exemption","Battery settings"),Triple(ReadinessItem.SERVICE,"Wake Word service running","Wake Word control"),Triple(ReadinessItem.MODELS,"Wake models armed","Wake Test"))
  rows.forEach{(item,label,_) -> val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
   row.addView(TextView(this@CallReadinessActivity).apply{text=(if(s.isReady(item))"🟢 " else "🔴 ")+label;textSize=15f},LinearLayout.LayoutParams(0,-2,1f))
   row.addView(Button(this@CallReadinessActivity).apply{text="Fix";setOnClickListener{fix(item)}});root.addView(row)}
  root.addView(TextView(this).apply{text="Samsung: Settings → Battery → Background usage limits → Never sleeping apps → add NexolaAI. Also set App info → Battery → Unrestricted. Wake Word stays OFF until you turn it ON.";textSize=13f;setPadding(0,18,0,12)})
  val debugEntries=getSharedPreferences("nexola_call_debug",MODE_PRIVATE).getString("entries","")?:""
  root.addView(TextView(this).apply{text="Local call debug (latest first)\\n"+debugEntries.lines().filter{it.isNotBlank()}.takeLast(8).asReversed().joinToString("\\n").ifBlank{"No fallback events recorded"};textSize=12f;setPadding(0,12,0,12)})
  root.addView(Button(this).apply{text="Refresh";setOnClickListener{refresh()}})
  root.addView(Button(this).apply{text="Close";setOnClickListener{finish()}});setContentView(root)
 }
 private fun fix(item:ReadinessItem){when(item){
  ReadinessItem.MICROPHONE->requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),901)
  ReadinessItem.NOTIFICATIONS->if(Build.VERSION.SDK_INT>=33)requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),902)else openAppSettings()
  ReadinessItem.OVERLAY->startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))
  ReadinessItem.FULL_SCREEN_INTENT->if(Build.VERSION.SDK_INT>=34)startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,Uri.parse("package:$packageName")))else openAppSettings()
  ReadinessItem.BATTERY->try{startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:$packageName")))}catch(_:Exception){startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))}
  ReadinessItem.SERVICE->startActivity(Intent(this,MainActivity::class.java))
  ReadinessItem.MODELS->startActivity(Intent(this,WakeTestActivity::class.java))
 }}
 private fun openAppSettings(){startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))}
}
