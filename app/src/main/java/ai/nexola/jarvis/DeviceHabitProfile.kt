package ai.nexola.jarvis

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.os.Process
import java.util.concurrent.TimeUnit

/**
 * Opt-in, on-device usage profile for the Device avatar.
 * Only app labels/package names and foreground duration are considered.
 * No messages, calls, keystrokes, screen contents, contacts or browsing content are read.
 * The profile is never sent to the NexolaAI server.
 */
object DeviceHabitProfile {
    private data class AppUsage(val label: String, val packageName: String, val minutes: Long)

    private val categories = linkedMapOf(
        "काम और उत्पादकता" to listOf("docs", "drive", "sheets", "office", "word", "excel", "outlook", "teams", "zoom", "notion", "slack", "calendar"),
        "सीखना" to listOf("classroom", "duolingo", "khan", "udemy", "coursera", "learning", "study", "books", "kindle", "wikipedia"),
        "संचार" to listOf("whatsapp", "telegram", "messenger", "messages", "gmail", "discord", "signal"),
        "मनोरंजन" to listOf("youtube", "netflix", "prime video", "hotstar", "spotify", "instagram", "facebook", "tiktok", "mx player", "reels"),
        "शॉपिंग" to listOf("amazon", "flipkart", "meesho", "myntra", "shopping", "ajio")
    )

    fun hasAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (android.os.Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun accessSettingsIntent(): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun categoryFor(label: String, packageName: String): String {
        val value = (label + " " + packageName).lowercase()
        return categories.entries.firstOrNull { entry ->
            entry.value.any { keyword -> value.contains(keyword) }
        }?.key ?: "अन्य ऐप्स"
    }

    fun buildLocalSummary(context: Context): String {
        if (!hasAccess(context)) {
            return "Usage Access अभी OFF है। Android Settings में वैकल्पिक अनुमति देने पर Device Avatar फोन के app-usage समय का स्थानीय सारांश बना सकेगा।"
        }
        return try {
            val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val end = System.currentTimeMillis()
            val startTime = end - TimeUnit.DAYS.toMillis(7)
            val usage = manager.queryAndAggregateUsageStats(startTime, end).values
                .filter { it.packageName != context.packageName && it.totalTimeInForeground > 60_000L }
                .map { stat ->
                    val label = try {
                        val app = context.packageManager.getApplicationInfo(stat.packageName, 0)
                        context.packageManager.getApplicationLabel(app).toString()
                    } catch (_: Exception) {
                        stat.packageName.substringAfterLast('.')
                    }
                    AppUsage(label, stat.packageName, stat.totalTimeInForeground / 60_000L)
                }
                .sortedByDescending { it.minutes }

            if (usage.isEmpty()) {
                "पिछले 7 दिनों का पर्याप्त app-usage data उपलब्ध नहीं है। कुछ दिनों के उपयोग के बाद Device Avatar स्थानीय आदतों का सारांश बना सकेगा।"
            } else {
                val categoryTotals = usage.groupBy { categoryFor(it.label, it.packageName) }
                    .mapValues { (_, apps) -> apps.sumOf { it.minutes } }
                    .toList()
                    .sortedByDescending { it.second }
                val dominant = categoryTotals.firstOrNull()?.first ?: "सामान्य"
                val rows = usage.take(5).joinToString("\n") { "• ${it.label} — लगभग ${it.minutes} मिनट" }
                val pattern = categoryTotals.take(3).joinToString("\n") { (name, minutes) ->
                    "• $name — लगभग $minutes मिनट"
                }
                "पिछले 7 दिनों का स्थानीय Device Profile\n\nसबसे अधिक उपयोग हुए ऐप्स:\n$rows\n\nउपयोग की श्रेणियाँ:\n$pattern\n\nमुख्य उपयोग पैटर्न: $dominant\n\nयह प्रोफाइल केवल इसी फोन पर बनती है। कोई usage report NexolaAI server पर नहीं भेजी जाती। यह केवल ऐप का नाम और foreground समय देखती है—निजी संदेश, कॉल, टाइपिंग या स्क्रीन सामग्री नहीं।"
            }
        } catch (_: Exception) {
            "इस समय Android से app-usage summary पढ़ी नहीं जा सकी।"
        }
    }
}
