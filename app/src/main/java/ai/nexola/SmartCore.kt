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
    private val memoryKey = "saved_user_memories"
    private val maxHistory = 30

    /** Return locally saved chat turns in display order. */
    fun getHistory(): List<Pair<String, String>> {
        val history = readHistory()
        return (0 until history.length()).mapNotNull { index ->
            try {
                val item = history.getJSONObject(index)
                val role = item.optString("role")
                val content = item.optString("content")
                if (content.isBlank()) null else Pair(role, content)
            } catch (_: Exception) {
                null
            }
        }
    }

    /** Save a fact only when the user explicitly asks Nexula to remember it. */
    fun captureMemoryCommand(query: String): String? {
        val prefixes = listOf(
            "please remember that", "remember that", "remember this",
            "please remember", "remember:",
            "याद रखना कि", "याद रखना", "याद रखो कि", "याद रखो",
            "इसे याद रखना", "इसे याद रखो"
        )
        val lower = query.trim().lowercase(Locale.ROOT)
        val prefix = prefixes.firstOrNull { lower.startsWith(it.lowercase(Locale.ROOT)) }
            ?: return null
        val fact = query.trim().drop(prefix.length).trim().trimStart(':', '-', ' ')
        if (fact.isBlank()) return "Sir, क्या याद रखना है? कृपया बात भी बताइए।"

        val memories = readMemories()
        memories.put(fact)
        val trimmed = JSONArray()
        val start = (memories.length() - 50).coerceAtLeast(0)
        for (i in start until memories.length()) trimmed.put(memories.get(i))
        prefs.edit().putString(memoryKey, trimmed.toString()).apply()
        return "Sir, मैंने यह बात Nexula की इस डिवाइस वाली memory में सेव कर ली है: $fact"
    }

    fun answerMemoryQuestion(query: String): String? {
        val q = query.lowercase(Locale.ROOT)
        val asks = listOf(
            "what do you remember", "what have you remembered",
            "show my memories", "my memory", "meri memory dikhao", "memory dikhao", "मेरी मेमोरी दिखाओ", "मेरी मेमोरी", "मेरी यादें",
            "तुम्हें क्या याद है", "तुम्हे क्या याद है",
            "क्या याद रखा है", "मेरे बारे में क्या याद है"
        ).any { q.contains(it) }
        if (!asks) return null
        val memories = getMemories()
        if (memories.isEmpty()) return "Sir, अभी Nexula की local memory में कोई saved fact नहीं है।"
        return "Sir, आपने मुझसे ये बातें याद रखने को कहा था:\n" +
            memories.mapIndexed { index, value -> "${index + 1}. $value" }.joinToString("\n")
    }

    /** Delete exactly one locally stored fact selected by a spoken match. */
    fun forgetMemoryCommand(query: String): String? {
        val prefixes = listOf(
            "please forget", "forget that", "forget", "bhool jao", "bhul jao",
            "भूल जाओ", "भुल जाओ", "याद मत रखना", "इसे भूल जाओ"
        )
        val raw = query.trim()
        val lower = raw.lowercase(Locale.ROOT)
        val prefix = prefixes.firstOrNull { lower.startsWith(it.lowercase(Locale.ROOT)) }
            ?: return null
        val target = raw.drop(prefix.length).trim().trimStart(':', '-', ' ')
        if (target.isBlank()) return "Sir, कौन-सी saved memory भूलनी है? उसके बारे में थोड़ा स्पष्ट बताइए।"

        fun key(value: String): String = value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        val wanted = key(target)
        val memories = readMemories()
        val all = (0 until memories.length()).mapNotNull { index ->
            runCatching { memories.getString(index) }.getOrNull()?.let { index to it }
        }
        val matches = all.filter { (_, fact) ->
            val saved = key(fact)
            saved == wanted || saved.contains(wanted) || wanted.contains(saved)
        }
        if (matches.isEmpty()) return "Sir, local memory में “$target” से मिलती कोई saved बात नहीं मिली।"
        if (matches.size > 1) {
            return "Sir, एक से अधिक बातें मिल रही हैं। कृपया इनमें से किसे भूलना है, साफ बताइए:\n" +
                matches.mapIndexed { index, item -> "\${index + 1}. \${item.second}" }.joinToString("\n")
        }
        val match = matches.single()
        val updated = JSONArray()
        all.filterNot { it.first == match.first }.forEach { updated.put(it.second) }
        prefs.edit().putString(memoryKey, updated.toString()).apply()
        return "ठीक है Sir, मैंने इस डिवाइस की Nexula memory से यह saved fact हटा दिया है: \${match.second}"
    }

    fun getMemories(): List<String> {
        val values = readMemories()
        return (0 until values.length()).mapNotNull {
            try { values.getString(it) } catch (_: Exception) { null }
        }
    }

    fun clearMemories() {
        prefs.edit().remove(memoryKey).apply()
    }

    private fun readMemories(): JSONArray {
        return try {
            JSONArray(prefs.getString(memoryKey, "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
    }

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

            SAVED USER MEMORY (local device facts explicitly saved by the user):
            ${getMemories().takeLast(30).joinToString("\n")}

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