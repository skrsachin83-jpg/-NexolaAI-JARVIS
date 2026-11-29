
package ai.nexola

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    companion object {
        private const val REQUEST_SPEECH = 501
        private const val REQUEST_AUDIO = 700
    }

    private val api = "https://nexolaai.skrsachin83.workers.dev"
    private val origin = "https://nexolaai.web1337.net"

    private val prefs by lazy {
        getSharedPreferences("nexolaai", MODE_PRIVATE)
    }

    private lateinit var smartCore: SmartCore
    private lateinit var chat: LinearLayout
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var sendButton: Button

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var isSending = false

    private val greetings = listOf(
        "Welcome Sir! Nexula तैयार है आपके लिए।",
        "वेलकम सर! आपकी Nexula हाज़िर है।",
        "Welcome Sir, बताइए आज क्या करना है?",
        "जी सर! I'm listening.",
        "सर, आपके आदेश का इंतज़ार है।",
        "Welcome Sir! All systems ready हैं।",
        "नमस्ते सर! कैसे मदद कर सकती हूँ?",
        "सर, Nexula आपकी service में तैयार है।",
        "Good morning Sir! आज का mission क्या है?",
        "Yes Sir! आपकी assistant ready है।",
        "सर, बोलिए। मैं सुन रही हूँ।",
        "Hello Sir! Nexula at your service."
    )

    private val personalityStyles = listOf(
        "JARVIS-style: intelligent, professional and confident.",
        "Friendly: warm and natural conversation.",
        "Professional: clear, formal and respectful.",
        "Smart: analytical and intelligent.",
        "Calm: peaceful and composed.",
        "Tech Expert: technical and knowledgeable.",
        "Executive Assistant: organised and efficient.",
        "Conversational: natural human-like dialogue.",
        "Minimalist: short and direct replies.",
        "Strategic: think ahead and plan."
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        smartCore = SmartCore(this)
        tts = TextToSpeech(this, this)

        buildScreen()

        val greeting = getRandomGreeting()
        addMessage("NexolaAI", greeting)

        window.decorView.postDelayed({
            speakText(greeting)
        }, 1000)
    }

    private fun getRandomGreeting(): String {
        val last = prefs.getString("lastGreeting", "")
        val available = greetings.filter { it != last }
        val selected = (available.ifEmpty { greetings }).random()

        prefs.edit()
            .putString("lastGreeting", selected)
            .apply()

        return selected
    }

    private fun getPersonalityInstruction(): String {
        val last = prefs.getString("lastPersonality", "")
        val available = personalityStyles.filter { it != last }
        val selected = (available.ifEmpty { personalityStyles }).random()

        prefs.edit()
            .putString("lastPersonality", selected)
            .apply()

        return """
            You are Nexula, Sir's personal AI assistant.

            LANGUAGE:
            - Respond in the language used by the user.
            - Understand Hindi, English, Hinglish and other languages.
            - Use natural, easy-to-understand language.
            - Address the user respectfully as Sir.

            PERSONALITY:
            $selected

            RULES:
            - Your name is Nexula.
            - Be intelligent, helpful and conversational.
            - Maintain context using the conversation messages.
            - Keep simple answers short and explain complex topics clearly.
            - Never invent live information or claim an action succeeded if it did not.
            - If you do not know something, say so honestly.
            - Do not repeatedly introduce yourself.
        """.trimIndent()
    }

    // ---------------- USER INTERFACE ----------------

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 28, 22, 18)
            setBackgroundColor(0xFFF6F8FC.toInt())
        }

        val header = TextView(this).apply {
            text = "NEXULA"
            textSize = 25f
            setTextColor(0xFF172B4D.toInt())
            gravity = Gravity.CENTER
            setPadding(8, 12, 8, 4)
        }

        status = TextView(this).apply {
            text = "Personal AI Assistant"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(0xFF68758A.toInt())
            setPadding(4, 0, 4, 14)
        }

        val scroll = ScrollView(this)

        chat = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4, 8, 4, 8)
        }

        scroll.addView(chat)

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        input = EditText(this).apply {
            hint = "Message Nexula..."
            textSize = 16f
            setSingleLine(false)
            minLines = 1
            maxLines = 4
            setPadding(14, 10, 14, 10)

            background = GradientDrawable().apply {
                setColor(0xFFFFFFFF.toInt())
                cornerRadius = 28f
                setStroke(1, 0xFFD8E0EC.toInt())
            }
        }

        val mic = Button(this).apply {
            text = "🎙"
            contentDescription = "Speak to Nexula"
            setOnClickListener { startSpeech() }
        }

        sendButton = Button(this).apply {
            text = "Send"
            setOnClickListener {
                sendMessage(input.text.toString())
            }
        }

        bottom.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        bottom.addView(mic)
        bottom.addView(sendButton)

        root.addView(header)
        root.addView(status)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(bottom)

        setContentView(root)
    }

    private fun addMessage(who: String, message: String) {
        val bubble = TextView(this).apply {
            text = "$who\n$message"
            textSize = 16f
            setTextColor(0xFF172B4D.toInt())
            setPadding(16, 12, 16, 12)

            background = GradientDrawable().apply {
                setColor(
                    if (who == "You") 0xFFE7F0FF.toInt()
                    else 0xFFFFFFFF.toInt()
                )
                cornerRadius = 22f
            }
        }

        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.setMargins(0, 6, 0, 6)
        chat.addView(bubble, lp)
    }

    // ---------------- SPEECH RECOGNITION ----------------

    private fun startSpeech() {
        if (
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                REQUEST_AUDIO
            )
            return
        }

        try {
            val intent = Intent(
                RecognizerIntent.ACTION_RECOGNIZE_SPEECH
            ).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE,
                    Locale.getDefault().toLanguageTag()
                )
                putExtra(
                    RecognizerIntent.EXTRA_PROMPT,
                    "Speak to Nexula"
                )
            }

            startActivityForResult(intent, REQUEST_SPEECH)

        } catch (_: Exception) {
            status.text = "Speech recognition unavailable."
        }
    }

    @Deprecated("Deprecated by Android; retained for compatibility")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == REQUEST_SPEECH && resultCode == RESULT_OK) {
            val words = data?.getStringArrayListExtra(
                RecognizerIntent.EXTRA_RESULTS
            )

            if (!words.isNullOrEmpty()) {
                sendMessage(words[0])
            } else {
                status.text = "आवाज़ समझ नहीं आई। फिर कोशिश करें।"
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == REQUEST_AUDIO) {
            if (
                grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            ) {
                startSpeech()
            } else {
                status.text = "Microphone permission जरूरी है।"
            }
        }
    }

    // ---------------- APP LAUNCHER ----------------

    private fun launchApp(
        packages: List<String>,
        website: String? = null
    ): Boolean {
        for (packageName in packages) {
            try {
                val launchIntent =
                    packageManager.getLaunchIntentForPackage(packageName)

                if (launchIntent != null) {
                    startActivity(launchIntent)
                    return true
                }
            } catch (_: Exception) {
                // Try next package
            }
        }

        if (website != null) {
            return try {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(website))
                )
                true
            } catch (_: Exception) {
                false
            }
        }

        return false
    }

    private fun launchSystemIntent(intent: Intent): Boolean {
        return try {
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun performPhoneAction(command: String): String? {
        val cmd = command.lowercase(Locale.ROOT).trim()

        val openWords = listOf(
            "open", "kholo", "khol", "kholna", "khol do",
            "chalao", "chala do", "start", "launch", "show", "dikhao",
            "खोलो", "खोल", "खोल दो", "खोलना", "चालू करो", "चलाओ", "दिखाओ"
        )

        val wantsOpen = openWords.any { cmd.contains(it) }

        if (!wantsOpen) return null

        val appActions = listOf(
            Triple(listOf("youtube", "यूट्यूब"), listOf("com.google.android.youtube"), "https://www.youtube.com"),
            Triple(listOf("whatsapp", "व्हाट्सएप", "व्हाट्सऐप"), listOf("com.whatsapp", "com.whatsapp.w4b"), "https://web.whatsapp.com"),
            Triple(listOf("instagram", "इंस्टाग्राम"), listOf("com.instagram.android"), "https://www.instagram.com"),
            Triple(listOf("facebook", "फेसबुक"), listOf("com.facebook.katana"), "https://www.facebook.com"),
            Triple(listOf("telegram", "टेलीग्राम"), listOf("org.telegram.messenger"), "https://web.telegram.org"),
            Triple(listOf("chrome", "क्रोम"), listOf("com.android.chrome"), "https://www.google.com"),
            Triple(listOf("google", "गूगल"), listOf("com.google.android.googlequicksearchbox"), "https://www.google.com"),
            Triple(listOf("maps", "map", "मैप", "मैप्स"), listOf("com.google.android.apps.maps"), "https://maps.google.com"),
            Triple(listOf("gmail", "जीमेल"), listOf("com.google.android.gm"), "https://mail.google.com"),
            Triple(listOf("play store", "playstore", "प्ले स्टोर"), listOf("com.android.vending"), "https://play.google.com/store")
        )

        for ((names, packages, website) in appActions) {
            if (names.any { cmd.contains(it) }) {
                val name = names.first()

                return if (launchApp(packages, website)) {
                    "Sir, $name खोल दिया है।"
                } else {
                    "Sir, $name खोलने में समस्या हुई।"
                }
            }
        }

        return when {
            cmd.contains("camera") || cmd.contains("कैमरा") -> {
                if (launchSystemIntent(Intent(MediaStore.ACTION_IMAGE_CAPTURE)))
                    "Sir, Camera खोल दिया है।"
                else "Camera खोलने में समस्या हुई।"
            }

            cmd.contains("settings") || cmd.contains("setting") ||
                cmd.contains("सेटिंग") -> {
                if (launchSystemIntent(Intent(Settings.ACTION_SETTINGS)))
                    "Sir, Settings खोल दी हैं।"
                else "Settings खोलने में समस्या हुई।"
            }

            cmd.contains("gallery") || cmd.contains("photos") ||
                cmd.contains("गैलरी") || cmd.contains("फोटो") -> {
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    type = "image/*"
                }
                if (launchSystemIntent(intent))
                    "Sir, Gallery खोल दी है।"
                else "Gallery खोलने में समस्या हुई।"
            }

            cmd.contains("dialer") || cmd.contains("phone app") ||
                cmd.contains("फोन") || cmd.contains("डायलर") -> {
                if (launchSystemIntent(
                    Intent(Intent.ACTION_DIAL, Uri.parse("tel:"))
                )) "Sir, Phone Dialer खोल दिया है।"
                else "Phone Dialer खोलने में समस्या हुई।"
            }

            cmd.contains("messages") || cmd.contains("messaging") ||
                cmd.contains("मैसेज") || cmd.contains("संदेश") -> {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_APP_MESSAGING)
                }
                if (launchSystemIntent(intent))
                    "Sir, Messages खोल दिए हैं।"
                else "Messages ऐप उपलब्ध नहीं है।"
            }

            cmd.contains("calculator") || cmd.contains("कैलकुलेटर") -> {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_APP_CALCULATOR)
                }
                if (launchSystemIntent(intent))
                    "Sir, Calculator खोल दिया है।"
                else "Calculator ऐप उपलब्ध नहीं है।"
            }

            else -> null
        }
    }

    // ---------------- CHAT ----------------

    private fun sendMessage(raw: String) {
        val message = raw.trim()
        if (message.isEmpty() || isSending) return

        input.setText("")
        addMessage("You", message)

        // Local date/time questions do not need an API call.
        val localReply = smartCore.answerLocalTime(message)

        if (localReply != null) {
            smartCore.saveTurn(message, localReply)
            addMessage("NexolaAI", localReply)
            speakText(localReply)
            return
        }

        // Handle supported phone actions locally.
        val actionReply = performPhoneAction(message)

        if (actionReply != null) {
            smartCore.saveTurn(message, actionReply)
            addMessage("NexolaAI", actionReply)
            speakText(actionReply)
            return
        }

        isSending = true
        sendButton.isEnabled = false
        status.text = "Nexula सोच रही है..."

        thread {
            val answer = try {
                askWorker(message)
            } catch (e: Exception) {
                "Connection Error: ${e.message ?: "Unknown error"}"
            }

            runOnUiThread {
                isSending = false
                sendButton.isEnabled = true
                status.text = "Personal AI Assistant"

                if (
                    !answer.startsWith("Connection Error:") &&
                    !answer.startsWith("API Error:")
                ) {
                    smartCore.saveTurn(message, answer)
                }

                addMessage("NexolaAI", answer)

                if (
                    !answer.startsWith("Connection Error:") &&
                    !answer.startsWith("API Error:")
                ) {
                    speakText(answer)
                }
            }
        }
    }

    // ---------------- TEXT TO SPEECH ----------------

    private fun speakText(text: String) {
        if (!ttsReady || text.isBlank()) return

        val cleanText = smartCore.cleanForSpeech(text)
        if (cleanText.isBlank()) return

        val language = if (
            cleanText.any { it in '\u0900'..'\u097F' }
        ) {
            Locale("hi", "IN")
        } else {
            Locale.US
        }

        val result = tts?.setLanguage(language)

        if (
            result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            tts?.setLanguage(Locale.getDefault())
        }

        tts?.speak(
            cleanText,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "nexula_reply"
        )
    }

    // ---------------- CLOUDFLARE WORKER ----------------

    private fun askWorker(message: String): String {
        val userId = prefs.getString("userId", null)
            ?: (
                "user_" + UUID.randomUUID()
                    .toString()
                    .replace("-", "")
                    .take(16)
            ).also {
                prefs.edit().putString("userId", it).apply()
            }

        val conversationId =
            prefs.getString("conversationId", null)
                ?: UUID.randomUUID().toString().also {
                    prefs.edit()
                        .putString("conversationId", it)
                        .apply()
                }

        // Includes previous conversation turns and live device time.
        val messages = smartCore.buildMessages(
            getPersonalityInstruction(),
            message
        )

        val payload = JSONObject()
            .put("userId", userId)
            .put("conversationId", conversationId)
            .put("messages", messages)

        val conn = (
            URL("$api/chat").openConnection() as HttpURLConnection
        ).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 60000
            doOutput = true

            setRequestProperty("Origin", origin)
            setRequestProperty(
                "Content-Type",
                "application/json; charset=utf-8"
            )
        }

        try {
            conn.outputStream.use {
                it.write(payload.toString().toByteArray(Charsets.UTF_8))
            }

            val responseCode = conn.responseCode

            val stream = if (responseCode in 200..299) {
                conn.inputStream
            } else {
                conn.errorStream
            }

            val body = stream?.bufferedReader()?.use {
                it.readText()
            } ?: "Empty server response"

            val json = try {
                JSONObject(body)
            } catch (_: Exception) {
                return "API Error: Server ने valid JSON response नहीं दिया।"
            }

            if (responseCode !in 200..299) {
                return "API Error: ${
                    json.optString("error").ifBlank {
                        "HTTP $responseCode"
                    }
                }"
            }

            return json.optString("reply").ifBlank {
                json.optString("response").ifBlank {
                    "API Error: Empty AI reply"
                }
            }

        } finally {
            conn.disconnect()
        }
    }

    // ---------------- TTS INITIALIZATION ----------------

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale.getDefault())

            ttsReady =
                result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED

            tts?.setSpeechRate(1.0f)
            tts?.setPitch(1.0f)
        }
    }

    // ---------------- CLEANUP ----------------

    override fun onDestroy() {
        ttsReady = false
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }
}
