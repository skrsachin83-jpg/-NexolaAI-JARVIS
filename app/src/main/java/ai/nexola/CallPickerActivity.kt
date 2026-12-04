package ai.nexola
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import ai.nexola.jarvis.Avatar
import ai.nexola.jarvis.CallSource
/** Explicit picker shared by Tile, notification and system-assistant entry points. */
class CallPickerActivity:Activity(){
 companion object{const val EXTRA_CALL_LAUNCH="ai.nexola.extra.EXPLICIT_CALL";const val EXTRA_CALL_SOURCE="ai.nexola.extra.CALL_SOURCE"}
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState)
  val source=runCatching{CallSource.valueOf(intent.getStringExtra(EXTRA_CALL_SOURCE)?:"TILE")}.getOrDefault(CallSource.TILE)
  val avatars=Avatar.values()
  AlertDialog.Builder(this).setTitle("Which character should answer?").setItems(avatars.map{it.displayName}.toTypedArray()){_,i->
   startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    .putExtra(EXTRA_CALL_LAUNCH,true).putExtra(WakeWordService.EXTRA_AVATAR_ID,avatars[i].name).putExtra(EXTRA_CALL_SOURCE,source.name));finish()
  }.setOnCancelListener{finish()}.show()
 }
}
