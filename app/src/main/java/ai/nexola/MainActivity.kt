
package ai.nexola

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.app.AlertDialog
import android.media.AudioManager
import android.os.BatteryManager
import android.provider.AlarmClock
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.FrameLayout
import android.view.Gravity
import android.widget.Toast
import ai.nexola.jarvis.Avatar
import ai.nexola.jarvis.HoloCardLayer
import ai.nexola.jarvis.JarvisController
import ai.nexola.jarvis.JarvisHost
import ai.nexola.jarvis.OrbOverlay
import ai.nexola.jarvis.OrbView
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread
import org.json.JSONObject

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    companion object {
        private const val REQUEST_SPEECH = 501
        private const val REQUEST_AUDIO = 700
        private const val REQUEST_IMAGE = 701
        private const val REQUEST_CAMERA = 702
        private const val REQUEST_NOTIFICATIONS = 704
        private const val REQUEST_FILE = 705
    }

    private val api = "https://nexolaai.skrsachin83.workers.dev"
    private val origin = "https://nexolaai.web1337.net"

    private val prefs by lazy {
        getSharedPreferences("nexolaai", MODE_PRIVATE)
    }

    private lateinit var smartCore: SmartCore
    private lateinit var phoneControl: PhoneControl
    private lateinit var appDiscovery: AppDiscovery
    private lateinit var deviceActions: NexulaDeviceActions
    private lateinit var root: FrameLayout
    private lateinit var jarvis: JarvisController
    private var speechRecognizer: SpeechRecognizer? = null
    private var activityInForeground = false
    private var overlayPromptShown = false
    private var jarvisListening = false
    private var jarvisListeningPending = false
    private var jarvisUtteranceId: String? = null
    private var jarvisSpeakOnStart: (() -> Unit)? = null
    private var jarvisSpeakOnDone: (() -> Unit)? = null

    private var homeView: JarvisHomeView? = null
    private var chatView: JarvisChatView? = null
    private var voiceView: JarvisVoiceView? = null
    private var visionView: JarvisVisionView? = null
    private var toolsView: JarvisToolsView? = null
    private var moreView: JarvisMoreView? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    @Volatile private var isSending = false
    private var wakeEnabled = false
    private var voiceSession = false
    private var wakeConversation = false
    private var listenAfterSpeech = false
    private var receiverRegistered = false
    private var startupGreetingPending = false
    private var resumeWakeAfterSpeech = false

    private val wakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                WakeWordService.BROADCAST_STATE -> {
                    val state = intent.getStringExtra(
                        WakeWordService.EXTRA_STATE
                    ) ?: WakeWordService.STATE_OFF

                    runOnUiThread {
                        updateWakeStatus(state)
                    }
                }

                WakeWordService.BROADCAST_WAKE -> {
                    runOnUiThread {
                        onWakeDetected()
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startupGreetingPending = savedInstanceState == null

        smartCore = SmartCore(this)
        phoneControl = PhoneControl(this)
        appDiscovery = AppDiscovery(this)
        deviceActions = NexulaDeviceActions(this, appDiscovery, phoneControl)

        tts = TextToSpeech(this, this)

        jarvis = JarvisController(this, object : JarvisHost {
            override fun speak(text: String, avatar: Avatar, onStart: () -> Unit, onDone: () -> Unit) {
                speakForJarvis(text, avatar, onStart, onDone)
            }

            override fun askAi(userText: String, avatar: Avatar, onReply: (String) -> Unit, onError: (String) -> Unit) {
                thread {
                    val answer = try {
                        askWorker(userText, avatar.personalityPrompt)
                    } catch (e: Exception) {
                        null
                    }
                    runOnUiThread {
                        if (answer == null || answer.startsWith("API Error:") || answer.startsWith("Connection Error:")) {
                            onError(answer ?: "AI request failed")
                        } else {
                            onReply(answer)
                        }
                    }
                }
            }

            override fun startListening() {
                startJarvisSpeechRecognition()
            }

            override fun isAppInForeground(): Boolean = activityInForeground

            override fun onSessionEnded() {
                runOnUiThread {
                    if (wakeEnabled && wakeConversation) {
                        wakeConversation = false
                        if (WakeWordService.isActive()) {
                            WakeWordService.resume(this@MainActivity)
                        } else {
                            WakeWordService.start(this@MainActivity)
                        }
                    }
                }
            }
        })

        wakeEnabled = prefs.getBoolean("wake_enabled", false)

        buildInterface()
        registerWakeReceiver()

        homeView?.setWakeWordEnabled(wakeEnabled)

        showScreen("HOME")

        val savedHistory = smartCore.getHistory()
        if (savedHistory.isEmpty()) {
            chatView?.addMessage("Nexula", "Welcome Sir, Nexula is online.", false)
        } else {
            savedHistory.forEach { (role, content) ->
                val isUser = role == "user"
                chatView?.addMessage(if (isUser) "You" else "Nexula", content, isUser)
            }
        }
    }

    // MAIN NAVIGATION

    private fun buildInterface() {
        root = FrameLayout(this).apply {
            setBackgroundColor(NexulaTheme.BACKGROUND)
        }

        setContentView(root)

        homeView = JarvisHomeView(this).apply {
            listener = object : JarvisHomeView.Listener {
                override fun onAction(action: String) {
                    when (action) {
                        "CHAT" -> showScreen("CHAT")
                        "VOICE" -> showScreen("VOICE")
                        "VISION" -> showScreen("VISION")
                        "PHONE" -> showScreen("TOOLS")
                    }
                }

                override fun onWakeWordChanged(enabled: Boolean) {
                    setWakeWord(enabled)
                }

                override fun onNavigation(destination: String) {
                    showScreen(destination)
                }
            }
        }

        chatView = JarvisChatView(this).apply {
            listener = object : JarvisChatView.Listener {
                override fun onSendMessage(message: String) {
                    sendMessage(message)
                }

                override fun onMicrophoneRequested() {
                    startSpeech()
                }

                override fun onSpeakMessage(message: String) {
                    speakText(message)
                }
            }
        }

        voiceView = JarvisVoiceView(this).apply {
            listener = object : JarvisVoiceView.Listener {
                override fun onVoiceToggle() {
                    if (voiceSession) {
                        stopVoiceSession()
                    } else {
                        startVoiceSession()
                    }
                }

                override fun onEndConversation() {
                    stopVoiceSession()
                }

                override fun onTextInputRequested() {
                    showScreen("CHAT")
                }
            }
        }

        visionView = JarvisVisionView(this).apply {
            listener = object : JarvisVisionView.Listener {
                override fun onChooseImage() {
                    chooseImage()
                }

                override fun onCameraRequested() {
                    openCamera()
                }

                override fun onAnalyzeImage(
                    imageUri: Uri,
                    question: String
                ) {
                    analyzeImage(imageUri, question)
                }
            }
        }

        toolsView = JarvisToolsView(this).apply {
            listener = object : JarvisToolsView.Listener {
                override fun onOptionSelected(option: String) {
                    handleTool(option)
                }
            }
        }

        moreView = JarvisMoreView(this).apply {
            listener = object : JarvisMoreView.Listener {
                override fun onOptionSelected(option: String) {
                    handleMoreOption(option)
                }
            }
        }
    }

    private fun showScreen(destination: String) {
        val screen = when (destination.uppercase(Locale.ROOT)) {
            "HOME" -> homeView
            "CHAT" -> chatView
            "VOICE" -> voiceView
            "VISION" -> visionView
            "TOOLS" -> toolsView
            "MORE" -> moreView
            else -> homeView
        }

        root.removeAllViews()

        screen?.let {
            root.addView(
                it,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }

        if (destination.equals("HOME", ignoreCase = true)) {
            val jarvisLayer = FrameLayout(this)
            val orb = OrbView(this)
            jarvisLayer.addView(
                orb,
                FrameLayout.LayoutParams(jarvisDp(196), jarvisDp(196), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                    topMargin = jarvisDp(76)
                }
            )
            jarvisLayer.addView(
                HoloCardLayer(this),
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            root.addView(
                jarvisLayer,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
    }

    // WAKE WORD

    private fun registerWakeReceiver() {
        val filter = IntentFilter().apply {
            addAction(WakeWordService.BROADCAST_STATE)
            addAction(WakeWordService.BROADCAST_WAKE)
        }

        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(
                    wakeReceiver,
                    filter,
                    Context.RECEIVER_NOT_EXPORTED
                )
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(wakeReceiver, filter)
            }

            receiverRegistered = true
        } catch (_: Exception) {
            receiverRegistered = false
        }
    }

    private fun setWakeWord(enabled: Boolean) {
        if (!enabled) {
            wakeEnabled = false
            wakeConversation = false
            prefs.edit().putBoolean("wake_enabled", false).apply()
            WakeWordService.stop(this)
            showToast("Wake Word बंद है।")
            return
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            wakeEnabled = true
            prefs.edit().putBoolean("wake_enabled", true).apply()
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
            return
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            wakeEnabled = true
            prefs.edit().putBoolean("wake_enabled", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            return
        }

        wakeEnabled = true
        prefs.edit().putBoolean("wake_enabled", true).apply()
        val started = WakeWordService.start(this)
        if (!started) {
            wakeEnabled = false
            prefs.edit().putBoolean("wake_enabled", false).apply()
            homeView?.setWakeWordEnabled(false)
            showToast("Wake Word service शुरू नहीं हो सकी।")
        } else {
            showToast("Nexula Wake Word चालू है।")
        }
    }

    private fun updateWakeStatus(state: String) {
        val message = when (state) {
            WakeWordService.STATE_LISTENING -> "WAKE WORD LISTENING"
            WakeWordService.STATE_PAUSED -> "WAKE WORD PAUSED"
            WakeWordService.STATE_LOADING -> "WAKE WORD STARTING"
            WakeWordService.STATE_ERROR -> "WAKE WORD ERROR"
            else -> "WAKE WORD OFF"
        }

        if (state == WakeWordService.STATE_ERROR) {
            wakeEnabled = false
            prefs.edit().putBoolean("wake_enabled", false).apply()
            homeView?.setWakeWordEnabled(false)
            WakeWordService.stop(this)
            homeView?.setHudState(JarvisHUD.State.IDLE)
            showToast("Wake Word बंद कर दिया गया: " + WakeWordService.message)
        }

        voiceView?.setVoiceStatus(message)
    }

    private fun onWakeDetected() {
        if (!wakeEnabled) return
        wakeConversation = true
        voiceSession = false
        listenAfterSpeech = false
        voiceView?.setVoiceStatus("JARVIS ACTIVATED")
        jarvis.onWake()
    }

    // CHAT

    private fun sendMessage(raw: String, allowLocalCommands: Boolean = true) {
        val message = raw.trim()

        if (message.isEmpty() || isSending) return

        chatView?.addMessage("You", message, true)
        voiceView?.addTranscript("Sir", message, true)

        if (allowLocalCommands) {
            val memoryReply = smartCore.captureMemoryCommand(message)
                ?: smartCore.answerMemoryQuestion(message)
            if (memoryReply != null) {
                finishLocalReply(message, memoryReply)
                return
            }
    
            val localReply = smartCore.answerLocalTime(message)
    
            if (localReply != null) {
                finishLocalReply(message, localReply)
                return
            }
    
            val phoneReply = performPhoneAction(message)
    
            if (phoneReply != null) {
                finishLocalReply(message, phoneReply)
                return
            }
    
    
        }

        isSending = true

        chatView?.showThinking(true)
        chatView?.setInputEnabled(false)
        homeView?.setHudState(JarvisHUD.State.THINKING)
        voiceView?.setVoiceStatus("THINKING")

        thread {
            val answer = try {
                askWorker(message)
            } catch (e: Exception) {
                "Connection Error: ${e.message ?: "Unknown error"}"
            }

            runOnUiThread {
                isSending = false

                chatView?.showThinking(false)
                chatView?.setInputEnabled(true)
                homeView?.setHudState(JarvisHUD.State.IDLE)

                val success = !answer.startsWith("Connection Error:") &&
                    !answer.startsWith("API Error:")

                if (success) {
                    smartCore.saveTurn(message, answer)
                }

                chatView?.addMessage("Nexula", answer, false)
                voiceView?.addTranscript("Nexula", answer, false)

                if (success) {
                    speakText(answer)
                } else {
                    finishConversationCycle()
                }
            }
        }
    }

    private fun finishLocalReply(message: String, reply: String) {
        smartCore.saveTurn(message, reply)

        chatView?.addMessage("Nexula", reply, false)
        voiceView?.addTranscript("Nexula", reply, false)

        speakText(reply)
    }

    private fun finishConversationCycle() {
        if (wakeEnabled && (wakeConversation || resumeWakeAfterSpeech)) {
            wakeConversation = false
            resumeWakeAfterSpeech = false
            WakeWordService.resume(this)
        }

        if (voiceSession) {
            startSpeech()
        }
    }

    // CLOUD WORKER

    private fun getPersonalityInstruction(): String {
        return """
            You are Nexula, Sir's personal AI assistant.

            LANGUAGE:
            - Respond in the language used by the user.
            - Understand Hindi, English, Hinglish and other languages.
            - Use natural, easy-to-understand language.
            - Address the user respectfully as Sir.

            PERSONALITY:
            JARVIS-style: intelligent, professional and confident.

            RULES:
            - Your name is Nexula.
            - Be intelligent, helpful and conversational.
            - Maintain context using conversation messages.
            - Keep simple answers short and explain complex topics clearly.
            - Never invent live information or claim an action succeeded if it did not.
            - If you do not know something, say so honestly.
            - Do not repeatedly introduce yourself.
        """.trimIndent()
    }

    private fun askWorker(
        message: String,
        systemPrompt: String = getPersonalityInstruction()
    ): String {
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
                prefs.edit()
                    .putString("conversationId", it)
                    .apply()
            }

        val messages = smartCore.buildMessages(
            systemPrompt,
            message
        )

        val payload = JSONObject()
            .put("userId", userId)
            .put("conversationId", conversationId)
            .put("message", message)
            .put("messages", messages)

        val conn = URL("$api/chat").openConnection() as HttpURLConnection

        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            conn.doOutput = true

            conn.setRequestProperty("Origin", origin)
            conn.setRequestProperty(
                "Content-Type",
                "application/json; charset=utf-8"
            )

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

    // VOICE

    private fun startVoiceSession() {
        voiceSession = true
        wakeConversation = false

        if (wakeEnabled) {
            WakeWordService.pause(this)
        }

        voiceView?.setVoiceStatus("VOICE SESSION ACTIVE")
        voiceView?.setListening(true)
        homeView?.setHudState(JarvisHUD.State.LISTENING)

        startSpeech()
    }

    private fun stopVoiceSession() {
        voiceSession = false
        listenAfterSpeech = false

        voiceView?.setListening(false)
        voiceView?.setVoiceStatus("VOICE SESSION STOPPED")
        homeView?.setHudState(JarvisHUD.State.IDLE)

        if (wakeEnabled) {
            WakeWordService.resume(this)
        }
    }

    /**
     * In-app SpeechRecognizer keeps the user in Nexola and exposes RMS callbacks to the orb.
     * Unlike the external RecognizerIntent activity, it does not launch a separate voice UI.
     */
    private fun startJarvisSpeechRecognition() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            jarvisListeningPending = true
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceView?.setVoiceStatus("SPEECH RECOGNITION UNAVAILABLE")
            jarvis.onTranscript("")
            return
        }
        try {
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).also { recognizer ->
                    recognizer.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            jarvisListening = true
                            runOnUiThread { voiceView?.setVoiceStatus("LISTENING") }
                        }
                        override fun onBeginningOfSpeech() {
                            runOnUiThread { voiceView?.setVoiceStatus("HEARING YOU") }
                        }
                        override fun onRmsChanged(rmsdB: Float) {
                            jarvis.onMicLevel(rmsdB)
                        }
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            runOnUiThread { voiceView?.setVoiceStatus("PROCESSING VOICE") }
                        }
                        override fun onError(error: Int) {
                            jarvisListening = false
                            runOnUiThread {
                                voiceView?.setVoiceStatus("VOICE NOT RECOGNISED")
                                jarvis.onTranscript("")
                            }
                        }
                        override fun onResults(results: Bundle?) {
                            jarvisListening = false
                            val text = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                .orEmpty()
                            runOnUiThread {
                                if (text.isNotBlank()) {
                                    voiceView?.addTranscript("Sir", text, true)
                                    chatView?.addMessage("You", text, true)
                                }
                                jarvis.onTranscript(text)
                            }
                        }
                        override fun onPartialResults(partialResults: Bundle?) {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }
            }
            val speechMode = prefs.getString("tts_language_mode", "AUTO") ?: "AUTO"
            val speechTag = when (speechMode) {
                "HI" -> "hi-IN"
                "EN" -> "en-US"
                else -> Locale.getDefault().toLanguageTag()
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            jarvisListeningPending = false
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            jarvisListening = false
            voiceView?.setVoiceStatus("SPEECH RECOGNITION UNAVAILABLE")
            jarvis.onTranscript("")
        }
    }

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
                val speechMode = prefs.getString("tts_language_mode", "AUTO") ?: "AUTO"
                val speechTag = when (speechMode) {
                    "HI" -> "hi-IN"
                    "EN" -> "en-US"
                    else -> Locale.getDefault().toLanguageTag()
                }
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE,
                    speechTag
                )
                putExtra(
                    RecognizerIntent.EXTRA_PARTIAL_RESULTS,
                    false
                )
                putExtra(
                    RecognizerIntent.EXTRA_PROMPT,
                    "Speak to Nexula"
                )
            }

            startActivityForResult(intent, REQUEST_SPEECH)
        } catch (_: Exception) {
            voiceView?.setVoiceStatus("SPEECH RECOGNITION UNAVAILABLE")
            homeView?.setHudState(JarvisHUD.State.IDLE)
            finishConversationCycle()
        }
    }

    @Deprecated("Deprecated by Android; retained for compatibility")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        when (requestCode) {
            REQUEST_SPEECH -> {
                if (resultCode == RESULT_OK) {
                    val words = data?.getStringArrayListExtra(
                        RecognizerIntent.EXTRA_RESULTS
                    )

                    if (!words.isNullOrEmpty()) {
                        sendMessage(words[0])
                    } else {
                        voiceView?.setVoiceStatus("VOICE NOT RECOGNISED")
                        finishConversationCycle()
                    }
                } else {
                    voiceView?.setVoiceStatus("VOICE INPUT CANCELLED")
                    finishConversationCycle()
                }
            }

            REQUEST_IMAGE -> {
                if (resultCode == RESULT_OK) {
                    val uri = data?.data
                    if (uri != null) {
                        try {
                            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        } catch (_: Exception) {
                        }
                    }
                    visionView?.setImageUri(uri)
                    visionView?.setAnalysisEnabled(uri != null)
                }
            }

            REQUEST_FILE -> {
                if (resultCode == RESULT_OK) {
                    val uri = data?.data
                    if (uri != null) {
                        try {
                            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        } catch (_: Exception) {
                        }
                        analyzeDocument(uri)
                    }
                }
            }

            REQUEST_CAMERA -> {
                if (resultCode == RESULT_OK) {
                    val bitmap = data?.extras?.get("data") as? Bitmap
                    if (bitmap != null) {
                        try {
                            val file = java.io.File(cacheDir, "nexula_capture_" + System.currentTimeMillis() + ".jpg")
                            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                            visionView?.setImageUri(Uri.fromFile(file))
                            visionView?.setAnalysisEnabled(true)
                        } catch (_: Exception) {
                            showToast("Camera image सेव नहीं हो सकी।")
                        }
                    } else {
                        showToast("Camera ने image नहीं लौटाई। Gallery से image चुनें।")
                    }
                }
            }
        }
    }

    // TEXT TO SPEECH

    private fun localeForText(text: String): Locale {
        val scripts = text.filter { it.isLetter() }
            .map { Character.UnicodeScript.of(it.code) }
            .toSet()
        return when {
            Character.UnicodeScript.DEVANAGARI in scripts -> Locale("hi", "IN")
            Character.UnicodeScript.BENGALI in scripts -> Locale("bn", "IN")
            Character.UnicodeScript.TAMIL in scripts -> Locale("ta", "IN")
            Character.UnicodeScript.TELUGU in scripts -> Locale("te", "IN")
            Character.UnicodeScript.KANNADA in scripts -> Locale("kn", "IN")
            Character.UnicodeScript.MALAYALAM in scripts -> Locale("ml", "IN")
            Character.UnicodeScript.GUJARATI in scripts -> Locale("gu", "IN")
            Character.UnicodeScript.GURMUKHI in scripts -> Locale("pa", "IN")
            Character.UnicodeScript.ARABIC in scripts -> Locale("ar")
            Character.UnicodeScript.HEBREW in scripts -> Locale("he")
            Character.UnicodeScript.GREEK in scripts -> Locale("el")
            Character.UnicodeScript.CYRILLIC in scripts -> Locale("ru")
            Character.UnicodeScript.HANGUL in scripts -> Locale("ko", "KR")
            Character.UnicodeScript.HIRAGANA in scripts || Character.UnicodeScript.KATAKANA in scripts -> Locale("ja", "JP")
            Character.UnicodeScript.HAN in scripts -> Locale.SIMPLIFIED_CHINESE
            Character.UnicodeScript.THAI in scripts -> Locale("th", "TH")
            Character.UnicodeScript.LATIN in scripts -> Locale.US
            else -> Locale.getDefault()
        }
    }

    private fun speakText(text: String) {
        if (!ttsReady || text.isBlank()) {
            finishConversationCycle()
            return
        }

        val cleanText = smartCore.cleanForSpeech(text)

        if (cleanText.isBlank()) {
            finishConversationCycle()
            return
        }

        val languageMode = prefs.getString("tts_language_mode", "AUTO") ?: "AUTO"
        val language = when (languageMode) {
            "HI" -> Locale("hi", "IN")
            "EN" -> Locale.US
            else -> localeForText(cleanText)
        }
        tts?.setSpeechRate(prefs.getFloat("tts_rate", 1f).coerceIn(0.5f, 2f))
        tts?.setPitch(prefs.getFloat("tts_pitch", 1f).coerceIn(0.5f, 2f))

        val result = tts?.setLanguage(language)

        if (
            result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            tts?.setLanguage(Locale.getDefault())
        }

        if (wakeEnabled &&
            WakeWordService.state != WakeWordService.STATE_OFF &&
            WakeWordService.state != WakeWordService.STATE_PAUSED
        ) {
            WakeWordService.pause(this)
            resumeWakeAfterSpeech = true
        }

        homeView?.setHudState(JarvisHUD.State.SPEAKING)
        voiceView?.setVoiceStatus("NEXULA SPEAKING")

        tts?.speak(
            cleanText,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "nexula_reply"
        )
    }

    private fun speakForJarvis(
        text: String,
        avatar: Avatar,
        onStart: () -> Unit,
        onDone: () -> Unit
    ) {
        if (!ttsReady || text.isBlank()) {
            onDone()
            return
        }
        val cleanText = smartCore.cleanForSpeech(text)
        if (cleanText.isBlank()) {
            onDone()
            return
        }
        val languageMode = prefs.getString("tts_language_mode", "AUTO") ?: "AUTO"
        val language = when (languageMode) {
            "HI" -> Locale("hi", "IN")
            "EN" -> Locale.US
            else -> localeForText(cleanText)
        }
        tts?.setSpeechRate(prefs.getFloat("tts_rate", 1f).coerceIn(0.5f, 2f))
        tts?.setPitch(prefs.getFloat("tts_pitch", 1f).coerceIn(0.5f, 2f))
        val result = tts?.setLanguage(language)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.setLanguage(Locale.getDefault())
        }
        if (wakeEnabled && WakeWordService.state != WakeWordService.STATE_OFF &&
            WakeWordService.state != WakeWordService.STATE_PAUSED) {
            WakeWordService.pause(this)
        }
        val id = "jarvis_" + UUID.randomUUID().toString()
        jarvisUtteranceId = id
        jarvisSpeakOnStart = onStart
        jarvisSpeakOnDone = onDone
        val queued = tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, id)
        if (queued == TextToSpeech.ERROR) {
            jarvisUtteranceId = null
            jarvisSpeakOnStart = null
            jarvisSpeakOnDone = null
            onDone()
        }
    }

    private fun configureTtsListener() {
        tts?.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    runOnUiThread {
                        if (utteranceId != null && utteranceId == jarvisUtteranceId) {
                            jarvisSpeakOnStart?.invoke()
                        } else {
                            homeView?.setHudState(JarvisHUD.State.SPEAKING)
                        }
                    }
                }

                override fun onDone(utteranceId: String?) {
                    runOnUiThread {
                        if (utteranceId != null && utteranceId == jarvisUtteranceId) {
                            val done = jarvisSpeakOnDone
                            jarvisUtteranceId = null
                            jarvisSpeakOnStart = null
                            jarvisSpeakOnDone = null
                            done?.invoke()
                        } else {
                            homeView?.setHudState(JarvisHUD.State.IDLE)
                            if (listenAfterSpeech) {
                                listenAfterSpeech = false
                                startSpeech()
                            } else {
                                finishConversationCycle()
                            }
                        }
                    }
                }

                @Deprecated("Deprecated by Android")
                override fun onError(utteranceId: String?) {
                    runOnUiThread {
                        if (utteranceId != null && utteranceId == jarvisUtteranceId) {
                            val done = jarvisSpeakOnDone
                            jarvisUtteranceId = null
                            jarvisSpeakOnStart = null
                            jarvisSpeakOnDone = null
                            done?.invoke()
                        } else {
                            listenAfterSpeech = false
                            finishConversationCycle()
                        }
                    }
                }
            }
        )
    }

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale.getDefault())

            ttsReady =
                result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED

            tts?.setSpeechRate(1.0f)
            tts?.setPitch(1.0f)

            configureTtsListener()
        }
        if (startupGreetingPending) {
            startupGreetingPending = false
            jarvis.onAppStart()
        }
    }

    // PHONE AND APP CONTROL

    private fun performPhoneAction(command: String): String? {
        val cmd = command.lowercase(Locale.ROOT).trim()

        deviceActions.handle(command)?.let { return it }

        val openWords = listOf(
            "open", "kholo", "khol", "kholna", "khol do",
            "chalao", "chala do", "start", "launch", "show",
            "dikhao", "खोलो", "खोल", "खोल दो", "खोलना",
            "चालू करो", "चलाओ", "दिखाओ"
        )

        if (openWords.none { cmd.contains(it) }) return null

        val appActions = listOf(
            Triple(
                listOf("youtube", "यूट्यूब"),
                listOf("com.google.android.youtube"),
                "https://www.youtube.com"
            ),
            Triple(
                listOf("whatsapp", "व्हाट्सएप", "व्हाट्सऐप"),
                listOf("com.whatsapp", "com.whatsapp.w4b"),
                "https://web.whatsapp.com"
            ),
            Triple(
                listOf("instagram", "इंस्टाग्राम"),
                listOf("com.instagram.android"),
                "https://www.instagram.com"
            ),
            Triple(
                listOf("facebook", "फेसबुक"),
                listOf("com.facebook.katana"),
                "https://www.facebook.com"
            ),
            Triple(
                listOf("telegram", "टेलीग्राम"),
                listOf("org.telegram.messenger"),
                "https://web.telegram.org"
            ),
            Triple(
                listOf("chrome", "क्रोम"),
                listOf("com.android.chrome"),
                "https://www.google.com"
            ),
            Triple(
                listOf("google", "गूगल"),
                listOf("com.google.android.googlequicksearchbox"),
                "https://www.google.com"
            ),
            Triple(
                listOf("maps", "map", "मैप", "मैप्स"),
                listOf("com.google.android.apps.maps"),
                "https://maps.google.com"
            ),
            Triple(
                listOf("gmail", "जीमेल"),
                listOf("com.google.android.gm"),
                "https://mail.google.com"
            ),
            Triple(
                listOf("play store", "playstore", "प्ले स्टोर"),
                listOf("com.android.vending"),
                "https://play.google.com/store"
            )
        )

        for ((names, packages, website) in appActions) {
            if (names.any { cmd.contains(it) }) {
                val success = packages.any {
                    appDiscovery.launchPackage(it)
                }

                if (success) {
                    return "Sir, ${names.first()} खोल दिया है।"
                }

                return if (phoneControl.openWebSearch(names.first())) {
                    "Sir, ${names.first()} के लिए web search खोली है।"
                } else {
                    "Sir, ${names.first()} खोलने में समस्या हुई।"
                }
            }
        }

        return when {
            cmd.contains("camera") || cmd.contains("कैमरा") -> {
                if (phoneControl.openCamera()) {
                    "Sir, Camera खोल दिया है।"
                } else {
                    "Camera खोलने में समस्या हुई।"
                }
            }

            cmd.contains("settings") || cmd.contains("setting") ||
                cmd.contains("सेटिंग") -> {
                if (phoneControl.openSettings()) {
                    "Sir, Settings खोल दी हैं।"
                } else {
                    "Settings खोलने में समस्या हुई।"
                }
            }

            cmd.contains("gallery") || cmd.contains("photos") ||
                cmd.contains("गैलरी") || cmd.contains("फोटो") -> {
                if (phoneControl.openFilePicker()) {
                    "Sir, Gallery खोल दी है।"
                } else {
                    "Gallery खोलने में समस्या हुई।"
                }
            }

            cmd.contains("dialer") || cmd.contains("phone app") ||
                cmd.contains("फोन") || cmd.contains("डायलर") -> {
                if (phoneControl.openDialer()) {
                    "Sir, Phone Dialer खोल दिया है।"
                } else {
                    "Phone Dialer खोलने में समस्या हुई।"
                }
            }

            else -> null
        }
    }

    // TOOLS AND MORE

    private fun handleTool(tool: String) {
        when (tool) {
            "APP_LAUNCHER" -> {
                val apps = appDiscovery.getInstalledApps()
                val names = apps.take(100).map { it.name }.toTypedArray()

                if (names.isEmpty()) {
                    showToast("कोई launchable app नहीं मिली।")
                    return
                }

                android.app.AlertDialog.Builder(this)
                    .setTitle("Installed Apps")
                    .setItems(names) { _, which ->
                        appDiscovery.launchApp(names[which])
                    }
                    .show()
            }

            "PHONE" -> showToast("Phone commands Chat में बोल सकते हैं।")
            "CAMERA" -> {
                if (!phoneControl.openCamera()) {
                    showToast("Camera उपलब्ध नहीं है।")
                }
            }

            "SETTINGS" -> phoneControl.openSettings()
            "WEB_SEARCH" -> {
                showScreen("CHAT")
                chatView?.setDraftMessage("Search the web for ")
            }

            "FILE_ANALYSIS" -> chooseDocument()

            "VISION" -> showScreen("VISION")
            "AI_CHAT" -> showScreen("CHAT")
            "WAKE_WORD" -> showScreen("HOME")
            "WAKE_TEST" -> startActivity(Intent(this, WakeTestActivity::class.java))
            "WAKE_TEST" -> startActivity(Intent(this, WakeTestActivity::class.java))
            "VOICE_SETTINGS" -> showScreen("MORE")
            else -> showToast("यह tool अभी उपलब्ध नहीं है।")
        }
    }

    private fun handleMoreOption(option: String) {
        when (option) {
            "WAKE_WORD" -> showScreen("HOME")

            "VOICE_SETTINGS" -> showVoiceSettings()
            "SOUND_SETTINGS" -> {
                val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
            }

            "PROVIDER_STATUS" -> {
                showToast("Provider status के लिए Nexola Worker का /status endpoint उपलब्ध है।")
                openProviderStatus()
            }

            "CHAT_HISTORY" -> showChatHistory()
            "MEMORY_SETTINGS" -> showMemorySettings()

            "APP_PERMISSIONS" -> {
                phoneControl.openAppSettings()
            }

            "PRIVACY" -> {
                showToast("Wake Word OFF रखने पर background microphone listening बंद रहती है।")
            }

            "ABOUT" -> {
                android.app.AlertDialog.Builder(this)
                    .setTitle("NEXULA")
                    .setMessage(
                        "Nexula Personal AI Assistant\n" +
                        "JARVIS-inspired Android assistant."
                    )
                    .setPositiveButton("OK", null)
                    .show()
            }

            else -> showToast("यह विकल्प अभी उपलब्ध नहीं है।")
        }
    }

    private fun showChatHistory() {
        val history = smartCore.getHistory()
        val body = if (history.isEmpty()) {
            "अभी कोई saved conversation नहीं है।"
        } else {
            history.takeLast(30).joinToString("\n\n") { (role, content) ->
                (if (role == "user") "Sir" else "Nexula") + ": " + content
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Chat History")
            .setMessage(body)
            .setNeutralButton("Clear history") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("Clear chat history?")
                    .setMessage("यह इस फोन में सेव की गई बातचीत मिटा देगा।")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Clear") { _, _ ->
                        smartCore.clearHistory()
                        chatView?.clearMessages()
                        chatView?.addMessage("Nexula", "Welcome Sir, Nexula is online.", false)
                        showToast("Chat history साफ कर दी गई।")
                    }
                    .show()
            }
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showMemorySettings() {
        val memories = smartCore.getMemories()
        val body = if (memories.isEmpty()) {
            "अभी कोई saved memory नहीं है। Chat में 'याद रखना कि ...' कहकर कोई बात सेव करें।"
        } else {
            memories.mapIndexed { index, value -> "${index + 1}. $value" }.joinToString("\n")
        }
        AlertDialog.Builder(this)
            .setTitle("Nexula Local Memory")
            .setMessage(body)
            .setNeutralButton("Clear memory") { _, _ ->
                AlertDialog.Builder(this)
                    .setMessage("क्या आप इस डिवाइस की सभी saved memories मिटाना चाहते हैं?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Clear") { _, _ ->
                        smartCore.clearMemories()
                        showToast("Saved memory साफ कर दी गई।")
                    }
                    .show()
            }
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showVoiceSettings() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val rateLabel = TextView(this)
        val rate = SeekBar(this).apply {
            max = 15
            progress = ((prefs.getFloat("tts_rate", 1f) - 0.5f) * 10f).toInt().coerceIn(0, 15)
        }
        val pitchLabel = TextView(this)
        val pitch = SeekBar(this).apply {
            max = 15
            progress = ((prefs.getFloat("tts_pitch", 1f) - 0.5f) * 10f).toInt().coerceIn(0, 15)
        }
        fun refreshLabels() {
            rateLabel.text = "Speech speed: " + String.format(Locale.US, "%.1f", 0.5f + rate.progress / 10f) + "x"
            pitchLabel.text = "Voice pitch: " + String.format(Locale.US, "%.1f", 0.5f + pitch.progress / 10f) + "x"
        }
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { refreshLabels() }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }
        rate.setOnSeekBarChangeListener(listener)
        pitch.setOnSeekBarChangeListener(listener)
        refreshLabels()
        panel.addView(rateLabel)
        panel.addView(rate)
        panel.addView(pitchLabel)
        panel.addView(pitch)
        val modes = arrayOf("Auto (match reply language)", "Hindi", "English")
        val keys = arrayOf("AUTO", "HI", "EN")
        val current = prefs.getString("tts_language_mode", "AUTO") ?: "AUTO"
        val selected = keys.indexOf(current).coerceAtLeast(0)
        val group = android.widget.RadioGroup(this).apply {
            orientation = android.widget.RadioGroup.VERTICAL
        }
        modes.forEachIndexed { index, label ->
            group.addView(android.widget.RadioButton(this).apply {
                text = label
                id = 2000 + index
                isChecked = index == selected
            })
        }
        panel.addView(TextView(this).apply { text = "Speech language"; textSize = 14f })
        panel.addView(group)
        AlertDialog.Builder(this)
            .setTitle("Voice Settings")
            .setView(panel)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val selectedIndex = (group.checkedRadioButtonId - 2000).coerceIn(0, 2)
                prefs.edit()
                    .putFloat("tts_rate", 0.5f + rate.progress / 10f)
                    .putFloat("tts_pitch", 0.5f + pitch.progress / 10f)
                    .putString("tts_language_mode", keys[selectedIndex])
                    .apply()
                showToast("Voice preferences सेव कर दी गई हैं।")
            }
            .show()
    }

    private fun openProviderStatus() {
        thread {
            val result = try {
                val conn = URL("$api/status")
                    .openConnection() as HttpURLConnection

                try {
                    conn.connectTimeout = 10000
                    conn.readTimeout = 15000
                    conn.inputStream.bufferedReader().use {
                        it.readText()
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                "Status unavailable: ${e.message}"
            }

            runOnUiThread {
                android.app.AlertDialog.Builder(this)
                    .setTitle("Nexula Provider Status")
                    .setMessage(result)
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    // VISION / IMAGE PICKER

    private fun chooseDocument() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQUEST_FILE)
        } catch (_: Exception) {
            showToast("File picker उपलब्ध नहीं है।")
        }
    }

    private fun analyzeDocument(uri: Uri) {
        thread {
            try {
                val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else "document"
                } ?: "document"
                val mime = contentResolver.getType(uri) ?: "application/octet-stream"
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("File पढ़ी नहीं जा सकी।")
                val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val textFile = mime.startsWith("text/") ||
                    extension in setOf("txt", "md", "csv", "json", "xml", "log", "html")
                if (textFile) {
                    if (bytes.size > 1_000_000) throw IllegalStateException("Text file 1 MB से बड़ी है। छोटी file चुनें।")
                    val content = String(bytes, Charsets.UTF_8).take(60000)
                    runOnUiThread {
                        sendMessage("Sir, इस document का विश्लेषण करें: $name\n\nDOCUMENT CONTENT:\n$content", allowLocalCommands = false)
                    }
                } else if (mime == "application/pdf" || extension == "pdf") {
                    if (bytes.size > 5_000_000) throw IllegalStateException("PDF 5 MB से बड़ी है। छोटी PDF चुनें।")
                    uploadPdfForAnalysis(name, bytes)
                } else {
                    throw IllegalArgumentException("अभी PDF और text/CSV/JSON/Markdown files supported हैं। DOCX/XLSX के लिए document parser जोड़ना बाकी है।")
                }
            } catch (error: Exception) {
                runOnUiThread { showToast("File analysis: " + (error.message ?: "Unknown error")) }
            }
        }
    }

    private fun uploadPdfForAnalysis(fileName: String, bytes: ByteArray) {
        if (isSending) {
            runOnUiThread { showToast("Nexula अभी एक request पूरी कर रही है।") }
            return
        }
        isSending = true
        runOnUiThread {
            chatView?.addMessage("You", "Analyze attached PDF: $fileName", true)
            chatView?.showThinking(true)
            chatView?.setInputEnabled(false)
            homeView?.setHudState(JarvisHUD.State.THINKING)
        }
        val answer = try {
            val payload = JSONObject()
                .put("fileBase64", Base64.encodeToString(bytes, Base64.NO_WRAP))
                .put("mimeType", "application/pdf")
                .put("fileName", fileName)
                .put("question", "Summarize this PDF, identify its main points, important facts, dates, and action items. Answer in the user's language.")
            val conn = URL("$api/document").openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 20000
                conn.readTimeout = 90000
                conn.doOutput = true
                conn.setRequestProperty("Origin", origin)
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() } ?: "Empty response"
                val json = try { JSONObject(body) } catch (_: Exception) { null }
                if (code !in 200..299) {
                    if (code == 404) "PDF analysis backend अभी Worker पर उपलब्ध नहीं है। Cloudflare Worker में /document route जोड़ना आवश्यक है।"
                    else "PDF analysis API error (HTTP $code): " + (json?.optString("error") ?: body.take(300))
                } else {
                    json?.optString("reply")?.takeIf { it.isNotBlank() }
                        ?: json?.optString("response")?.takeIf { it.isNotBlank() }
                        ?: "Document service ने खाली जवाब दिया।"
                }
            } finally {
                conn.disconnect()
            }
        } catch (error: Exception) {
            "PDF analysis असफल: " + (error.message ?: "Unknown error")
        }
        runOnUiThread {
            isSending = false
            chatView?.showThinking(false)
            chatView?.setInputEnabled(true)
            homeView?.setHudState(JarvisHUD.State.IDLE)
            chatView?.addMessage("Nexula", answer, false)
            smartCore.saveTurn("Analyze attached PDF: $fileName", answer)
            speakText(answer)
        }
    }

    private fun chooseImage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQUEST_IMAGE)
        } catch (_: Exception) {
            showToast("Image picker उपलब्ध नहीं है।")
        }
    }

    private fun openCamera() {
        try {
            startActivityForResult(
                Intent(MediaStore.ACTION_IMAGE_CAPTURE),
                REQUEST_CAMERA
            )
        } catch (_: Exception) {
            showToast("Camera उपलब्ध नहीं है।")
        }
    }

    private fun analyzeImage(imageUri: Uri, question: String) {
        visionView?.setAnalysisEnabled(false)
        visionView?.setAnalysisResult("Sir, image को सुरक्षित रूप से तैयार करके AI Vision को भेज रहा हूँ...")
        thread {
            val answer = try {
                val source = contentResolver.openInputStream(imageUri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Image file पढ़ी नहीं जा सकी।")
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(source, 0, source.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 1400 || bounds.outHeight / sample > 1400) sample *= 2
                val bitmap = BitmapFactory.decodeByteArray(source, 0, source.size,
                    BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: throw IllegalStateException("Image decode नहीं हो सकी।")
                val resized = if (bitmap.width > 1400 || bitmap.height > 1400) {
                    val scale = minOf(1400f / bitmap.width, 1400f / bitmap.height)
                    Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
                } else bitmap
                val output = ByteArrayOutputStream()
                resized.compress(Bitmap.CompressFormat.JPEG, 82, output)
                if (resized !== bitmap) resized.recycle()
                bitmap.recycle()
                val encoded = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
                val payload = JSONObject()
                    .put("imageBase64", encoded)
                    .put("mimeType", "image/jpeg")
                    .put("question", question.ifBlank { "Describe this image in detail. Read visible text and identify important objects." })
                val conn = URL("$api/vision").openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = "POST"
                    conn.connectTimeout = 20000
                    conn.readTimeout = 90000
                    conn.doOutput = true
                    conn.setRequestProperty("Origin", origin)
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val body = stream?.bufferedReader()?.use { it.readText() } ?: "Empty response"
                    val json = try { JSONObject(body) } catch (_: Exception) { null }
                    if (code !in 200..299) {
                        if (code == 404) "Vision backend अभी Worker पर उपलब्ध नहीं है। Cloudflare Worker में /vision route जोड़ना आवश्यक है।"
                        else "Vision API error (HTTP $code): " + (json?.optString("error") ?: body.take(300))
                    } else {
                        json?.optString("reply")?.takeIf { it.isNotBlank() }
                            ?: json?.optString("response")?.takeIf { it.isNotBlank() }
                            ?: "Vision service ने खाली जवाब दिया।"
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                "Image analysis असफल: " + (e.message ?: "Unknown error")
            }
            runOnUiThread {
                visionView?.setAnalysisResult(answer)
                visionView?.setAnalysisEnabled(true)
            }
        }
    }

    // PERMISSIONS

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

        if (requestCode == REQUEST_NOTIFICATIONS) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (granted) {
                setWakeWord(true)
            } else {
                wakeEnabled = false
                prefs.edit().putBoolean("wake_enabled", false).apply()
                homeView?.setWakeWordEnabled(false)
                showToast("Wake Word के लिए persistent notification permission आवश्यक है।")
            }
            return
        }

        if (requestCode == 703) {
            deviceActions.onCameraPermissionResult(
                grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            )
            return
        }

        if (requestCode == REQUEST_AUDIO) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED

            if (granted) {
                if (wakeEnabled) {
                    setWakeWord(true)
                } else if (jarvisListeningPending) {
                    startJarvisSpeechRecognition()
                } else {
                    startSpeech()
                }
            } else {
                wakeEnabled = false
                prefs.edit().putBoolean("wake_enabled", false).apply()
                homeView?.setWakeWordEnabled(false)
                showToast("Microphone permission जरूरी है।")
            }
        }
    }

    // UTILITIES AND CLEANUP

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun jarvisDp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun promptForOverlayPermission() {
        if (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this) || overlayPromptShown) return
        overlayPromptShown = true
        AlertDialog.Builder(this)
            .setTitle("JARVIS Orb की अनुमति")
            .setMessage("Nexula का Orb दूसरी apps के ऊपर दिखाने के लिए “Display over other apps” की अनुमति चाहिए। क्या आप Settings खोलना चाहते हैं?")
            .setPositiveButton("अनुमति दें") { _, _ ->
                try {
                    startActivity(OrbOverlay.permissionIntent(this))
                } catch (_: Exception) {
                    showToast("Overlay Settings नहीं खुल सकीं।")
                }
            }
            .setNegativeButton("अभी नहीं", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        activityInForeground = true
        root.post { promptForOverlayPermission() }
    }

    override fun onPause() {
        activityInForeground = false
        super.onPause()
    }

    override fun onDestroy() {
        activityInForeground = false
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
        jarvis.stop()
        voiceSession = false
        listenAfterSpeech = false

        if (receiverRegistered) {
            try {
                unregisterReceiver(wakeReceiver)
            } catch (_: Exception) {
            }
        }

        ttsReady = false
        tts?.stop()
        tts?.shutdown()
        tts = null

        if (wakeEnabled) {
            wakeConversation = false
            resumeWakeAfterSpeech = false
            WakeWordService.resume(this)
        }

        super.onDestroy()
    }
}
