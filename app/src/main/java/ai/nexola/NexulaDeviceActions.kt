package ai.nexola

import android.app.Activity
import android.app.KeyguardManager
import android.app.AlertDialog
import android.Manifest
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import java.util.Locale

/** Safe Android command bridge. Calls and SMS require visible user confirmation. */
class NexulaDeviceActions(
    private val activity: Activity,
    private val appDiscovery: AppDiscovery,
    private val phoneControl: PhoneControl
) {
    private var pendingFlashlight: Boolean? = null
    private var flashlightOn = false
    fun handle(rawCommand: String, confirmed: Boolean = false): String? {
        val command = rawCommand.trim()
        val cmd = command.lowercase(Locale.ROOT)
        val keyguard = activity.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (keyguard.isKeyguardLocked) return "Sir, phone actions lock screen पर बंद हैं। पहले फोन unlock करें।"
        val needsConfirm = listOf("flashlight", "torch", "टॉर्च", "फ्लैशलाइट", "timer", "countdown", "टाइमर",
            "alarm", "अलार्म", "volume up", "volume down", "आवाज़ बढ़ा", "आवाज बढ़ा", "वॉल्यूम बढ़ा",
            "आवाज़ कम", "आवाज कम", "वॉल्यूम कम", "mute", "म्यूट", "आवाज़ बंद", "आवाज बंद",
            "unmute", "अनम्यूट", "आवाज़ चालू", "आवाज चालू").any { cmd.contains(it) } ||
            Regex("""^(?:open|launch|start|खोलो|खोल दो|चलाओ)\s+.+$""").containsMatchIn(cmd)
        if (needsConfirm && !confirmed) {
            AlertDialog.Builder(activity)
                .setTitle("Confirm phone action")
                .setMessage("Sir, क्या मैं यह phone action करूँ?\n\n" + command)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Confirm") { _, _ -> handle(command, confirmed = true) }
                .show()
            return "Sir, phone action से पहले आपकी पुष्टि माँगी है।"
        }
        if (listOf("flashlight", "torch", "टॉर्च", "फ्लैशलाइट").any { cmd.contains(it) }) {
            val enabled = !listOf("off", "बंद").any { cmd.contains(it) }
            if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                pendingFlashlight = enabled
                activity.requestPermissions(arrayOf(Manifest.permission.CAMERA), 703)
                return "Sir, flashlight चालू करने के लिए Camera permission माँगी है।"
            }
            return setFlashlight(enabled)
        }

        val number = Regex("""\+?[0-9][0-9\s-]{7,}[0-9]""")
            .find(cmd)?.value?.replace(Regex("""[\s-]"""), "")

        if (number != null && listOf("call", "dial", "phone", "कॉल", "फोन लगाओ", "मिलाओ").any { cmd.contains(it) }) {
            AlertDialog.Builder(activity)
                .setTitle("Confirm call")
                .setMessage("Sir, क्या मैं $number के लिए Phone Dialer खोल दूँ?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open dialer") { _, _ ->
                    if (!phoneControl.openDialer(number)) toast("Phone Dialer उपलब्ध नहीं है।")
                }.show()
            return "Sir, कॉल से पहले आपकी पुष्टि माँगी है।"
        }

        if (number != null && listOf("sms", "text message", "send message", "मैसेज", "संदेश").any { cmd.contains(it) }) {
            val body = Regex("""(?:message|text|मैसेज|संदेश)\s+(.+)$""")
                .find(command)?.groupValues?.getOrNull(1)
            AlertDialog.Builder(activity)
                .setTitle("Confirm SMS")
                .setMessage("Sir, क्या मैं $number के लिए SMS composer खोल दूँ? संदेश आप स्वयं जाँचकर भेजेंगे।")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open messages") { _, _ ->
                    try {
                        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number"))
                        if (!body.isNullOrBlank()) intent.putExtra("sms_body", body)
                        activity.startActivity(intent)
                    } catch (_: Exception) { toast("Messages app नहीं खुल पाई।") }
                }.show()
            return "Sir, SMS composer खोलने से पहले आपकी पुष्टि माँगी है। SMS अपने आप नहीं भेजा जाएगा।"
        }

        if (listOf("timer", "countdown", "टाइमर").any { cmd.contains(it) }) {
            val match = Regex("""(\d+)\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?|सेकंड|मिनट|घंटे?|घंटा)""")
                .find(cmd) ?: return "Sir, timer की अवधि बताइए, जैसे 5 minutes।"
            val amount = match.groupValues[1].toIntOrNull() ?: return "Timer की अवधि समझ नहीं आई।"
            val unit = match.groupValues[2]
            val seconds = when {
                unit.startsWith("hour") || unit.startsWith("hr") || unit.startsWith("घंट") -> amount * 3600
                unit.startsWith("min") || unit == "मिनट" -> amount * 60
                else -> amount
            }.coerceIn(1, 86400)
            return try {
                activity.startActivity(Intent(AlarmClock.ACTION_SET_TIMER)
                    .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, "Nexula timer")
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, false))
                "Sir, $amount $unit का timer सेट करने के लिए Clock app खोल दी है।"
            } catch (_: Exception) { "Sir, इस फोन में Clock timer उपलब्ध नहीं है।" }
        }

        if (listOf("alarm", "अलार्म").any { cmd.contains(it) }) {
            val match = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm)?""").find(cmd)
                ?: return "Sir, alarm का समय बताइए, जैसे 7:30 AM।"
            var hour = match.groupValues[1].toIntOrNull() ?: -1
            val minute = match.groupValues[2].ifBlank { "0" }.toIntOrNull() ?: 0
            when (match.groupValues[3]) {
                "pm" -> if (hour in 1..11) hour += 12
                "am" -> if (hour == 12) hour = 0
            }
            if (hour !in 0..23 || minute !in 0..59) return "Sir, alarm का समय सही नहीं है।"
            return try {
                activity.startActivity(Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, "Nexula alarm")
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, false))
                "Sir, " + hour + ":" + minute.toString().padStart(2, '0') + " alarm के लिए Clock app खोल दी है।"
            } catch (_: Exception) { "Sir, इस फोन में Alarm app उपलब्ध नहीं है।" }
        }

        if (listOf("battery", "battery level", "बैटरी", "चार्ज कितना").any { cmd.contains(it) }) {
            val status = activity.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = status?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (level < 0 || scale <= 0) return "Sir, battery status पढ़ा नहीं जा सका।"
            val percent = level * 100 / scale
            val plugged = (status?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            return "Sir, battery $percent% है। " + if (plugged) "फोन चार्ज हो रहा है।" else "फोन चार्ज नहीं हो रहा है।"
        }

        val audio = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (listOf("volume up", "आवाज़ बढ़ा", "आवाज बढ़ा", "वॉल्यूम बढ़ा").any { cmd.contains(it) }) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            return "Sir, media volume बढ़ा दिया है।"
        }
        if (listOf("volume down", "आवाज़ कम", "आवाज कम", "वॉल्यूम कम").any { cmd.contains(it) }) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            return "Sir, media volume कम कर दिया है।"
        }
        if (listOf("mute", "म्यूट", "आवाज़ बंद", "आवाज बंद").any { cmd.contains(it) }) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            return "Sir, media audio mute कर दिया है।"
        }
        if (listOf("unmute", "अनम्यूट", "आवाज़ चालू", "आवाज चालू").any { cmd.contains(it) }) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
            return "Sir, media audio unmute कर दिया है।"
        }

        val appName = Regex("""^(?:open|launch|start|खोलो|खोल दो|चलाओ)\s+(.+)$""")
            .find(cmd)?.groupValues?.getOrNull(1)?.trim()
        if (!appName.isNullOrBlank() && appDiscovery.launchApp(appName)) {
            return "Sir, $appName खोल दिया है।"
        }
        return null
    }

    fun onCameraPermissionResult(granted: Boolean) {
        val requested = pendingFlashlight
        pendingFlashlight = null
        if (requested == null) return
        if (granted) setFlashlight(requested)
        else toast("Flashlight के लिए Camera permission आवश्यक है।")
    }

    private fun setFlashlight(enabled: Boolean): String {
        return try {
            val manager = activity.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = manager.cameraIdList.firstOrNull { cameraId ->
                manager.getCameraCharacteristics(cameraId).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "Sir, इस फोन में flashlight hardware उपलब्ध नहीं है।"
            manager.setTorchMode(id, enabled)
            flashlightOn = enabled
            "Sir, flashlight " + if (enabled) "चालू कर दी है।" else "बंद कर दी है।"
        } catch (error: Exception) {
            "Sir, flashlight control नहीं हो पाया: " + (error.message ?: "Unknown error")
        }
    }

    private fun toast(message: String) {
        android.widget.Toast.makeText(activity, message, android.widget.Toast.LENGTH_SHORT).show()
    }
}
