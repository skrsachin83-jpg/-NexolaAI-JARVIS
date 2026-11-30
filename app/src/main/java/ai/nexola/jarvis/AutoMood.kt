package ai.nexola.jarvis

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.util.Calendar
import java.util.Locale

/** Picks the mood automatically from battery, time of day and the AI reply. No buttons. */
object AutoMood {

    private val tag = Regex("^\\s*\\[mood:\\s*(\\w+)\\s*]\\s*", RegexOption.IGNORE_CASE)

    fun isNight(): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return h >= 23 || h < 5
    }

    fun batteryLow(ctx: Context): Boolean {
        val i: Intent? = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        if (level < 0 || scale <= 0 || charging) return false
        return level * 100 / scale < 15
    }

    /** Mood when nothing else is going on. */
    fun baseMood(ctx: Context): OrbMood = when {
        batteryLow(ctx) -> OrbMood.ALERT
        isNight() -> OrbMood.NIGHT
        else -> OrbMood.CALM
    }

    /** Splits "[mood:happy] text" into the mood and the clean text to speak. */
    fun parse(ctx: Context, reply: String): Pair<OrbMood, String> {
        val m = tag.find(reply)
        val clean = reply.replace(tag, "").trim()
        val fromTag: OrbMood? = when (m?.groupValues?.get(1)?.lowercase(Locale.ROOT)) {
            "calm" -> OrbMood.CALM
            "happy" -> OrbMood.HAPPY
            "serious" -> OrbMood.SERIOUS
            "witty" -> OrbMood.WITTY
            "alert" -> OrbMood.ALERT
            else -> null
        }
        val base = baseMood(ctx)
        val mood = when {
            base == OrbMood.ALERT -> OrbMood.ALERT
            fromTag != null && !(fromTag == OrbMood.CALM && base == OrbMood.NIGHT) -> fromTag
            base == OrbMood.NIGHT -> OrbMood.NIGHT
            else -> guess(clean)
        }
        return Pair(mood, clean)
    }

    private fun guess(text: String): OrbMood {
        val t = text.lowercase(Locale.ROOT)
        return when {
            listOf("हो गया", "done", "सफल", "बधाई").any { t.contains(it) } -> OrbMood.HAPPY
            listOf("गलती", "error", "नहीं हो सका", "समस्या", "failed").any { t.contains(it) } -> OrbMood.SERIOUS
            listOf("हा हा", "haha", "मज़ाक", "मजाक").any { t.contains(it) } -> OrbMood.WITTY
            else -> OrbMood.CALM
        }
    }
}
