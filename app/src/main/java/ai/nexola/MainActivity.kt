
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        tts = TextToSpeech(this, this)
        buildScreen()

        val greeting = "Hello Sir, I am NexolaAI. How can I help you?"
        addMessage("NexolaAI", greeting)

        window.decorView.postDelayed({
            speakText(greeting)
        }, 1000)
    }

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

            background = android.graphics.drawable.GradientDrawable().apply {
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

        bottom.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        bottom.addView(mic)
        bottom.addView(send)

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

            val bg = android.graphics.drawable.GradientDrawable()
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

    private fun startSpeech() {
        if (
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                700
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
                    "Speak to NexolaAI"
                )
            }

            startActivityForResult(intent, requestCodeSpeech)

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

        if (
            requestCode == requestCodeSpeech &&
            resultCode == RESULT_OK
        ) {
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

    // PHONE ACTION HANDLER

    private fun performPhoneAction(command: String): String? {

        val cmd = command.lowercase(Locale.ROOT).trim()

        val openWords = listOf(
            "open",
            "kholo",
            "khol",
            "kholna",
            "chalao",
            "chala",
            "start",
            "launch",
            "खोलो",
            "खोल",
            "खोलना",
            "चालू करो",
            "चलाओ"
        )

        val wantsOpen = openWords.any { cmd.contains(it) }

        val youtubeRequested =
            cmd.contains("youtube.com") ||
            cmd.contains("youtu.be") ||
            (
                (cmd.contains("youtube") || cmd.contains("यूट्यूब")) &&
                wantsOpen
            )

        val settingsRequested =
            wantsOpen && (
                cmd.contains("settings") ||
                cmd.contains("setting") ||
                cmd.contains("सेटिंग") ||
                cmd.contains("सेटिंग्स")
            )

        val cameraRequested =
            wantsOpen && (
                cmd.contains("camera") ||
                cmd.contains("कैमरा")
            )

        val browserRequested =
            wantsOpen && (
                cmd.contains("browser") ||
                cmd.contains("chrome") ||
                cmd.contains("google") ||
                cmd.contains("गूगल") ||
                cmd.contains("ब्राउज़र") ||
                cmd.contains("ब्राउज़र") ||
                cmd.contains("इंटरनेट")
            )

        return try {

            when {

                youtubeRequested -> {
                    openAppOrWebsite(
                        "com.google.android.youtube",
                        "https://www.youtube.com"
                    )
                    "Sir, YouTube खोल दिया है।"
                }

                settingsRequested -> {
                    startActivity(
                        Intent(android.provider.Settings.ACTION_SETTINGS)
                    )
                    "Sir, फोन की Settings खोल दी हैं।"
                }

                cameraRequested -> {
                    startActivity(
                        Intent(
                            android.provider.MediaStore.ACTION_IMAGE_CAPTURE
                        )
                    )
                    "Sir, Camera खोल दिया है।"
                }

                browserRequested -> {
                    startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://www.google.com")
                        )
                    )
                    "Sir, Browser खोल दिया है।"
                }

                else -> null
            }

        } catch (e: Exception) {
            "Sir, यह काम नहीं हो पाया: ${e.message ?: "फिर कोशिश करें।"}"
        }
    }

    private fun openAppOrWebsite(
        packageName: String,
        website: String
    ) {
        val launchIntent =
            packageManager.getLaunchIntentForPackage(packageName)

        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(website))
            )
        }
    }

    // SEND MESSAGE

    private fun sendMessage(raw: String) {

        val message = raw.trim()

        if (message.isEmpty()) return

        input.setText("")
        addMessage("You", message)

        // Phone action runs before AI API

        val actionReply = performPhoneAction(message)

        if (actionReply != null) {
            addMessage("NexolaAI", actionReply)
            status.text = "Personal AI Assistant"
            speakText(actionReply)
            return
        }

        status.text = "NexolaAI सोच रहा है..."

        thread {

            val answer = try {
                askWorker(message)
            } catch (e: Exception) {
                "Connection Error: ${e.message ?: "Unknown error"}"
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
            "nexola_reply"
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

        val conversationId = prefs.getString("conversationId", null)
            ?: UUID.randomUUID().toString().also {
                prefs.edit().putString("conversationId", it).apply()
            }

        val history = JSONArray()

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

        conn.outputStream.use {
            it.write(
                payload.toString().toByteArray(Charsets.UTF_8)
            )
        }

        val stream = if (conn.responseCode in 200..299) {
            conn.inputStream
        } else {
            conn.errorStream
        }

        val body = stream.bufferedReader().use {
            it.readText()
        }

        conn.disconnect()

        val json = JSONObject(body)

        return json.optString("reply").ifBlank {
            json.optString("response").ifBlank {
                "API Error: $body"
            }
        }
    }

    override fun onInit(statusCode: Int) {

        if (statusCode == TextToSpeech.SUCCESS) {

            ttsReady = true

            tts?.setSpeechRate(1.0f)
            tts?.setPitch(1.0f)
            tts?.language = Locale.getDefault()
        }
    }

    override fun onDestroy() {

        ttsReady = false

        tts?.stop()
        tts?.shutdown()

        super.onDestroy()
    }
}
