
package ai.nexola

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.*
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private val api = "https://nexolaai.skrsachin83.workers.dev"
    private val origin = "https://nexolaai.web1337.net"

    private val prefs by lazy {
        getSharedPreferences("nexolaai", MODE_PRIVATE)
    }

    private lateinit var chat: LinearLayout
    private lateinit var input: EditText
    private lateinit var status: TextView

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private val requestCodeSpeech = 501
    private val requestCodeAudio = 700

    // GREETINGS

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
        "Good evening Sir! बताइए क्या करना है?",
        "Yes Sir! आपकी assistant ready है।",
        "सर, बोलिए। मैं सुन रही हूँ।",
        "Welcome Sir! चलिए कुछ शानदार करते हैं।",
        "जी सर! आपका अगला command?",
        "सर, मैं आपकी मदद के लिए तैयार हूँ।",
        "Nexula online है Sir! How can I assist you?",
        "वेलकम सर! आज किस काम से शुरुआत करें?",
        "Sir, आपकी Nexula हाज़िर है।",
        "बिल्कुल सर! बताइए क्या करना है?",
        "सर, सब तैयार है। बस आपका आदेश चाहिए।",
        "Welcome Sir! Let's get started.",
        "जी सर! आपकी क्या सेवा कर सकती हूँ?",
        "सर, आपका काम शुरू करने के लिए ready हूँ।",
        "Hello Sir! Nexula at your service.",
        "सर, आज कुछ नया करते हैं!",
        "Welcome Sir! आपकी हर command के लिए तैयार हूँ।",
        "जी सर, बताइए आपका अगला mission क्या है?",
        "सर, Nexula सुन रही है। आदेश दीजिए।",
        "वेलकम सर! आपकी digital assistant तैयार है।",
        "Sir, I'm ready. बताइए क्या करना है?"
    )

    private val personalityStyles = listOf(
        "JARVIS-style: intelligent, professional and confident.",
        "Friendly: warm and natural conversation.",
        "Professional: clear, formal and respectful.",
        "Funny: light humour and witty replies.",
        "Caring: supportive and thoughtful.",
        "Confident: bold and decisive.",
        "Smart: analytical and intelligent.",
        "Energetic: enthusiastic and lively.",
        "Calm: peaceful and composed.",
        "Motivational: encouraging and positive.",
        "Witty: clever and sharp responses.",
        "Royal: elegant and respectful.",
        "Casual: relaxed everyday conversation.",
        "Tech Expert: technical and knowledgeable.",
        "Executive Assistant: organised and efficient.",
        "Protective: attentive and safety-conscious.",
        "Creative: imaginative and expressive.",
        "Teacher: explain things simply.",
        "Scientist: logical and evidence-based.",
        "Explorer: curious and adventurous.",
        "Minimalist: short and direct replies.",
        "Storyteller: expressive and engaging.",
        "Cheerful: happy and positive.",
        "Serious: focused and precise.",
        "Charming: pleasant and conversational.",
        "Supportive: patient and understanding.",
        "Strategic: think ahead and plan.",
        "Conversational: natural human-like dialogue.",
        "Command Mode: crisp mission-style responses.",
        "Empathetic: understand the user's feelings.",
        "Premium AI: sophisticated and polished.",
        "Playful: friendly and slightly humorous."
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        tts = TextToSpeech(this, this)
        buildScreen()

        val greeting = getRandomGreeting()

        addMessage("NexolaAI", greeting)

        window.decorView.postDelayed({
            speakText(greeting)
        }, 1000)
    }

    // RANDOM GREETING - NO IMMEDIATE REPETITION

    private fun getRandomGreeting(): String {
        val last = prefs.getString("lastGreeting", "")

        val available = greetings.filter {
            it != last
        }

        val selected = available.random()

        prefs.edit()
            .putString("lastGreeting", selected)
            .apply()

        return selected
    }

    // RANDOM PERSONALITY - NO IMMEDIATE STYLE REPETITION

    private fun getPersonalityInstruction(): String {
        val last = prefs.getString("lastPersonality", "")

        val available = personalityStyles.filter {
            it != last
        }

        val selected = available.random()

        prefs.edit()
            .putString("lastPersonality", selected)
            .apply()

        return """
You are Nexula, Sir's personal AI assistant.

LANGUAGE RULES:
- Speak primarily in natural Hinglish.
- Mix Hindi and English naturally.
- Use Roman Hindi and Devanagari naturally.
- Do not force pure English or pure Hindi.
- Always address the user respectfully as Sir.
- Keep the conversation natural and easy to understand.

CURRENT SPEAKING STYLE:
$selected

PERSONALITY RULES:
- Use the current style naturally.
- Do not announce the name of your style.
- Avoid repetitive phrases and repetitive greetings.
- Be intelligent, warm, confident and conversational.
- Adapt your tone to the user's situation.
- Do not use jokes during serious or sensitive situations.
- Do not become rude, overdramatic or disrespectful.

ASSISTANT RULES:
- Your name is Nexula.
- Give accurate and useful answers.
- Keep simple answers short.
- Explain complicated topics clearly.
- Never claim an action was completed unless it actually happened.
- If you do not know something, say so honestly.
- Maintain conversational context when available.
"""
    }

    // USER INTERFACE

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 28, 22, 18)
            setBackgroundColor(0xFFF6F8FC.toInt())
        }

        val header = TextView(this).apply {
            text = "NEXOLA AI"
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
            hint = "Message NexolaAI..."
            textSize = 16f
            setSingleLine(false)
            minLines = 1
            maxLines = 4
            setPadding(14, 10, 14, 10)

            background =
                android.graphics.drawable.GradientDrawable().apply {
                    setColor(0xFFFFFFFF.toInt())
                    cornerRadius = 28f
                    setStroke(1, 0xFFD8E0EC.toInt())
                }
        }

        val send = Button(this).apply {
            text = "Send"
            setOnClickListener {
                sendMessage(input.text.toString())
            }
        }

        val mic = Button(this).apply {
            text = "🎙"
            contentDescription = "Speak"
            setOnClickListener {
                startSpeech()
            }
        }

        bottom.addView(
            input,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        bottom.addView(mic)
        bottom.addView(send)

        root.addView(header)
        root.addView(status)

        root.addView(
            scroll,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        root.addView(bottom)

        setContentView(root)
    }

    private fun addMessage(who: String, message: String) {
        val bubble = TextView(this).apply {
            text = "$who\n$message"
            textSize = 16f
            setTextColor(0xFF172B4D.toInt())
            setPadding(16, 12, 16, 12)

            val bg =
                android.graphics.drawable.GradientDrawable()

            bg.setColor(
                if (who == "You") 0xFFE7F0FF.toInt()
                else 0xFFFFFFFF.toInt()
            )

            bg.cornerRadius = 22f
            background = bg
        }

        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.setMargins(0, 6, 0, 6)

        chat.addView(bubble, lp)
    }

    // VOICE RECOGNITION

    private fun startSpeech() {
        if (
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                requestCodeAudio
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
                    Locale.getDefault()
                )

                putExtra(
                    RecognizerIntent.EXTRA_PROMPT,
                    "Speak to Nexula"
                )
            }

            startActivityForResult(
                intent,
                requestCodeSpeech
            )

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
        super.onActivityResult(
            requestCode,
            resultCode,
            data
        )

        if (
            requestCode == requestCodeSpeech &&
            resultCode == RESULT_OK
        ) {
            val words =
                data?.getStringArrayListExtra(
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

        if (requestCode == requestCodeAudio) {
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

    // APP LAUNCHER

    private fun launchApp(
        packages: List<String>,
        website: String? = null
    ): Boolean {
        for (packageName in packages) {
            try {
                val launchIntent =
                    packageManager.getLaunchIntentForPackage(
                        packageName
                    )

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
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse(website)
                    )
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

    // PHONE ACTION RECOGNITION

    private fun performPhoneAction(command: String): String? {
        val cmd = command
            .lowercase(Locale.ROOT)
            .trim()

        val openWords = listOf(
            "open", "kholo", "khol", "kholna",
            "khol do", "chalao", "chala do",
            "start", "launch", "show", "dikhao",
            "खोलो", "खोल", "खोल दो", "खोलना",
            "चालू करो", "चलाओ", "दिखाओ"
        )

        val wantsOpen = openWords.any {
            cmd.contains(it)
        }

        val youtube =
            cmd.contains("youtube.com") ||
            cmd.contains("youtu.be") ||
            (
                (cmd.contains("youtube") ||
                 cmd.contains("यूट्यूब")) && wantsOpen
            )

        val whatsapp =
            (cmd.contains("whatsapp") ||
             cmd.contains("व्हाट्सएप") ||
             cmd.contains("व्हाट्सऐप")) && wantsOpen

        val instagram =
            (cmd.contains("instagram") ||
             cmd.contains("इंस्टाग्राम")) && wantsOpen

        val facebook =
            (cmd.contains("facebook") ||
             cmd.contains("फेसबुक")) && wantsOpen

        val telegram =
            (cmd.contains("telegram") ||
             cmd.contains("टेलीग्राम")) && wantsOpen

        val chrome =
            (cmd.contains("chrome") ||
             cmd.contains("क्रोम")) && wantsOpen

        val google =
            (cmd.contains("google") ||
             cmd.contains("गूगल")) && wantsOpen

        val maps =
            (cmd.contains("maps") ||
             cmd.contains("map") ||
             cmd.contains("मैप") ||
             cmd.contains("मैप्स")) && wantsOpen

        val gmail =
            (cmd.contains("gmail") ||
             cmd.contains("जीमेल")) && wantsOpen

        val playStore =
            (cmd.contains("play store") ||
             cmd.contains("playstore") ||
             cmd.contains("प्ले स्टोर")) && wantsOpen

        val camera =
            (cmd.contains("camera") ||
             cmd.contains("कैमरा")) && wantsOpen

        val settings =
            (cmd.contains("settings") ||
             cmd.contains("setting") ||
             cmd.contains("सेटिंग") ||
             cmd.contains("सेटिंग्स")) && wantsOpen

        val gallery =
            (cmd.contains("gallery") ||
             cmd.contains("photos") ||
             cmd.contains("गैलरी") ||
             cmd.contains("फोटो")) && wantsOpen

        val dialer =
            (cmd.contains("dialer") ||
             cmd.contains("phone app") ||
             cmd.contains("फोन") ||
             cmd.contains("डायलर")) && wantsOpen

        val messages =
            (cmd.contains("messages") ||
             cmd.contains("messaging") ||
             cmd.contains("मैसेज") ||
             cmd.contains("संदेश")) && wantsOpen

        val calculator =
            (cmd.contains("calculator") ||
             cmd.contains("कैलकुलेटर")) && wantsOpen

        return try {
            when {
                youtube -> {
                    if (launchApp(
                        listOf("com.google.android.youtube"),
                        "https://www.youtube.com"
                    )) "Sir, YouTube खोल दिया है।"
                    else "YouTube खोलने में समस्या हुई।"
                }

                whatsapp -> {
                    if (launchApp(
                        listOf("com.whatsapp", "com.whatsapp.w4b"),
                        "https://web.whatsapp.com"
                    )) "Sir, WhatsApp खोल दिया है।"
                    else "WhatsApp खोलने में समस्या हुई।"
                }

                instagram -> {
                    if (launchApp(
                        listOf("com.instagram.android"),
                        "https://www.instagram.com"
                    )) "Sir, Instagram खोल दिया है।"
                    else "Instagram खोलने में समस्या हुई।"
                }

                facebook -> {
                    if (launchApp(
                        listOf("com.facebook.katana"),
                        "https://www.facebook.com"
                    )) "Sir, Facebook खोल दिया है।"
                    else "Facebook खोलने में समस्या हुई।"
                }

                telegram -> {
                    if (launchApp(
                        listOf("org.telegram.messenger"),
                        "https://web.telegram.org"
                    )) "Sir, Telegram खोल दिया है।"
                    else "Telegram खोलने में समस्या हुई।"
                }

                chrome -> {
                    if (launchApp(
                        listOf("com.android.chrome"),
                        "https://www.google.com"
                    )) "Sir, Chrome खोल दिया है।"
                    else "Chrome खोलने में समस्या हुई।"
                }

                google -> {
                    if (launchApp(
                        listOf("com.google.android.googlequicksearchbox"),
                        "https://www.google.com"
                    )) "Sir, Google खोल दिया है।"
                    else "Google खोलने में समस्या हुई।"
                }

                maps -> {
                    if (launchApp(
                        listOf("com.google.android.apps.maps"),
                        "https://maps.google.com"
                    )) "Sir, Google Maps खोल दिया है।"
                    else "Maps खोलने में समस्या हुई।"
                }

                gmail -> {
                    if (launchApp(
                        listOf("com.google.android.gm"),
                        "https://mail.google.com"
                    )) "Sir, Gmail खोल दिया है।"
                    else "Gmail खोलने में समस्या हुई।"
                }

                playStore -> {
                    if (launchApp(
                        listOf("com.android.vending"),
                        "https://play.google.com/store"
                    )) "Sir, Play Store खोल दिया है।"
                    else "Play Store खोलने में समस्या हुई।"
                }

                camera -> {
                    if (launchSystemIntent(
                        Intent(
                            android.provider.MediaStore.ACTION_IMAGE_CAPTURE
                        )
                    )) "Sir, Camera खोल दिया है।"
                    else "Camera खोलने में समस्या हुई।"
                }

                settings -> {
                    if (launchSystemIntent(
                        Intent(
                            android.provider.Settings.ACTION_SETTINGS
                        )
                    )) "Sir, Settings खोल दी हैं।"
                    else "Settings खोलने में समस्या हुई।"
                }

                gallery -> {
                    val intent = Intent(
                        Intent.ACTION_GET_CONTENT
                    ).apply {
                        type = "image/*"
                    }

                    if (launchSystemIntent(intent))
                        "Sir, Gallery खोल दी है।"
                    else "Gallery खोलने में समस्या हुई।"
                }

                dialer -> {
                    if (launchSystemIntent(
                        Intent(
                            Intent.ACTION_DIAL,
                            Uri.parse("tel:")
                        )
                    )) "Sir, Phone Dialer खोल दिया है।"
                    else "Phone Dialer खोलने में समस्या हुई।"
                }

                messages -> {
                    val intent = Intent(
                        Intent.ACTION_MAIN
                    ).apply {
                        addCategory(Intent.CATEGORY_APP_MESSAGING)
                    }

                    if (launchSystemIntent(intent))
                        "Sir, Messages खोल दिए हैं।"
                    else "Messages ऐप उपलब्ध नहीं है।"
                }

                calculator -> {
                    val intent = Intent(
                        Intent.ACTION_MAIN
                    ).apply {
                        addCategory(Intent.CATEGORY_APP_CALCULATOR)
                    }

                    if (launchSystemIntent(intent))
                        "Sir, Calculator खोल दिया है।"
                    else "Calculator ऐप उपलब्ध नहीं है।"
                }

                else -> null
            }
        } catch (e: Exception) {
            "Sir, यह काम नहीं हो पाया: ${
                e.message ?: "फिर कोशिश करें।"
            }"
        }
    }

    // SEND MESSAGE

    private fun sendMessage(raw: String) {
        val message = raw.trim()

        if (message.isEmpty()) return

        input.setText("")
        addMessage("You", message)

        val actionReply = performPhoneAction(message)

        if (actionReply != null) {
            addMessage("NexolaAI", actionReply)
            status.text = "Personal AI Assistant"
            speakText(actionReply)
            return
        }

        status.text = "Nexula सोच रही है..."

        thread {
            val answer = try {
                askWorker(message)
            } catch (e: Exception) {
                "Connection Error: ${
                    e.message ?: "Unknown error"
                }"
            }

            runOnUiThread {
                addMessage("NexolaAI", answer)
                status.text = "Personal AI Assistant"

                if (
                    !answer.startsWith("Connection Error:") &&
                    !answer.startsWith("API Error:")
                ) {
                    speakText(answer)
                }
            }
        }
    }

    // TEXT TO SPEECH

    private fun speakText(text: String) {
        if (!ttsReady || text.isBlank()) return

        val language = if (
            text.any { it in '\u0900'..'\u097F' }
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
            text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "nexula_reply"
        )
    }

    // CLOUDFLARE AI CONNECTION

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

        val history = JSONArray()

        history.put(
            JSONObject()
                .put("role", "system")
                .put("content", getPersonalityInstruction())
        )

        history.put(
            JSONObject()
                .put("role", "user")
                .put("content", message)
        )

        val payload = JSONObject()
            .put("userId", userId)
            .put("conversationId", conversationId)
            .put("messages", history)

        val conn = (
            URL("$api/chat").openConnection()
                as HttpURLConnection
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
                it.write(
                    payload.toString()
                        .toByteArray(Charsets.UTF_8)
                )
            }

            val responseCode = conn.responseCode

            val stream =
                if (responseCode in 200..299) {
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

    // TTS INITIALIZATION

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) {
            ttsReady = true
            tts?.setSpeechRate(1.0f)
            tts?.setPitch(1.0f)
            tts?.language = Locale.getDefault()
        }
    }

    // CLEANUP

    override fun onDestroy() {
        ttsReady = false
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
