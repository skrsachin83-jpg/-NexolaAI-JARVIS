package ai.nexola.jarvis

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.app.AppOpsManager.MODE_ALLOWED
import android.os.Process
import java.util.concurrent.TimeUnit

/**
 * Opt-in, on-device app-usage summary for the Device avatar.
 * No messages, calls, keystrokes, screen contents or contact data are collected.
 */
object DeviceHabitProfile {
    fun hasAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (android.os.Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == MODE_ALLOWED
    }

    fun accessSettingsIntent(): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun buildLocalSummary(context: Context): String {
        if (!hasAccess(context)) return "Usage Access अभी OFF है। Android Settings में इसे अनुमति देने के बाद Device Avatar स्थानीय app-usage summary बना सकेगा।"
        return try {
            val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val end = System.currentTimeMillis()
            val startTime = end - TimeUnit.DAYS.toMillis(7)
            val usage = manager.queryAndAggregateUsageStats(startTime, end)
                .values
                .filter { it.packageName != context.packageName && it.totalTimeInForeground > 60_000L }
                .sortedByDescending { it.totalTimeInForeground }
                .take(5)
            if (usage.isEmpty()) {
                "पिछले 7 दिनों का पर्याप्त app-usage data उपलब्ध नहीं है।"
            } else {
                val rows = usage.mapNotNull { stat ->
                    val label = try {
                        val app = context.packageManager.getApplicationInfo(stat.packageName, 0)
                        context.packageManager.getApplicationLabel(app).toString()
                    } catch (_: Exception) { null }
                    label?.let { "• $it — लगभग ${stat.totalTimeInForeground / 60_000L} मिनट" }
                }
                "फोन पर सबसे ज़्यादा इस्तेमाल हुए ऐप्स (लगभग समय):\\n\\n" +
                    rows.joinToString("\\n") +
                    "\\n\\nयह सारांश केवल इसी फोन पर तैयार होता है और NexolaAI server पर नहीं भेजा जाता। यह केवल ऐप-उपयोग का समय है, आपके निजी संदेश या कॉल नहीं।"
            }
        } catch (_: Exception) {
            "इस समय Android से app-usage summary पढ़ी नहीं जा सकी।"
        }
    }
}
