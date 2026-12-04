package ai.nexola
import android.content.Intent
import android.service.quicksettings.TileService
/** Tile tap only opens a picker; it never displays a character by itself. */
class CallCharacterTileService:TileService(){
 override fun onClick(){super.onClick();startActivityAndCollapse(Intent(this,CallPickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(CallPickerActivity.EXTRA_CALL_SOURCE,"TILE"))}
}
