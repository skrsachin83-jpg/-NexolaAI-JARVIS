package ai.nexola

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class SmartCore(context: Context) {

    private val prefs = context.getSharedPreferences(
        "nexolaai",
        Context.MODE_PRIVATE
    )

    private val historyKey = "smart_chat_history"
    private val maxHistory = 30

    // Device का वास्तविक स्थानीय समय और तारीख
    fun getLiveDateTime(): String {
        val now = Date()
        val zone = TimeZone.getDefault()

        val date = SimpleDateFormat(
            "EEEE, dd MMMM yyyy",
            Locale.getDefault()
        ).format(now)

        val time = SimpleDateFormat(
            "hh:mm:ss a",
            Locale.getDefault()
        ).format(now)

        return """
            Current date: $date
            Current time: $time
            Time zone: ${zone.id}
        """.trimIndent()
    }

    // समय/तारीख वाले सवालों का बिना API जवाब
    fun answerLocalTime(query: String): String? {
        val q = query.lowercase(Locale.ROOT)

        val timeWords = listOf(
            "time", "समय", "कितने बजे", "बज रहे",
            "अभी टाइम", "current time", "what time"
        )

        val dateWords = listOf(
            "date", "तारीख", "आज कौन सा दिन",
            "आज की डेट", "आज की तारीख",
            "today's date", "what day"
        )

        val asksTime = timeWords.any { q.contains(it) }
        val asksDate = dateWords.any { q.contains(it) }

        if (!asksTime && !asksDate) return null

        val now = Date()

        val date = SimpleDateFormat(
            "EEEE, dd MMMM yyyy",
            Locale.getDefault()
        ).format(now)

        val time = SimpleDateFormat(
            "hh:mm a",
            Locale.getDefault()
        ).format(now)

        return when {
            asksTime && asksDate ->
                "Sir, अभी $time हैं और आज $date है।"

            asksTime ->
                "Sir, अभी $time हो रहे हैं।"

            else ->
                "Sir, आज $date है।"
        }
    }

    // पिछली बातचीत सुरक्षित रखना
    private fun readHistory(): JSONArray {
        return try {
            JSONArray(prefs.getString(historyKey, "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
    }

    fun saveTurn(userMessage: String, assistantReply: String) {
        val history = readHistory()

        history.put(
            JSONObject()
                .put("role", "user")
                .put("content", userMessage)
        )

        history.put(
            JSONObject()
                .put("role", "assistant")
                .put("content", assistantReply)
        )

        val trimmed = JSONArray()
        val start = (history.length() - maxHistory * 2).coerceAtLeast(0)

        for (i in start until history.length()) {
            trimmed.put(history.getJSONObject(i))
        }

        prefs.edit()
            .putString(historyKey, trimmed.toString())
            .apply()
    }

    // Worker को पुरानी बातचीत सहित messages भेजना
    fun buildMessages(
        systemPrompt: String,
        currentMessage: String
    ): JSONArray {
        val messages = JSONArray()

        val enhancedPrompt = """
            $systemPrompt

            LIVE DEVICE INFORMATION:
            ${getLiveDateTime()}

            RULES:
            - Answer in the user's language.
            - Remember the conversation context provided in messages.
            - Never invent live information.
            - Be concise, intelligent and helpful.
            - Address the user respectfully as Sir.
        """.trimIndent()

        messages.put(
            JSONObject()
                .put("role", "system")
                .put("content", enhancedPrompt)
        )

        val history = readHistory()
        val start = (history.length() - 20).coerceAtLeast(0)

        for (i in start until history.length()) {
            messages.put(history.getJSONObject(i))
        }

        messages.put(
            JSONObject()
                .put("role", "user")
                .put("content", currentMessage)
        )

        return messages
    }

    // Chat history साफ करना
    fun clearHistory() {
        prefs.edit().remove(historyKey).apply()
    }

    // बोलने से पहले Markdown और symbols हटाना
    fun cleanForSpeech(input: String): String {
        var text = input

        text = text.replace(Regex("```[\\s\\S]*?```"), " ")
        text = text.replace(Regex("`([^`]*)`"), "$1")
        text = text.replace(Regex("\\*\\*(.*?)\\*\\*"), "$1")
        text = text.replace(Regex("__(.*?)__"), "$1")
        text = text.replace(Regex("\\*(.*?)\\*"), "$1")
        text = text.replace(Regex("_(.*?)_"), "$1")
        text = text.replace(Regex("^\\s{0,3}#{1,6}\\s*", RegexOption.MULTILINE), "")
        text = text.replace(Regex("^\\s*[-*+]\\s+", RegexOption.MULTILINE), "")
        text = text.replace(Regex("^\\s*\\d+\\.\\s+", RegexOption.MULTILINE), "")
        text = text.replace(Regex("\\[(.*?)\\]\\(.*?\\)"), "$1")
        text = text.replace(Regex("https?://\\S+"), " ")
        text = text.replace(Regex("[*_#>`|]"), " ")
        text = text.replace(Regex("\\s+"), " ")

        return text.trim()
    }
}