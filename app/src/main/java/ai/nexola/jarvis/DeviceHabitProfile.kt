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

    fun buildLocalPrompt(context: Context): String {
        if (!hasAccess(context)) {
            return "Device usage adaptation is not enabled. Do not infer device habits; ask the user to enable Usage Access in Android settings if they want this feature."
        }
        return try {
            val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val end = System.currentTimeMillis()
            val start = end - TimeUnit.DAYS.toMillis(7)
            val usage = manager.queryAndAggregateUsageStats(start, end)
                .values
                .filter { it.totalTimeInForeground > 60_000L }
                .sortedByDescending { it.totalTimeInForeground }
                .take(5)
            if (usage.isEmpty()) {
                "The opt-in seven-day app usage summary is empty. Do not invent habits."
            } else {
                val summary = usage.mapNotNull { stat ->
                    val label = try {
                        val app = context.packageManager.getApplicationInfo(stat.packageName, 0)
                        context.packageManager.getApplicationLabel(app).toString()
                    } catch (_: Exception) { null }
                    label?.let { "$it: ${stat.totalTimeInForeground / 60_000L} minutes" }
                }
                "User-approved local device usage summary for the last 7 days (top apps only): " +
                    summary.joinToString("; ") +
                    ". Use this only to tailor practical suggestions. These figures are approximate, do not assume intent or personality from them, and never send or store this summary remotely."
            }
        } catch (_: Exception) {
            "Device usage summary is currently unavailable. Do not guess."
        }
    }
}
