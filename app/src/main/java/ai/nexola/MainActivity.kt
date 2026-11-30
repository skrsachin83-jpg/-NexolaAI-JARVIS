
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
import android.util.Xml
import android.app.AlertDialog
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Button
import android.widget.TextView
import android.widget.Spinner
import android.widget.ArrayAdapter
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
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.Calendar
import java.util.Date
import java.text.SimpleDateFormat
import java.net.URLEncoder
import org.xmlpull.v1.XmlPullParser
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
        private const val REQUEST_SCHEDULE_NOTIFICATIONS = 706
        private const val REQUEST_SAVE_IMAGE = 707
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

    private var homeView: JarvisHomeView? = null
    private var chatView: JarvisChatView? = null
    private var voiceView: JarvisVoiceView? = null
    private var visionView: JarvisVisionView? = null
    private var toolsView: JarvisToolsView? = null
    private var moreView: JarvisMoreView? = null
    private var chargingDeskView: ChargingDeskView? = null
    private var deskModeActive = false
    private var deskDismissedForChargeSession = false
    private var previousDeskScreen = "HOME"
    private var originalDeskBrightness = -1f
    private var originalDeskSystemUi = 0
    private var powerReceiverRegistered = false

    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var ttsReady = false
    @Volatile private var isSending = false
    private var wakeEnabled = false
    private var voiceSession = false
    private var wakeConversation = false
    private var listenAfterSpeech = false
    private var receiverRegistered = false
    private var resumeWakeAfterSpeech = false
    private var wakeSpeechStarted = false
    private var wakeGreetingRunnable: Runnable? = null
    private var pendingScheduledCommand: String? = null
    private var generatedImageToSave: Uri? = null
    private val speechHandler = Handler(Looper.getMainLooper())
    private var speechRetryCount = 0
    private var batteryReceiverRegistered = false
    private var bootSequenceCompleted = false
    private var pendingBootSpeech = false
    private var moodOverrideUntil = 0L
    private var moodRestoreRunnable: Runnable? = null

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateAmbientMood()
            updateDeskBattery(intent)
        }
    }

    private val powerStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    deskDismissedForChargeSession = false
                    prefs.edit().putBoolean("desk_dismissed_this_charge", false).apply()
                    maybeEnterChargingDesk()
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    deskDismissedForChargeSession = false
                    prefs.edit().putBoolean("desk_dismissed_this_charge", false).apply()
                    exitChargingDesk(false)
                }
                Intent.ACTION_SCREEN_OFF -> exitChargingDesk(false)
                Intent.ACTION_SCREEN_ON -> maybeEnterChargingDesk()
            }
        }
    }
    private val recognitionCueStreams = intArrayOf(
        AudioManager.STREAM_SYSTEM,
        AudioManager.STREAM_NOTIFICATION,
        AudioManager.STREAM_MUSIC
    )
    private var savedRecognitionVolumes: Map<Int, Int>? = null
    private var recognitionVolumeRestore: Runnable? = null
    @Volatile private var activityResumed = false
    @Volatile private var pendingWakeActivation = false
    @Volatile private var stopResumePending = false
    @Volatile private var ttsInterruptListening = false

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
        NexulaTheme.applyTo(this)

        smartCore = SmartCore(this)
        phoneControl = PhoneControl(this)
        appDiscovery = AppDiscovery(this)
        deviceActions = NexulaDeviceActions(this, appDiscovery, phoneControl)

        tts = TextToSpeech(this, this)

        wakeEnabled = prefs.getBoolean("wake_enabled", false)

        buildInterface()
        registerWakeReceiver()
        registerBatteryReceiver()
        registerPowerStateReceiver()
        deskDismissedForChargeSession = prefs.getBoolean("desk_dismissed_this_charge", false)
        updateAmbientMood()

        if (prefs.getBoolean("boot_sequence_enabled", true)) {
            startSystemBootSequence()
        }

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

                override fun onCoreTapped() {
                    if (voiceSession || wakeConversation) stopVoiceSession() else startVoiceSession()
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
                    if (voiceSession || wakeConversation) {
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

                override fun onGenerateImage(prompt: String) {
                    generateImage(prompt)
                }

                override fun onSaveGeneratedImage(uri: Uri) {
                    saveGeneratedImage(uri)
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

    private var currentScreen = "HOME"

    private fun showScreen(destination: String) {
        val key = destination.uppercase(Locale.ROOT)
        val screen = when (key) {
            "HOME" -> homeView
            "CHAT" -> chatView
            "VOICE" -> voiceView
            "VISION" -> visionView
            "TOOLS" -> toolsView
            "MORE" -> moreView
            else -> homeView
        } ?: homeView ?: return

        currentScreen = if (key in setOf("HOME", "CHAT", "VOICE", "VISION", "TOOLS", "MORE")) key else "HOME"
        root.removeAllViews()

        if (currentScreen == "HOME") {
            root.addView(
                screen,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            return
        }

        // Every feature screen gets a consistent JARVIS header and navigation,
        // so users are never trapped inside Chat, Voice, Vision, Tools or More.
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(NexulaTheme.BACKGROUND)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(
                NexulaTheme.dp(this@MainActivity, 12f),
                NexulaTheme.dp(this@MainActivity, 6f),
                NexulaTheme.dp(this@MainActivity, 12f),
                NexulaTheme.dp(this@MainActivity, 6f)
            )
            background = NexulaTheme.panelBackground(this@MainActivity)
        }

        val back = TextView(this).apply {
            text = "‹ HOME"
            textSize = 11f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(NexulaTheme.CYAN_BRIGHT)
            gravity = android.view.Gravity.CENTER
            setPadding(
                NexulaTheme.dp(this@MainActivity, 10f),
                NexulaTheme.dp(this@MainActivity, 10f),
                NexulaTheme.dp(this@MainActivity, 10f),
                NexulaTheme.dp(this@MainActivity, 10f)
            )
            setOnClickListener { showScreen("HOME") }
        }
        header.addView(back)

        val title = TextView(this).apply {
            text = "N·E·X·U·L·A  /  $currentScreen"
            textSize = 12f
            letterSpacing = 0.08f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(NexulaTheme.CYAN_BRIGHT)
            gravity = android.view.Gravity.CENTER
        }
        header.addView(
            title,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        shell.addView(
            header,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        val screenContent: android.view.View = if (currentScreen == "VISION") {
            android.widget.ScrollView(this).apply {
                isFillViewport = true
                overScrollMode = android.view.View.OVER_SCROLL_NEVER
                addView(
                    screen,
                    android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
                    )
                )
            }
        } else {
            screen
        }

        shell.addView(
            screenContent,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        shell.addView(
            createGlobalNavigation(currentScreen),
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                NexulaTheme.dp(this, 54f)
            )
        )

        root.addView(
            shell,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun createGlobalNavigation(active: String): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
            setPadding(
                NexulaTheme.dp(this@MainActivity, 4f),
                NexulaTheme.dp(this@MainActivity, 3f),
                NexulaTheme.dp(this@MainActivity, 4f),
                NexulaTheme.dp(this@MainActivity, 3f)
            )
            background = NexulaTheme.panelBackground(this@MainActivity)
        }

        listOf("HOME", "CHAT", "VOICE", "VISION", "TOOLS", "MORE").forEach { destination ->
            val selected = destination == active
            val item = TextView(this).apply {
                text = destination
                textSize = 9f
                letterSpacing = 0.01f
                gravity = android.view.Gravity.CENTER
                setTextColor(if (selected) NexulaTheme.CYAN_BRIGHT else NexulaTheme.TEXT_SECONDARY)
                background = NexulaTheme.actionButtonBackground(this@MainActivity, selected)
                setPadding(
                    NexulaTheme.dp(this@MainActivity, 1f),
                    NexulaTheme.dp(this@MainActivity, 8f),
                    NexulaTheme.dp(this@MainActivity, 1f),
                    NexulaTheme.dp(this@MainActivity, 8f)
                )
                setOnClickListener { showScreen(destination) }
            }
            bar.addView(
                item,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    marginStart = NexulaTheme.dp(this@MainActivity, 2f)
                    marginEnd = NexulaTheme.dp(this@MainActivity, 2f)
                }
            )
        }
        return bar
    }

    @Deprecated("Deprecated by Android; retained for compatibility")
    override fun onBackPressed() {
        if (deskModeActive) {
            exitChargingDesk(true)
            return
        }
        if (currentScreen != "HOME") {
            showScreen("HOME")
        } else {
            super.onBackPressed()
        }
    }

    private fun setReactorState(state: JarvisHUD.State) {
        homeView?.setHudState(state)
        voiceView?.setHudState(state)

        val orbState = when (state) {
            JarvisHUD.State.THINKING -> OrbView.OrbState.THINKING
            JarvisHUD.State.SPEAKING -> OrbView.OrbState.SPEAKING
            JarvisHUD.State.LISTENING,
            JarvisHUD.State.IDLE -> OrbView.OrbState.LISTENING
        }
        val ready = state == JarvisHUD.State.IDLE &&
            !(wakeEnabled && WakeWordService.state == WakeWordService.STATE_LISTENING)
        chatView?.setOrbState(orbState, ready)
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
            OverlayService.stop(this)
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
        if (started && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            showToast("दूसरे ऐप के ऊपर Nexula Orb दिखाने के लिए Overlay अनुमति दें।")
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                showToast("Settings में NexolaAI के लिए Appear on top अनुमति चालू करें।")
            }
        } else if (started && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(this)) {
            OverlayService.enable(this)
        }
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
        homeView?.setWakeStatus(state)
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
            setReactorState(JarvisHUD.State.IDLE)
            showToast("Wake Word बंद कर दिया गया: " + WakeWordService.message)
        }

        voiceView?.setVoiceStatus(message)

        if (state == WakeWordService.STATE_LISTENING &&
            !isSending && !voiceSession && !wakeConversation
        ) {
            setReactorState(JarvisHUD.State.LISTENING)
        } else if (state == WakeWordService.STATE_OFF &&
            !isSending && !voiceSession && !wakeConversation
        ) {
            chatView?.setOrbState(OrbView.OrbState.LISTENING, true)
        }
    }

    private fun onWakeDetected() {
        if (!wakeEnabled) return
        if (deskModeActive) exitChargingDesk(userDismissed = false)
        if (activityResumed) {
            OverlayService.hide(this)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(this)) {
            try { OverlayService.show(this) } catch (_: Exception) {}
        }
        if (!activityResumed) {
            pendingWakeActivation = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(this)) {
                try { OverlayService.show(this) } catch (_: Exception) {}
            }
            prefs.edit().putBoolean("pending_wake_activation", true).apply()
            homeView?.setWakeWordEnabled(true)
            return
        }
        pendingWakeActivation = false
        prefs.edit().putBoolean("pending_wake_activation", false).apply()
        wakeConversation = true
        voiceSession = false
        // A wake-word interaction is one command: after the reply, return to local wake detection.
        resumeWakeAfterSpeech = true
        listenAfterSpeech = true
        speechRetryCount = 0
        showScreen("VOICE")
        voiceView?.setListening(false)
        // Speak only after an explicit wake-word event; never greet on app launch.
        val greeting = "Welcome Sir, Nexula is online."

        voiceView?.setVoiceStatus("SPEAKING")
        setReactorState(JarvisHUD.State.SPEAKING)
        voiceView?.addTranscript("Nexula", greeting, false)

        // Speak first; the existing TTS completion callback starts speech recognition.
        // This prevents Nexula from transcribing its own greeting as the user's command.
        listenAfterSpeech = true
        speakText(greeting)
    }

    // CHAT

    private fun sendMessage(raw: String, allowLocalCommands: Boolean = true) {
        val message = raw.trim()

        if (message.isEmpty() || isSending) return

        chatView?.addMessage("You", message, true)
        voiceView?.addTranscript("Sir", message, true)

        if (allowLocalCommands) {
            if (handleHologramCommand(message)) return

            when (val voiceIntent = ai.nexola.jarvis.VoiceIntentRouter.route(message)) {
                is ai.nexola.jarvis.VoiceIntent.SwitchAvatar -> {
                    ai.nexola.jarvis.PersonalityAvatarStore.setAvatar(this, voiceIntent.avatar)
                    updateAmbientMood()
                    finishLocalReply(message, "${voiceIntent.avatar.displayName} मोड सक्रिय है, Sir। Personality और Avatar दोनों सेव कर दिए हैं।")
                    return
                }
                else -> Unit
            }

            if (isSystemCheckCommand(message)) {
                showSystemCheck()
                val report = ai.nexola.jarvis.SystemCheck.read(this)
                val temperature = if (report.tempC > 0) "${report.tempC}°C (बैटरी सेंसर)" else "उपलब्ध नहीं"
                val reply = "सिस्टम चेक पूरा। बैटरी ${report.battery} प्रतिशत, RAM उपयोग ${report.ramPct} प्रतिशत, स्टोरेज उपयोग ${report.storagePct} प्रतिशत, तापमान ${temperature}। " +
                    if (report.hot) "फोन गर्म है; कुछ देर भारी उपयोग रोकें।" else if (report.healthy) "मुख्य संकेतक सामान्य हैं।" else "कुछ संकेतकों पर ध्यान देने की जरूरत है।"
                finishLocalReply(message, reply)
                return
            }

            val protocolReply = handleProtocolCommand(message)
            if (protocolReply != null) {
                finishLocalReply(message, protocolReply)
                return
            }

            val imagePrompt = extractVoiceImagePrompt(message)
            if (imagePrompt != null) {
                if (imagePrompt.isBlank()) {
                    finishLocalReply(message, "Sir, किस तरह की image बनानी है? कृपया उसका वर्णन बताइए।")
                } else {
                    showScreen("VISION")
                    generateImage(imagePrompt, speakResult = true)
                }
                return
            }

            val scheduledReply = tryHandleScheduledCommand(message)
            if (scheduledReply != null) {
                finishLocalReply(message, scheduledReply)
                return
            }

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
        setReactorState(JarvisHUD.State.THINKING)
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
                setReactorState(JarvisHUD.State.IDLE)

                val success = !answer.startsWith("Connection Error:") &&
                    !answer.startsWith("API Error:")

                if (success) {
                    smartCore.saveTurn(message, answer)
                    if (isWittyReply(answer)) setTemporaryMood(OrbMood.WITTY, 6000L)
                    else updateAmbientMood()
                } else {
                    setTemporaryMood(OrbMood.SERIOUS, 6000L)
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

    private fun extractVoiceImagePrompt(message: String): String? {
        val normalized = message.trim()
        val lower = normalized.lowercase(Locale.ROOT)
        val markers = listOf(
            "generate an image of", "generate an image", "generate image of",
            "generate image", "create an image of", "create an image", "create image",
            "make an image of", "make an image", "generate a picture", "create a picture",
            "draw ", "image generate karo", "image generate kar do", "image banao",
            "image bana do", "image bana", "picture banao", "tasveer banao",
            "tasveer bana do", "tasveer bana", "ek tasveer banao", "एक तस्वीर बनाओ",
            "photo banao", "photo bana do", "चित्र बनाओ", "तस्वीर बनाओ",
            "इमेज बनाओ", "इमेज बना दो", "चित्र बना दो"
        )
        val match = markers.mapNotNull { marker ->
            val index = lower.indexOf(marker)
            if (index >= 0) index to marker else null
        }.minByOrNull { it.first } ?: return null
        return normalized.substring(match.first + match.second.length)
            .trim().trimStart(':', '-', ',', ' ')
    }

    private fun tryHandleScheduledCommand(message: String): String? {
        val q = message.trim()
        val lower = q.lowercase(Locale.ROOT)
        val scheduleIntent = listOf(
            "remind me", "reminder", "yaad dilana", "याद दिलाना",
            "bhej dena", "भेज देना", "bhej do", "भेज दो", "bhejna hai", "भेजना है", "send later", "send at", "send message", "schedule a message", "schedule"
        ).any { lower.contains(it) }
        if (!scheduleIntent) return null

        var normalized = q.map { ch ->
            if (ch in '०'..'९') ('0'.code + (ch.code - '०'.code)).toChar() else ch
        }.joinToString("")
        val hindiNumbers = mapOf(
            "बारह" to "12", "ग्यारह" to "11", "दस" to "10", "नौ" to "9",
            "आठ" to "8", "सात" to "7", "छह" to "6", "पाँच" to "5",
            "पांच" to "5", "चार" to "4", "तीन" to "3", "दो" to "2", "एक" to "1"
        )
        hindiNumbers.forEach { (word, number) ->
            normalized = normalized.replace(Regex(word), number)
        }
        val timeMatch = Regex("""(?i)(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\s*(?:baje|बजे)?""")
            .find(normalized) ?: return null
        val hourValue = timeMatch.groupValues[1].toIntOrNull() ?: return null
        val minute = timeMatch.groupValues[2].toIntOrNull() ?: 0
        if (hourValue !in 1..24 || minute !in 0..59) return null

        val suffix = timeMatch.groupValues[3].lowercase(Locale.ROOT)
        val hour = when {
            suffix == "pm" && hourValue in 1..11 -> hourValue + 12
            suffix == "am" && hourValue == 12 -> 0
            suffix.isNotBlank() -> hourValue % 24
            lower.contains("subah") || lower.contains("सुबह") || lower.contains("morning") -> if (hourValue == 12) 0 else hourValue
            lower.contains("raat") || lower.contains("रात") || lower.contains("shaam") || lower.contains("शाम") || lower.contains("evening") -> if (hourValue in 1..11) hourValue + 12 else hourValue % 24
            hourValue in 1..12 -> if (hourValue == 12) 12 else hourValue + 12
            else -> hourValue
        }

        val whatsapp = listOf("whatsapp", "व्हाट्सएप", "व्हाट्सऐप").any { lower.contains(it) }
        var recipient = ""
        var whatsappText = ""
        if (whatsapp) {
            val match = Regex(
                """(?is)(?:whatsapp|व्हाट्सएप|व्हाट्सऐप).*?(?:pe|par|पर|में)\s+(.+?)\s+(?:ko|को)\s+(.+?)\s+(?:likh\s+ke\s+)?(?:bhej|भेज|send)"""
            ).find(q)
            if (match == null) {
                return "Sir, WhatsApp message schedule करने के लिए इस तरह बोलें: '4 बजे WhatsApp पर Sachin को Happy Birthday भेज देना।'"
            }
            recipient = match.groupValues[1].trim()
            whatsappText = match.groupValues[2].trim()
                .replace(Regex("(?i)^(?:message|msg)\\s+"), "")
                .trim()
            if (whatsappText.isBlank()) return "Sir, WhatsApp पर कौन-सा message भेजना है?"
        }

        val calendar = Calendar.getInstance()
        calendar.set(Calendar.HOUR_OF_DAY, hour)
        calendar.set(Calendar.MINUTE, minute)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        val tomorrow = lower.contains("tomorrow") || lower.contains("kal") || lower.contains("कल")
        if (tomorrow || calendar.timeInMillis <= System.currentTimeMillis()) {
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }

        val title = if (whatsapp) "WhatsApp message for $recipient" else
            q.replace(timeMatch.value, "").replace(Regex("(?i)\\b(at|on|remind me|reminder|baje|schedule|yaad dilana)\\b"), "").trim()
                .ifBlank { "Your scheduled reminder" }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingScheduledCommand = message
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_SCHEDULE_NOTIFICATIONS)
            return "Sir, scheduled reminder की notification दिखाने के लिए Android notification permission माँगी है। Allow करते ही task save हो जाएगा।"
        }
        val task = ScheduledTaskManager.schedule(this, title, calendar.timeInMillis, whatsappText)
        val timeLabel = ScheduledTaskManager.formatTime(task.triggerAt)
        val exactTiming = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            (getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager).canScheduleExactAlarms()
        return if (whatsapp) {
            "Sir, WhatsApp message schedule कर दिया है। $timeLabel पर notification आएगा.  Message: '$whatsappText'. उस समय notification से WhatsApp खुलेगा; recipient '$recipient' चुनकर Send दबाना होगा। Pending task समय आने पर list से अपने आप हट जाएगा।" + if (exactTiming) "" else " अधिक सटीक समय के लिए More → Precise Reminder Timing में exact alarm access allow करें।"
        } else {
            "Sir, reminder schedule कर दिया है: '$title' — $timeLabel. समय आने पर notification आएगा और task pending list से हट जाएगा।" + if (exactTiming) "" else " अधिक सटीक समय के लिए More → Precise Reminder Timing में exact alarm access allow करें।"
        }
    }

    private fun showScheduledTasks() {
        val tasks = ScheduledTaskManager.all(this)
        if (tasks.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Scheduled Tasks")
                .setMessage("अभी कोई pending task नहीं है। समय पूरा होने पर task इस सूची से अपने आप हट जाता है।")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val labels = tasks.map { task ->
            task.title + "\\n" + ScheduledTaskManager.formatTime(task.triggerAt) +
                if (task.whatsappText.isNotBlank()) "\\nMessage: " + task.whatsappText else ""
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Pending Scheduled Tasks")
            .setItems(labels) { _, index ->
                val selected = tasks[index]
                AlertDialog.Builder(this)
                    .setTitle("Cancel scheduled task?")
                    .setMessage(selected.title)
                    .setNegativeButton("Keep", null)
                    .setPositiveButton("Cancel task") { _, _ ->
                        ScheduledTaskManager.cancel(this, selected.id)
                        showScheduledTasks()
                    }
                    .show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun handleProtocolCommand(message: String): String? {
        val q = message.trim().lowercase(Locale.ROOT)
        if (q.contains("नया प्रोटोकॉल") || q.contains("new protocol") || q.contains("create protocol")) {
            createCustomProtocol()
            return "कस्टम प्रोटोकॉल सेटअप खुल गया है, Sir।"
        }

        val customNames = prefs.getStringSet("custom_protocol_names", emptySet()) ?: emptySet()
        val custom = customNames.firstOrNull { q.contains(it.lowercase(Locale.ROOT)) }
        if (custom != null && (q.contains("प्रोटोकॉल") || q.contains("protocol") || q == custom.lowercase(Locale.ROOT))) {
            val actions = prefs.getString("custom_protocol_$custom", "").orEmpty()
                .split(",").filter { it.isNotBlank() }
            return runProtocolActions(custom, actions)
        }

        return when {
            q.contains("वर्क प्रोटोकॉल") || q.contains("work protocol") -> runProtocolActions(
                "वर्क", listOf("SILENT", "TASKS", "MUSIC")
            )
            q.contains("सोने का प्रोटोकॉल") || q.contains("स्लीप प्रोटोकॉल") || q.contains("sleep protocol") -> runProtocolActions(
                "सोने का", listOf("ALARM", "SUMMARY", "DIM")
            )
            q.contains("ड्राइविंग प्रोटोकॉल") || q.contains("driving protocol") -> runProtocolActions(
                "ड्राइविंग", listOf("MAPS", "HANDSFREE", "READ_MESSAGES")
            )
            else -> null
        }
    }

    private fun runProtocolActions(name: String, actions: List<String>): String {
        val completed = mutableListOf<String>()
        val pending = mutableListOf<String>()
        for (action in actions) {
            try {
                when (action) {
                    "SILENT" -> {
                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
                        if (Build.VERSION.SDK_INT < 23) {
                            pending += "इस Android version पर DND protocol उपलब्ध नहीं है"
                        } else if (!nm.isNotificationPolicyAccessGranted) {
                            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                            pending += "Silent mode के लिए Do Not Disturb access चाहिए"
                        } else {
                            nm.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_NONE)
                            completed += "Silent mode"
                        }
                    }
                    "TASKS" -> { showScheduledTasks(); completed += "काम की सूची" }
                    "MUSIC" -> {
                        startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC))
                        completed += "Music app"
                    }
                    "ALARM" -> {
                        startActivity(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_MESSAGE, "Nexula wake-up alarm"))
                        completed += "Alarm setup"
                    }
                    "SUMMARY" -> { showTomorrowSummary(); completed += "कल की तैयारी का सारांश" }
                    "DIM" -> {
                        val attrs = window.attributes
                        attrs.screenBrightness = 0.08f
                        window.attributes = attrs
                        completed += "Nexula screen dim"
                    }
                    "MAPS" -> {
                        val map = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=nearby"))
                        map.setPackage("com.google.android.apps.maps")
                        startActivity(map)
                        completed += "Maps"
                    }
                    "HANDSFREE" -> {
                        voiceSession = true
                        showScreen("VOICE")
                        startSpeech()
                        completed += "Nexula hands-free voice session"
                    }
                    "READ_MESSAGES" -> {
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        pending += "Messages पढ़ने के लिए Notification access सेट करना बाकी है"
                    }
                }
            } catch (_: Exception) {
                pending += when (action) {
                    "MUSIC" -> "Music app उपलब्ध नहीं"
                    "MAPS" -> "Maps app उपलब्ध नहीं"
                    else -> "${action} action शुरू नहीं हो सका"
                }
            }
        }
        val done = if (completed.isEmpty()) "अभी कोई action पूरा नहीं हुआ" else "शुरू: " + completed.joinToString(", ")
        val waiting = if (pending.isEmpty()) "" else "। अनुमति/सेटअप बाकी: " + pending.joinToString(", ")
        return "${name} प्रोटोकॉल सक्रिय। ${done}${waiting}।"
    }

    private fun createCustomProtocol() {
        val input = android.widget.EditText(this).apply {
            hint = "उदाहरण: Study"
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("नया प्रोटोकॉल बनाओ")
            .setMessage("प्रोटोकॉल का नाम लिखें। अगली स्क्रीन पर actions चुनें।")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Next") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) {
                    showToast("पहले प्रोटोकॉल का नाम लिखें।")
                    return@setPositiveButton
                }
                val labels = arrayOf("Silent / DND", "काम की सूची", "Music", "Alarm setup", "कल की तैयारी का सारांश", "Screen dim", "Maps", "Hands-free voice", "Messages पढ़ने की अनुमति")
                val codes = arrayOf("SILENT", "TASKS", "MUSIC", "ALARM", "SUMMARY", "DIM", "MAPS", "HANDSFREE", "READ_MESSAGES")
                val checked = BooleanArray(labels.size)
                AlertDialog.Builder(this)
                    .setTitle("${name} · Actions")
                    .setMultiChoiceItems(labels, checked) { _, which, value -> checked[which] = value }
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Save") { _, _ ->
                        val selected = codes.filterIndexed { index, _ -> checked[index] }
                        if (selected.isEmpty()) {
                            showToast("कम से कम एक action चुनें।")
                        } else {
                            val names = (prefs.getStringSet("custom_protocol_names", emptySet()) ?: emptySet()).toMutableSet()
                            names += name
                            prefs.edit().putStringSet("custom_protocol_names", names)
                                .putString("custom_protocol_$name", selected.joinToString(",")).apply()
                            showToast("${name} प्रोटोकॉल सेव हो गया। बोलें: ${name} प्रोटोकॉल")
                        }
                    }
                    .show()
            }
            .show()
    }

    private fun isSystemCheckCommand(message: String): Boolean {
        val q = message.lowercase(Locale.ROOT)
        return listOf("सिस्टम चेक", "system check", "डायग्नोस्टिक", "diagnostic", "फोन का हाल", "फ़ोन का हाल")
            .any { q.contains(it) }
    }

    private fun showSystemCheck() {
        val report = ai.nexola.jarvis.SystemCheck.read(this)
        val temperature = if (report.tempC > 0) "${report.tempC}°C (बैटरी सेंसर)" else "उपलब्ध नहीं"
        val charging = if (report.charging) "चार्जिंग" else "चार्जिंग नहीं"
        val status = when {
            report.hot -> "चेतावनी: फोन का बैटरी तापमान अधिक है।"
            report.lowBattery -> "चेतावनी: बैटरी कम है।"
            report.healthy -> "मुख्य सिस्टम संकेतक सामान्य हैं।"
            else -> "कुछ सिस्टम संकेतकों पर ध्यान दें।"
        }
        val details = "बैटरी: ${report.battery}% · ${charging}\n" +
            "RAM उपयोग: ${report.ramPct}%\n" +
            "स्टोरेज उपयोग: ${report.storagePct}%\n" +
            "तापमान: ${temperature}\n\n${status}\n\nनोट: तापमान Android के battery sensor से लिया गया है; CPU तापमान हर फोन पर उपलब्ध नहीं होता।"
        AlertDialog.Builder(this)
            .setTitle("NEXULA · SYSTEM CHECK")
            .setMessage(details)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun showTomorrowSummary() {
        val history = smartCore.getHistory().takeLast(12)
        val tasks = ScheduledTaskManager.all(this)
        val notes = if (history.isEmpty()) {
            "हाल की बातचीत उपलब्ध नहीं है।"
        } else {
            history.joinToString("\n\n") { (role, content) ->
                (if (role == "user") "Sir" else "Nexula") + ": " + content.take(280)
            }
        }
        val pending = if (tasks.isEmpty()) "कोई pending reminder नहीं है।" else tasks.joinToString("\n") {
            "• " + it.title + " — " + ScheduledTaskManager.formatTime(it.triggerAt)
        }
        AlertDialog.Builder(this)
            .setTitle("कल की तैयारी · Summary")
            .setMessage("हाल की बातचीत:\n$notes\n\nPending reminders:\n$pending")
            .setPositiveButton("OK", null)
            .show()
    }

    private fun finishLocalReply(message: String, reply: String) {
        smartCore.saveTurn(message, reply)

        if (isWittyReply(reply)) {
            setTemporaryMood(OrbMood.WITTY, 6000L)
        } else if (isTaskCompletionReply(message, reply)) {
            setTemporaryMood(OrbMood.HAPPY, 6000L)
        } else {
            updateAmbientMood()
        }

        chatView?.addMessage("Nexula", reply, false)
        voiceView?.addTranscript("Nexula", reply, false)

        speakText(reply)
    }

    private fun finishConversationCycle() {
        // Manual Live Voice remains active; a wake-word interaction is one command only.
        if (voiceSession || wakeConversation) {
            startSpeech()
            return
        }
        if (wakeEnabled && resumeWakeAfterSpeech) {
            resumeWakeAfterSpeech = false
            WakeWordService.resume(this)
        }
    }

    private fun registerPowerStateReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(powerStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(powerStateReceiver, filter)
            }
            powerReceiverRegistered = true
        } catch (_: Exception) { powerReceiverRegistered = false }
    }

    private fun isChargingAndInteractive(): Boolean {
        val power = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        if (!power.isInteractive) return false
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun maybeEnterChargingDesk() {
        if (!activityResumed || deskModeActive || deskDismissedForChargeSession) return
        if (!prefs.getBoolean("charging_desk_enabled", false) || !isChargingAndInteractive()) return
        enterChargingDesk()
    }

    private fun enterChargingDesk() {
        if (deskModeActive || !activityResumed || !isChargingAndInteractive()) return
        previousDeskScreen = currentScreen
        deskModeActive = true
        originalDeskBrightness = window.attributes.screenBrightness
        originalDeskSystemUi = window.decorView.systemUiVisibility
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
            android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        window.attributes = window.attributes.apply { screenBrightness = if (hour >= 23 || hour < 5) 0.08f else -1f }
        chargingDeskView = ChargingDeskView(this).apply {
            setMood(OrbMood.NIGHT)
            setOnExit { exitChargingDesk(true) }
        }
        root.removeAllViews()
        root.addView(chargingDeskView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        updateDeskBattery(registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        loadDeskWeather()
    }

    private fun exitChargingDesk(userDismissed: Boolean) {
        if (!deskModeActive) return
        deskModeActive = false
        chargingDeskView?.stopClock()
        chargingDeskView = null
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = originalDeskSystemUi
        window.attributes = window.attributes.apply { screenBrightness = originalDeskBrightness }
        if (userDismissed && isChargingAndInteractive()) {
            deskDismissedForChargeSession = true
            prefs.edit().putBoolean("desk_dismissed_this_charge", true).apply()
        }
        showScreen(previousDeskScreen)
    }

    private fun updateDeskBattery(intent: Intent?) {
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        chargingDeskView?.updateBattery(percent, charging)
    }

    private fun loadDeskWeather() {
        val city = prefs.getString("weather_city", null)
        if (city.isNullOrBlank()) {
            chargingDeskView?.updateWeather("WEATHER", "More → Weather Location में शहर सेट करें")
            return
        }
        chargingDeskView?.updateWeather("WEATHER • $city", "मौसम प्राप्त हो रहा है…")
        thread {
            val result = try {
                val encoded = URLEncoder.encode(city, "UTF-8")
                val geo = JSONObject(readWebText("https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=hi&format=json"))
                val places = geo.optJSONArray("results") ?: throw IllegalStateException("City not found")
                if (places.length() == 0) throw IllegalStateException("City not found")
                val place = places.getJSONObject(0)
                val lat = place.getDouble("latitude")
                val lon = place.getDouble("longitude")
                val name = place.optString("name", city)
                val current = JSONObject(readWebText("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,weather_code&timezone=auto")).getJSONObject("current")
                val temp = current.optDouble("temperature_2m")
                val humidity = current.optInt("relative_humidity_2m")
                val condition = weatherDescription(current.optInt("weather_code"))
                "$name • ${"%.1f".format(Locale.US, temp)}°C\n$condition • Humidity $humidity%"
            } catch (error: Exception) { "मौसम उपलब्ध नहीं: ${error.message ?: "Network error"}" }
            runOnUiThread { chargingDeskView?.updateWeather("WEATHER • $city", result) }
        }
    }

    private fun toggleChargingDesk() {
        val enabled = !prefs.getBoolean("charging_desk_enabled", false)
        prefs.edit().putBoolean("charging_desk_enabled", enabled).apply()
        if (enabled) {
            deskDismissedForChargeSession = false
            prefs.edit().putBoolean("desk_dismissed_this_charge", false).apply()
            maybeEnterChargingDesk()
            showToast("Charging Desk Mode चालू है। फोन चार्ज और स्क्रीन ON होने पर खुलेगा।")
        } else {
            exitChargingDesk(false)
            showToast("Charging Desk Mode बंद है।")
        }
    }

    private fun toggleShakeWake() {
        val enabled = !prefs.getBoolean("shake_wake_enabled", false)
        if (enabled && !wakeEnabled) {
            AlertDialog.Builder(this).setTitle("Wake Word पहले चालू करें")
                .setMessage("Shake-to-Wake, Nexula की मौजूदा foreground Wake Word service के साथ चलता है। पहले Wake Word ON करें; इससे background mic permission और persistent notification बनी रहती है।")
                .setPositiveButton("Wake Word Settings") { _, _ -> showScreen("HOME") }
                .setNegativeButton("Cancel", null).show()
            return
        }
        prefs.edit().putBoolean("shake_wake_enabled", enabled).apply()
        WakeWordService.configureShakeWake(this)
        showToast(if (enabled) "Shake-to-Wake चालू है: 1.2 सेकंड में दो firm shakes।" else "Shake-to-Wake बंद है।")
    }

    private fun showShakeSensitivity() {
        val slider = SeekBar(this).apply { max = 4; progress = prefs.getInt("shake_sensitivity", 3).coerceIn(1, 5) - 1 }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 8, 28, 4)
            addView(TextView(this@MainActivity).apply { text = "कम = हल्का shake detect होगा • ज्यादा = जोर से shake करें"; setTextColor(NexulaTheme.TEXT_PRIMARY); textSize = 13f })
            addView(slider)
        }
        AlertDialog.Builder(this).setTitle("Shake sensitivity")
            .setView(content).setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val value = slider.progress + 1
                prefs.edit().putInt("shake_sensitivity", value).apply()
                WakeWordService.configureShakeWake(this)
                showToast("Shake sensitivity $value/5 सेव हो गई।")
            }.show()
    }
    private fun registerBatteryReceiver() {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(batteryReceiver, filter)
            }
            batteryReceiverRegistered = true
        } catch (_: Exception) {
            batteryReceiverRegistered = false
        }
    }

    private fun ambientMood(): OrbMood {
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val percent = if (level >= 0 && scale > 0) (level * 100) / scale else 100
        if (percent < 15) return OrbMood.ALERT
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return if (hour >= 23 || hour < 5) OrbMood.NIGHT else OrbMood.CALM
    }

    private fun applyOrbMood(mood: OrbMood) {
        homeView?.setMood(mood)
        voiceView?.setMood(mood)
        chatView?.setOrbMood(mood)
    }

    private fun updateAmbientMood() {
        val ambient = ambientMood()
        if (ambient == OrbMood.ALERT) {
            moodOverrideUntil = 0L
            moodRestoreRunnable?.let { speechHandler.removeCallbacks(it) }
            applyOrbMood(OrbMood.ALERT)
            return
        }
        if (System.currentTimeMillis() < moodOverrideUntil) return
        applyOrbMood(ambient)
    }

    private fun setTemporaryMood(mood: OrbMood, durationMs: Long) {
        if (ambientMood() == OrbMood.ALERT) {
            applyOrbMood(OrbMood.ALERT)
            return
        }
        moodOverrideUntil = System.currentTimeMillis() + durationMs
        moodRestoreRunnable?.let { speechHandler.removeCallbacks(it) }
        applyOrbMood(mood)
        moodRestoreRunnable = Runnable {
            moodOverrideUntil = 0L
            updateAmbientMood()
        }
        speechHandler.postDelayed(moodRestoreRunnable!!, durationMs)
    }

    private fun isWittyReply(reply: String): Boolean {
        val value = reply.lowercase(Locale.ROOT)
        return listOf("😂", "🤣", "हाहा", "मजाक", "joke", "funny", "haha", "humor")
            .any { value.contains(it) }
    }

    private fun isTaskCompletionReply(message: String, reply: String): Boolean {
        val q = message.lowercase(Locale.ROOT)
        val a = reply.lowercase(Locale.ROOT)
        val actionIntent = listOf("open", "खोल", "बना", "save", "सेव", "set", "remind", "याद", "schedule", "भेज")
            .any { q.contains(it) }
        val completed = listOf("कर दिया", "खोल दिया", "बना दिया", "सेव कर", "saved", "created", "completed", "scheduled", "done", "successfully", "opened", "started", "हो गया")
            .any { a.contains(it) }
        return actionIntent && completed
    }

    private fun startSystemBootSequence() {
        bootSequenceCompleted = false
        pendingBootSpeech = false
        homeView?.startBootSequence {
            bootSequenceCompleted = true
            if (prefs.getBoolean("boot_sequence_enabled", true)) {
                if (ttsReady) speakBootGreeting() else pendingBootSpeech = true
            }
        }
    }

    private fun speakBootGreeting() {
        if (!prefs.getBoolean("boot_sequence_enabled", true) || !bootSequenceCompleted) return
        pendingBootSpeech = false
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val timeGreeting = when {
            hour < 12 -> "गुड मॉर्निंग सर।"
            hour < 17 -> "नमस्कार सर।"
            hour < 21 -> "शुभ संध्या सर।"
            else -> "देर हो गई है सर, बताइए।"
        }
        speakText("सिस्टम ऑनलाइन, सर। $timeGreeting")
    }

    private fun toggleBootSequence() {
        val enabled = !prefs.getBoolean("boot_sequence_enabled", true)
        prefs.edit().putBoolean("boot_sequence_enabled", enabled).apply()
        if (enabled) {
            startSystemBootSequence()
            showToast("Boot-up animation और system greeting चालू हैं।")
        } else {
            homeView?.cancelBootSequence()
            bootSequenceCompleted = false
            pendingBootSpeech = false
            tts?.stop()
            showToast("Boot-up animation और system greeting बंद हैं।")
        }
    }

    private fun showHologram(title: String, message: String) {
        homeView?.showHologram(title, message)
        voiceView?.showHologram(title, message)
    }

    private fun handleHologramCommand(message: String): Boolean {
        val q = message.lowercase(Locale.ROOT)
        return when {
            listOf("मौसम", "weather").any { q.contains(it) } -> {
                val cityFromCommand = Regex("(?:in|में|का)\\s+([\\p{L} .'-]{2,40})", RegexOption.IGNORE_CASE)
                    .find(message)?.groupValues?.getOrNull(1)?.trim()
                val city = cityFromCommand?.takeIf { it.isNotBlank() }
                    ?: prefs.getString("weather_city", null)
                if (city.isNullOrBlank()) promptWeatherCity() else fetchWeather(city, message)
                true
            }
            listOf("समय बताओ", "time", "date", "तारीख").any { q.contains(it) } -> {
                val time = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
                val date = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date())
                showHologram("TIME / DATE", "$time\\n$date")
                finishLocalReply(message, "अभी समय $time है, सर। आज $date है।")
                true
            }
            listOf("खबर", "समाचार", "news", "headline").any { q.contains(it) } -> {
                fetchTopHeadline(message)
                true
            }
            else -> false
        }
    }

    private fun promptWeatherCity() {
        val input = android.widget.EditText(this).apply {
            hint = "City name, e.g. Indore"
            setText(prefs.getString("weather_city", ""))
        }
        AlertDialog.Builder(this)
            .setTitle("Weather location")
            .setMessage("मौसम दिखाने के लिए अपना शहर लिखें। यह शहर आगे के मौसम अनुरोधों के लिए सेव रहेगा।")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val city = input.text.toString().trim()
                if (city.isNotBlank()) {
                    prefs.edit().putString("weather_city", city).apply()
                    fetchWeather(city, "मौसम बताओ")
                }
            }
            .show()
    }

    private fun fetchWeather(city: String, sourceMessage: String) {
        showHologram("WEATHER", "$city के मौसम की जानकारी प्राप्त कर रहा हूँ…")
        thread {
            val result = try {
                val encoded = URLEncoder.encode(city, "UTF-8")
                val geo = JSONObject(readWebText("https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=hi&format=json"))
                val places = geo.optJSONArray("results") ?: throw IllegalStateException("शहर नहीं मिला।")
                if (places.length() == 0) throw IllegalStateException("शहर नहीं मिला।")
                val place = places.getJSONObject(0)
                val latitude = place.getDouble("latitude")
                val longitude = place.getDouble("longitude")
                val placeName = place.optString("name", city)
                val forecast = JSONObject(readWebText(
                    "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m&timezone=auto"
                ))
                val current = forecast.getJSONObject("current")
                val temp = current.optDouble("temperature_2m")
                val feels = current.optDouble("apparent_temperature")
                val humidity = current.optInt("relative_humidity_2m")
                val wind = current.optDouble("wind_speed_10m")
                val code = current.optInt("weather_code")
                val description = weatherDescription(code)
                val panel = "$placeName: ${"%.1f".format(Locale.US, temp)}°C • $description\\nFeels ${"%.1f".format(Locale.US, feels)}°C • Humidity $humidity% • Wind ${"%.0f".format(Locale.US, wind)} km/h"
                panel to "सर, $placeName में अभी तापमान ${"%.1f".format(Locale.US, temp)} डिग्री है। $description। नमी $humidity प्रतिशत है।"
            } catch (error: Exception) {
                "मौसम उपलब्ध नहीं" to "मौसम की जानकारी नहीं मिल सकी: ${error.message ?: "Network error"}"
            }
            runOnUiThread {
                showHologram("WEATHER • $city", result.first)
                if (result.first == "मौसम उपलब्ध नहीं") setTemporaryMood(OrbMood.SERIOUS, 6000L)
                finishLocalReply(sourceMessage, result.second)
            }
        }
    }

    private fun weatherDescription(code: Int): String = when (code) {
        0 -> "साफ आसमान"
        1, 2 -> "आंशिक बादल"
        3 -> "बादल"
        45, 48 -> "कोहरा"
        51, 53, 55, 56, 57 -> "हल्की बूंदाबांदी"
        61, 63, 65, 66, 67 -> "बारिश"
        71, 73, 75, 77 -> "बर्फबारी"
        80, 81, 82 -> "बारिश की बौछार"
        85, 86 -> "बर्फ की बौछार"
        95, 96, 99 -> "गरज-चमक के साथ तूफान"
        else -> "मौसम की स्थिति उपलब्ध"
    }

    private fun fetchTopHeadline(sourceMessage: String) {
        showHologram("TOP HEADLINE", "ताज़ा खबरें प्राप्त कर रहा हूँ…")
        thread {
            val headline = try {
                val xml = readWebText("https://news.google.com/rss?hl=hi&gl=IN&ceid=IN:hi")
                val parser = Xml.newPullParser()
                parser.setInput(xml.reader())
                var inItem = false
                var inTitle = false
                var title: String? = null
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT && title == null) {
                    when (event) {
                        XmlPullParser.START_TAG -> when (parser.name) {
                            "item" -> inItem = true
                            "title" -> if (inItem) inTitle = true
                        }
                        XmlPullParser.TEXT -> if (inItem && inTitle) title = parser.text
                        XmlPullParser.END_TAG -> when (parser.name) {
                            "title" -> inTitle = false
                            "item" -> inItem = false
                        }
                    }
                    event = parser.next()
                }
                title?.trim()?.takeIf { it.isNotBlank() } ?: throw IllegalStateException("Headline नहीं मिली।")
            } catch (error: Exception) {
                "ताज़ा खबर नहीं मिल सकी: ${error.message ?: "Network error"}"
            }
            runOnUiThread {
                showHologram("TOP HEADLINE", headline)
                if (headline.startsWith("ताज़ा खबर नहीं")) setTemporaryMood(OrbMood.SERIOUS, 6000L)
                finishLocalReply(sourceMessage, headline)
            }
        }
    }

    private fun readWebText(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 12000
            connection.readTimeout = 15000
            connection.setRequestProperty("User-Agent", "NexulaAndroid/1.0")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    // CLOUD WORKER

    private fun getPersonalityInstruction(): String {
        return """
            You are Nexula, Sir's personal AI assistant.

            LANGUAGE:
            - Respond in the language used by the user.
            - Understand Hindi, English, Hinglish and other languages.
            - Use natural, easy-to-understand language.\n            - In voice replies, use a calm, measured, confident cadence. Avoid robotic filler, sound-effect words, and repeated greetings.\n            - Use short acknowledgements such as “जी Sir, सुन रहा हूँ” when beginning a live conversation; then listen without unnecessary commentary.
            - Address the user respectfully as Sir.

            PERSONALITY:
            ${when (ai.nexola.jarvis.PersonalityAvatarStore.current(this)) {
                "ULTRON" -> "Use the ULTRON speaking style: cool, concise and dryly sarcastic, but always safe, respectful and helpful. Never threaten or demean the user; drop humor for serious issues."
                "FRIDAY" -> "Use the FRIDAY speaking style: warm, quick, upbeat and lightly playful. Keep answers practical and respectful."
                "PROFESSIONAL" -> "Be formal, precise, analytical and businesslike. Prioritize structured, factual answers."
                "FRIENDLY" -> "Be warm, approachable and encouraging while staying useful and respectful."
                "WITTY" -> "Use subtle, intelligent humor when it fits. Never let jokes obscure accuracy or seriousness."
                "CONCISE" -> "Prefer the shortest complete answer. Avoid extra context unless the user asks or safety requires it."
                else -> "JARVIS-style: intelligent, professional, confident, warm and naturally conversational. Use restrained wit only when appropriate."
            }}
            - Use concise natural acknowledgements such as “जी Sir” only when appropriate; do not repeat “Sir” in every sentence.
            - After answering, smoothly invite the next request only when it feels natural. Do not repeatedly say “What else can I do for you?” after every answer.
            - In live voice, sound composed and attentive; never overdramatic.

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
                prefs.edit()
                    .putString("conversationId", it)
                    .apply()
            }

        val messages = smartCore.buildMessages(
            getPersonalityInstruction(),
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
        wakeGreetingRunnable?.let { speechHandler.removeCallbacks(it) }
        wakeGreetingRunnable = null
        resumeWakeAfterSpeech = wakeEnabled
        voiceSession = true
        wakeConversation = false
        speechRetryCount = 0

        if (wakeEnabled) {
            WakeWordService.pause(this)
        }

        voiceView?.setVoiceStatus("VOICE SESSION ACTIVE")
        voiceView?.setListening(true)
        setReactorState(JarvisHUD.State.LISTENING)

        startSpeech()
    }

    private fun stopVoiceSession() {
        wakeGreetingRunnable?.let { speechHandler.removeCallbacks(it) }
        wakeGreetingRunnable = null
        resumeWakeAfterSpeech = false
        tts?.stop()
        disposeSpeechRecognizer()
        voiceSession = false
        wakeConversation = false
        listenAfterSpeech = false
        speechRetryCount = 0

        voiceView?.setListening(false)
        voiceView?.setVoiceStatus("VOICE SESSION STOPPED")
        setReactorState(JarvisHUD.State.IDLE)

        if (wakeEnabled) {
            WakeWordService.resume(this)
        }
    }

    private fun startSpeech() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceView?.setVoiceStatus("SPEECH RECOGNITION UNAVAILABLE")
            voiceSession = false
            wakeConversation = false
            listenAfterSpeech = false
            finishConversationCycle()
            return
        }

        try {
            disposeSpeechRecognizer()
            val recognizer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
            ) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            } else {
                SpeechRecognizer.createSpeechRecognizer(this)
            }
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    scheduleRecognitionCueRestore(250L)
                    runOnUiThread {
                        if (tts?.isSpeaking != true) {
                            voiceView?.setVoiceStatus("LISTENING")
                            voiceView?.setListening(true)
                            setReactorState(JarvisHUD.State.LISTENING)
                        }
                    }
                }

                override fun onBeginningOfSpeech() {
                    runOnUiThread {
                        voiceView?.setVoiceStatus("LISTENING")
                    }
                }

                override fun onRmsChanged(rmsdB: Float) {
                    val level = ((rmsdB + 2f) / 22f).coerceIn(0f, 1f)
                    runOnUiThread {
                        homeView?.setAudioLevel(level)
                        voiceView?.setAudioLevel(level)
                        chatView?.setOrbLevel(level)
                    }
                }
                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    muteRecognitionCueBriefly(900L)
                    runOnUiThread {
                        homeView?.setAudioLevel(0f)
                        voiceView?.setAudioLevel(0f)
                        chatView?.setOrbLevel(0f)
                        voiceView?.setVoiceStatus("PROCESSING VOICE")
                        setReactorState(JarvisHUD.State.THINKING)
                    }
                }

                override fun onError(error: Int) {
                    runOnUiThread {
                        muteRecognitionCueBriefly(900L)
                        disposeSpeechRecognizer()
                        wakeGreetingRunnable?.let { speechHandler.removeCallbacks(it) }
                        wakeGreetingRunnable = null
                        val keepListening = voiceSession || wakeConversation || ttsInterruptListening || (resumeWakeAfterSpeech && tts?.isSpeaking == true)
                        val recoverable = error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
                        if (keepListening && recoverable && speechRetryCount < 12) {
                            speechRetryCount++
                            voiceView?.setListening(true)
                            voiceView?.setVoiceStatus("RECONNECTING MICROPHONE…")
                            setReactorState(JarvisHUD.State.LISTENING)
                            speechHandler.postDelayed({
                                if (voiceSession || wakeConversation || ttsInterruptListening || (resumeWakeAfterSpeech && tts?.isSpeaking == true)) startSpeech()
                            }, 650L)
                        } else if (keepListening) {
                            voiceView?.setListening(false)
                            voiceView?.setVoiceStatus("VOICE INPUT ERROR ($error) — TAP CORE TO RETRY")
                            setReactorState(JarvisHUD.State.IDLE)
                            voiceSession = false
                            wakeConversation = false
                            if (wakeEnabled) WakeWordService.resume(this@MainActivity)
                            finishConversationCycle()
                        } else {
                            voiceView?.setListening(false)
                            voiceView?.setVoiceStatus("VOICE INPUT ERROR ($error)")
                            setReactorState(JarvisHUD.State.IDLE)
                            finishConversationCycle()
                        }
                    }
                }

                override fun onResults(results: Bundle?) {
                    val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    runOnUiThread {
                        muteRecognitionCueBriefly(900L)
                        disposeSpeechRecognizer()
                        wakeGreetingRunnable?.let { speechHandler.removeCallbacks(it) }
                        wakeGreetingRunnable = null
                        voiceView?.setListening(false)
                        val phrase = words?.firstOrNull()?.trim().orEmpty()
                        if (stopResumePending) {
                            resumeListeningAfterStopCommand()
                            return@runOnUiThread
                        }
                        if (isStopSpeechCommand(phrase) && (tts?.isSpeaking == true || ttsInterruptListening)) {
                                stopResumePending = true
                                tts?.stop()
                                voiceView?.setVoiceStatus("ठीक है सर, चुप हो गया।")
                                setReactorState(JarvisHUD.State.LISTENING)
                                wakeConversation = true
                                resumeWakeAfterSpeech = true
                                listenAfterSpeech = false
                                ttsInterruptListening = false
                            return@runOnUiThread
                        }
                        if (tts?.isSpeaking == true) {
                            // Ignore recognition of Nexula's own voice and keep the interrupt listener alive.
                            wakeConversation = true
                            resumeWakeAfterSpeech = true
                            startSpeech()
                            return@runOnUiThread
                        }
                        ttsInterruptListening = false
                        if (phrase.isNotBlank()) {
                            speechRetryCount = 0
                            // Wake-word mode accepts one command, then returns to local wake detection.
                            // Manual Live Voice remains continuous until Sir ends that session.
                            if (wakeConversation && !voiceSession) {
                                wakeConversation = false
                                listenAfterSpeech = false
                            } else {
                                listenAfterSpeech = voiceSession
                            }
                            sendMessage(phrase)
                        } else {
                            voiceView?.setVoiceStatus("Sir, आपकी आवाज़ साफ़ नहीं आई। फिर से बोलिए।")
                            if (voiceSession || wakeConversation) {
                                listenAfterSpeech = true
                                startSpeech()
                            } else {
                                setReactorState(JarvisHUD.State.IDLE)
                                finishConversationCycle()
                            }
                        }
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (ttsInterruptListening || tts?.isSpeaking == true) {
                        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull().orEmpty()
                        if (isStopSpeechCommand(partial)) {
                            runOnUiThread {
                                stopResumePending = true
                                wakeConversation = true
                                resumeWakeAfterSpeech = true
                                listenAfterSpeech = false
                                tts?.stop()
                                voiceView?.setVoiceStatus("ठीक है सर, चुप हो गया।")
                                setReactorState(JarvisHUD.State.LISTENING)
                            }
                        }
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val speechMode = prefs.getString("tts_language_mode", "AUTO") ?: "AUTO"
            val speechTag = when (speechMode) {
                "HI" -> "hi-IN"
                "EN" -> "en-IN"
                else -> Locale.getDefault().toLanguageTag()
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            muteRecognitionCueBriefly(2500L)
            recognizer.startListening(intent)
        } catch (error: Exception) {
            disposeSpeechRecognizer()
            voiceView?.setVoiceStatus("SPEECH RECOGNITION UNAVAILABLE")
            setReactorState(JarvisHUD.State.IDLE)
            voiceSession = false
            wakeConversation = false
            listenAfterSpeech = false
            finishConversationCycle()
        }
    }



    private fun resumeListeningAfterStopCommand() {
        if (!stopResumePending) return
        stopResumePending = false
        ttsInterruptListening = false
        voiceSession = false
        wakeConversation = true
        resumeWakeAfterSpeech = true
        listenAfterSpeech = false
        startSpeech()
    }

    private fun isStopSpeechCommand(value: String): Boolean {
        val text = value.lowercase(Locale.ROOT).replace(",", "").replace(".", "").trim()
        if (text.isBlank()) return false
        val normalized = text
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isBlank()) return false
        val phrases = listOf(
            "chup ho jao", "chup ho jaiye", "chup raho", "chup karo", "chup ho", "chup",
            "bas karo", "bas ab", "bas ho gaya", "ruk jao", "ruko", "bolna band karo", "bolna band",
            "awaz band karo", "awaaz band karo", "band ho jao", "band karo", "band kar do",
            "stop talking", "stop speaking", "stop it", "be quiet", "keep quiet", "shut up",
            "silence", "quiet", "cancel speech", "cancel", "mute", "enough", "stop",
            "चुप हो जाओ", "चुप हो जाइए", "चुप रहो", "चुप करो", "चुप हो", "चुप", "बस करो",
            "बस अब", "बस हो गया", "रुक जाओ", "रुको", "बंद हो", "अब बंद", "बोलना बंद करो", "बोलना बंद", "आवाज बंद करो",
            "आवाज़ बंद करो", "बंद हो जाओ", "बंद करो", "बंद कर दो", "शांत हो जाओ", "शांत रहो", "रोक दो"
        )
        if (phrases.any { normalized == it || normalized.contains(it) }) return true
        return normalized in setOf("बस", "bas", "चुप", "chup", "stop", "रुक", "रोक")
    }

    private fun muteRecognitionCueBriefly(durationMs: Long) {
        try {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (savedRecognitionVolumes == null) {
                savedRecognitionVolumes = recognitionCueStreams.associateWith { stream ->
                    audio.getStreamVolume(stream)
                }
            }
            recognitionCueStreams.forEach { stream ->
                audio.setStreamVolume(stream, 0, 0)
            }
            recognitionVolumeRestore?.let { speechHandler.removeCallbacks(it) }
            val restore = Runnable { restoreRecognitionCueVolumes() }
            recognitionVolumeRestore = restore
            speechHandler.postDelayed(restore, durationMs.coerceAtLeast(100L))
        } catch (_: Exception) {
            // Some OEM audio policies block volume changes; speech recognition still works.
            restoreRecognitionCueVolumes()
        }
    }

    private fun scheduleRecognitionCueRestore(delayMs: Long) {
        recognitionVolumeRestore?.let { speechHandler.removeCallbacks(it) }
        val restore = Runnable { restoreRecognitionCueVolumes() }
        recognitionVolumeRestore = restore
        speechHandler.postDelayed(restore, delayMs.coerceAtLeast(0L))
    }

    private fun restoreRecognitionCueVolumes() {
        recognitionVolumeRestore?.let { speechHandler.removeCallbacks(it) }
        recognitionVolumeRestore = null
        val saved = savedRecognitionVolumes ?: return
        try {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            saved.forEach { (stream, volume) ->
                audio.setStreamVolume(stream, volume, 0)
            }
        } catch (_: Exception) {
            // Never keep a stale snapshot if the device rejects a restore operation.
        } finally {
            savedRecognitionVolumes = null
        }
    }

    private fun disposeSpeechRecognizer() {
        val recognizer = speechRecognizer
        speechRecognizer = null
        try { recognizer?.cancel() } catch (_: Exception) {}
        try { recognizer?.destroy() } catch (_: Exception) {}
    }

    @Deprecated("Deprecated by Android; retained for compatibility")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        when (requestCode) {
            REQUEST_SAVE_IMAGE -> {
                val destination = data?.data
                val source = generatedImageToSave
                generatedImageToSave = null
                if (resultCode == RESULT_OK && destination != null && source != null) {
                    thread {
                        val saved = try {
                            contentResolver.openInputStream(source)?.use { input ->
                                contentResolver.openOutputStream(destination)?.use { output ->
                                    input.copyTo(output)
                                } ?: throw IllegalStateException("Save destination नहीं खुली।")
                            } ?: throw IllegalStateException("Generated image नहीं पढ़ी जा सकी।")
                            true
                        } catch (_: Exception) { false }
                        runOnUiThread {
                            showToast(if (saved) "Generated image सेव हो गई।" else "Image सेव नहीं हो सकी।")
                        }
                    }
                }
            }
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
                            val capturedUri = Uri.fromFile(file)
                            visionView?.setImageUri(capturedUri)
                            visionView?.setAnalysisEnabled(true)
                            analyzeImage(
                                capturedUri,
                                "Scan this camera image carefully. Read all clearly visible text (OCR), identify the main objects and scene, describe important details, and mention anything that is uncertain."
                            )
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
        // JARVIS-style delivery: measured pace with a restrained pitch adjustment.
        // Voice quality and gender still depend on voices installed by Android.
        tts?.setSpeechRate(prefs.getFloat("tts_rate", 0.92f).coerceIn(0.5f, 2f))
        tts?.setPitch(prefs.getFloat("tts_pitch", 0.95f).coerceIn(0.5f, 2f))

        var result = tts?.setLanguage(language)
        if (
            result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            result = tts?.setLanguage(Locale.getDefault())
        }

        // Prefer an installed voice explicitly labelled male, if the engine exposes one.
        val desiredLanguage = if (
            result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED
        ) Locale.getDefault().language else language.language
        val preferredVoiceName = prefs.getString("tts_voice_name", null)
        val preferredVoice = tts?.voices?.firstOrNull {
            it.name == preferredVoiceName && it.locale.language == desiredLanguage
        }
        val maleVoice = tts?.voices
            ?.filter { it.locale.language == desiredLanguage }
            ?.firstOrNull {
                val voiceName = it.name.lowercase(Locale.ROOT)
                voiceName.contains("male") && !voiceName.contains("female")
            }
        when {
            preferredVoice != null -> tts?.voice = preferredVoice
            maleVoice != null -> tts?.voice = maleVoice
        }

        if (wakeEnabled &&
            WakeWordService.state != WakeWordService.STATE_OFF &&
            WakeWordService.state != WakeWordService.STATE_PAUSED
        ) {
            WakeWordService.pause(this)
            resumeWakeAfterSpeech = true
        }

        setReactorState(JarvisHUD.State.SPEAKING)
        voiceView?.setVoiceStatus("NEXULA SPEAKING")

        // Start recognition before TTS playback; some Android engines miss speech if
        // the recognizer is created only after the speaker has already started.
        if (wakeEnabled && resumeWakeAfterSpeech) {
            ttsInterruptListening = true
            startSpeech()
            speechHandler.postDelayed({
                if (ttsInterruptListening && ttsReady) {
                    tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, "nexula_reply")
                }
            }, 650L)
        } else {
            tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, "nexula_reply")
        }
    }

    private fun configureTtsListener() {
        tts?.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    runOnUiThread {
                        setReactorState(JarvisHUD.State.SPEAKING)
                    }
                }

                override fun onDone(utteranceId: String?) {
                    runOnUiThread {
                        if (utteranceId == "nexula_voice_preview") return@runOnUiThread
                        setReactorState(JarvisHUD.State.IDLE)

                        OverlayService.hide(this@MainActivity)
                        if (stopResumePending) {
                            // Wait for the recognizer's final result to consume the stop command.
                            // Resuming here can race onResults and send "stop" to the AI as a new request.
                        } else if (listenAfterSpeech) {
                            listenAfterSpeech = false
                            if (speechRecognizer == null) startSpeech()
                        } else {
                            finishConversationCycle()
                        }
                    }
                }

                @Deprecated("Deprecated by Android")
                override fun onError(utteranceId: String?) {
                    runOnUiThread {
                        if (utteranceId == "nexula_voice_preview") return@runOnUiThread
                        if (listenAfterSpeech || voiceSession || wakeConversation) {
                            setReactorState(JarvisHUD.State.LISTENING)
                            listenAfterSpeech = false
                            startSpeech()
                        } else {
                            setReactorState(JarvisHUD.State.IDLE)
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

            tts?.setSpeechRate(0.92f)
            tts?.setPitch(0.95f)

            configureTtsListener()
            if (pendingBootSpeech && prefs.getBoolean("boot_sequence_enabled", true)) {
                speakBootGreeting()
            }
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
            "SCHEDULED_TASKS" -> showScheduledTasks()
            "WAKE_WORD" -> showScreen("HOME")
            "BACKGROUND_RELIABILITY" -> showBackgroundReliabilitySettings()
            "WAKE_TEST" -> startActivity(Intent(this, WakeTestActivity::class.java))
            "VOICE_SETTINGS" -> showVoiceSettings()
            else -> showToast("यह tool अभी उपलब्ध नहीं है।")
        }
    }

    private fun handleMoreOption(option: String) {
        when (option) {
            "WAKE_WORD" -> showScreen("HOME")

            "VOICE_SETTINGS" -> showVoiceSettings()
            "BOOT_UP" -> toggleBootSequence()
            "CHARGING_DESK" -> toggleChargingDesk()
            "SHAKE_WAKE" -> toggleShakeWake()
            "SHAKE_SENSITIVITY" -> showShakeSensitivity()
            "WEATHER_LOCATION" -> promptWeatherCity()
            "SOUND_SETTINGS" -> {
                AlertDialog.Builder(this)
                    .setTitle("Speech recognition sound")
                    .setMessage(
                        "Nexula does not play a microphone-start beep itself. The tone can be generated by the Android/Samsung speech-recognition service when SpeechRecognizer starts. Android does not provide a reliable, cross-device mute switch for that service.\n\n" +
                        "To remove it completely, Nexula needs its own audio-capture and speech-to-text pipeline instead of the system recognizer. That change must be connected to a supported transcription backend and tested on this phone; this setting will not falsely claim the beep is muted."
                    )
                    .setPositiveButton("Voice settings") { _, _ -> showVoiceSettings() }
                    .setNegativeButton("Close", null)
                    .show()
            }

            "PROVIDER_STATUS" -> {
                showToast("Provider status के लिए Nexola Worker का /status endpoint उपलब्ध है।")
                openProviderStatus()
            }

            "CHAT_HISTORY" -> showChatHistory()
            "SCHEDULED_TASKS" -> showScheduledTasks()
            "WAKE_TEST" -> startActivity(Intent(this, WakeTestActivity::class.java))
            "BACKGROUND_RELIABILITY" -> showBackgroundReliabilitySettings()
            "EXACT_ALARM_SETTINGS" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    try {
                        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                    } catch (_: Exception) {
                        showToast("Android Settings में Nexula के Alarms & reminders access को allow करें।")
                    }
                } else showToast("इस Android version में exact alarm access की जरूरत नहीं है।")
            }
            "MEMORY_SETTINGS" -> showMemorySettings()
            "PERSONALITY" -> showPersonalitySettings()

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

    private fun showBackgroundReliabilitySettings() {
        val power = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val exempt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            power.isIgnoringBatteryOptimizations(packageName)
        } else true
        val wakeState = WakeWordService.state
        val details = buildString {
            append("Wake Word service: ").append(wakeState).append("\\n")
            append("Battery optimization exemption: ").append(if (exempt) "Allowed" else "Not allowed").append("\\n\\n")
            append("For more reliable listening while the screen is off, allow Nexula to run without battery optimization. Samsung phones may also have Sleeping apps / Deep sleeping apps restrictions in Device Care. Keep Wake Word ON and its persistent notification visible.\\n\\n")
            append("Android may still restrict microphone recognition while the app is in the background. When Nexula detects its wake word while locked, open the Nexula notification after unlocking to continue the conversation.")
        }
        AlertDialog.Builder(this)
            .setTitle("Background Listening")
            .setMessage(details)
            .setNeutralButton(if (exempt) "Battery settings" else "Allow background")
            { _, _ ->
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        val action = if (exempt) Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
                            else Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                        val intent = if (exempt) Intent(action)
                            else Intent(action, Uri.parse("package:$packageName"))
                        startActivity(intent)
                    }
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                }
            }
            .setPositiveButton("OK", null)
            .show()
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
        val builder = AlertDialog.Builder(this)
            .setTitle("Nexula Local Memory")
            .setNeutralButton("Clear all") { _, _ ->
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

        if (memories.isEmpty()) {
            builder.setMessage("अभी कोई saved memory नहीं है। Chat में 'याद रखना कि ...' कहकर कोई बात सेव करें।")
        } else {
            builder.setItems(memories.mapIndexed { index, value ->
                "${index + 1}. $value"
            }.toTypedArray()) { _, which ->
                AlertDialog.Builder(this)
                    .setTitle("Saved memory")
                    .setMessage(memories[which])
                    .setNegativeButton("Back") { _, _ -> showMemorySettings() }
                    .setNeutralButton("Delete") { _, _ ->
                        smartCore.removeMemory(which)
                        showToast("यह memory हटा दी गई।")
                        showMemorySettings()
                    }
                    .setPositiveButton("Close", null)
                    .show()
            }
        }
        builder.show()
    }

    private fun showPersonalitySettings() {
        val modes = arrayOf(
            "JARVIS — balanced, intelligent and composed",
            "ULTRON — cool, analytical and dryly witty",
            "FRIDAY — warm, quick and upbeat",
            "Professional — formal and analytical",
            "Friendly — warm and approachable",
            "Witty — subtle intelligent humor",
            "Concise — short, direct answers"
        )
        val keys = arrayOf("JARVIS", "ULTRON", "FRIDAY", "PROFESSIONAL", "FRIENDLY", "WITTY", "CONCISE")
        val current = ai.nexola.jarvis.PersonalityAvatarStore.current(this)
        val selected = keys.indexOf(current).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Nexula Personality / Avatar")
            .setSingleChoiceItems(modes, selected) { dialog, which ->
                ai.nexola.jarvis.PersonalityAvatarStore.set(this, keys[which])
                dialog.dismiss()
                showToast("Personality और Avatar: ${keys[which]}")
            }
            .setNegativeButton("Close", null)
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
            progress = ((prefs.getFloat("tts_rate", 0.92f) - 0.5f) * 10f).toInt().coerceIn(0, 15)
        }
        val pitchLabel = TextView(this)
        val pitch = SeekBar(this).apply {
            max = 15
            progress = ((prefs.getFloat("tts_pitch", 0.95f) - 0.5f) * 10f).toInt().coerceIn(0, 15)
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

        val installedVoices = (tts?.voices ?: emptySet()).sortedBy {
            it.locale.displayName + " " + it.name
        }
        val voiceLabels = listOf("System default (automatic)") + installedVoices.map {
            val network = if (it.isNetworkConnectionRequired) "Online" else "On-device"
            "${it.locale.displayName} • ${it.name} • $network"
        }
        val voiceSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_item,
                voiceLabels
            ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            val savedVoice = prefs.getString("tts_voice_name", null)
            val savedIndex = installedVoices.indexOfFirst { it.name == savedVoice }
            setSelection(if (savedIndex >= 0) savedIndex + 1 else 0)
        }
        panel.addView(TextView(this).apply {
            text = "Installed voice (male/female labels depend on your Android TTS engine)"
            textSize = 14f
        })
        panel.addView(voiceSpinner)
        panel.addView(Button(this).apply {
            text = "PREVIEW SELECTED VOICE"
            setOnClickListener {
                val index = voiceSpinner.selectedItemPosition
                val selectedVoice = installedVoices.getOrNull(index - 1)
                if (selectedVoice != null) {
                    tts?.setLanguage(selectedVoice.locale)
                    tts?.voice = selectedVoice
                }
                val modeIndex = (group.checkedRadioButtonId - 2000).coerceIn(0, 2)
                val sample = when (keys[modeIndex]) {
                    "HI" -> "नमस्ते सर, मैं Nexula हूँ। मैं आपकी सहायता के लिए तैयार हूँ।"
                    "EN" -> "Welcome Sir, Nexula is online. How may I assist you?"
                    else -> "Welcome Sir, Nexula is online. नमस्ते सर, मैं आपकी सहायता के लिए तैयार हूँ।"
                }
                tts?.speak(sample, TextToSpeech.QUEUE_FLUSH, null, "nexula_voice_preview")
            }
        })
        panel.addView(Button(this).apply {
            text = "INSTALL / MANAGE VOICE DATA"
            setOnClickListener {
                try {
                    startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
                } catch (_: Exception) {
                    showToast("इस फोन में TTS voice-data settings उपलब्ध नहीं हैं।")
                }
            }
        })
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
                val selectedVoiceIndex = voiceSpinner.selectedItemPosition
                if (selectedVoiceIndex <= 0) {
                    prefs.edit().remove("tts_voice_name").apply()
                } else {
                    val selectedVoice = installedVoices.getOrNull(selectedVoiceIndex - 1)
                    if (selectedVoice != null) {
                        prefs.edit().putString("tts_voice_name", selectedVoice.name).apply()
                    }
                }
                showToast("Voice preferences सेव हो गई हैं। अगली speech में चुनी हुई voice इस्तेमाल होगी।")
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
            setReactorState(JarvisHUD.State.THINKING)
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
            setReactorState(JarvisHUD.State.IDLE)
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
                        else "Vision API error (HTTP $code): " + (json?.optString("error") ?: body.take(300)) + (json?.optString("detail")?.takeIf { it.isNotBlank() }?.let { " — $it" } ?: "")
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

    private fun generateImage(prompt: String, speakResult: Boolean = false) {
        if (prompt.isBlank()) return
        visionView?.setGenerationEnabled(false)
        visionView?.setAnalysisResult("Sir, image generate हो रही है। इसमें कुछ समय लग सकता है...")
        thread {
            var generatedUri: Uri? = null
            val resultText = try {
                val payload = JSONObject().put("prompt", prompt)
                val conn = URL("$api/image").openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = "POST"
                    conn.connectTimeout = 20000
                    conn.readTimeout = 120000
                    conn.doOutput = true
                    conn.setRequestProperty("Origin", origin)
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val body = stream?.bufferedReader()?.use { it.readText() } ?: "Empty response"
                    val json = try { JSONObject(body) } catch (_: Exception) { null }
                    if (code !in 200..299) {
                        if (code == 404) "Image generation backend अभी Worker पर deploy नहीं हुआ। Cloudflare Worker में /image route जोड़ें।"
                        else "Image generation error (HTTP $code): " +
                            (json?.optString("error") ?: body.take(300)) +
                            (json?.optString("detail")?.takeIf { it.isNotBlank() }?.let { " — $it" } ?: "")
                    } else {
                        val encoded = json?.optString("image")?.takeIf { it.isNotBlank() }
                            ?: json?.optString("dataURI")?.substringAfter("base64,")?.takeIf { it.isNotBlank() }
                            ?: throw IllegalStateException("Image service ने image data नहीं लौटाया।")
                        val bytes = Base64.decode(encoded, Base64.DEFAULT)
                        if (bytes.isEmpty()) throw IllegalStateException("Generated image खाली है।")
                        val file = java.io.File(cacheDir, "nexula_generated_" + System.currentTimeMillis() + ".jpg")
                        file.outputStream().use { it.write(bytes) }
                        generatedUri = Uri.fromFile(file)
                        "Image तैयार है। Vision screen पर SAVE GENERATED IMAGE दबाकर इसे अपने फोन में सुरक्षित कर सकते हैं।"
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (error: Exception) {
                "Image generation असफल: " + (error.message ?: "Unknown error")
            }
            runOnUiThread {
                generatedUri?.let { visionView?.setGeneratedImageUri(it) }
                visionView?.setAnalysisResult(resultText)
                visionView?.setGenerationEnabled(true)
                if (speakResult) {
                    chatView?.addMessage("Nexula", resultText, false)
                    voiceView?.addTranscript("Nexula", resultText, false)
                    speakText(resultText)
                }
            }
        }
    }

    private fun saveGeneratedImage(source: Uri) {
        generatedImageToSave = source
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/jpeg"
            putExtra(Intent.EXTRA_TITLE, "Nexula-Generated-" + System.currentTimeMillis() + ".jpg")
        }
        try {
            startActivityForResult(intent, REQUEST_SAVE_IMAGE)
        } catch (error: Exception) {
            generatedImageToSave = null
            showToast("Save location नहीं खुल सकी: " + (error.message ?: "Unknown error"))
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

        if (requestCode == REQUEST_SCHEDULE_NOTIFICATIONS) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            val pending = pendingScheduledCommand
            pendingScheduledCommand = null
            if (granted && pending != null) {
                val reply = tryHandleScheduledCommand(pending)
                if (reply != null) showToast(reply)
            } else {
                showToast("Notification permission नहीं मिली; task schedule नहीं किया गया।")
            }
            return
        }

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
                if (voiceSession || wakeConversation) {
                    startSpeech()
                } else if (wakeEnabled) {
                    setWakeWord(true)
                }
            } else {
                voiceSession = false
                wakeConversation = false
                listenAfterSpeech = false
                wakeEnabled = false
                prefs.edit().putBoolean("wake_enabled", false).apply()
                homeView?.setWakeWordEnabled(false)
                showToast("Microphone permission जरूरी है।")
                finishConversationCycle()
            }
        }
    }

    // UTILITIES AND CLEANUP

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun requestBatteryExemptionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            prefs.getBoolean("battery_exemption_prompted", false)
        ) return
        val power = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        if (power.isIgnoringBatteryOptimizations(packageName)) return
        prefs.edit().putBoolean("battery_exemption_prompted", true).apply()
        AlertDialog.Builder(this)
            .setTitle("Nexula background reliability")
            .setMessage("Samsung की Battery Optimization बैकग्राउंड Wake Word सेवा को रोक सकती है। बेहतर reliability के लिए अगली Settings स्क्रीन में NexolaAI को Allow करें।")
            .setNegativeButton("अभी नहीं", null)
            .setPositiveButton("Settings खोलें") { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")))
                } catch (_: Exception) {
                    try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (_: Exception) {}
                }
            }
            .show()
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        // Re-arm persisted reminders after the user returns from Android exact-alarm settings.
        ScheduledTaskManager.rescheduleAll(this)
        if (wakeEnabled && WakeWordService.state == WakeWordService.STATE_OFF &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) {
            WakeWordService.start(this)
        }
        updateWakeStatus(WakeWordService.state)
        if (wakeEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(this)) {
            try { OverlayService.enable(this) } catch (_: Exception) {}
        }
        OverlayService.hide(this)
        if (wakeEnabled) requestBatteryExemptionIfNeeded()
        updateAmbientMood()
        maybeEnterChargingDesk()
        if ((pendingWakeActivation || prefs.getBoolean("pending_wake_activation", false)) && wakeEnabled) onWakeDetected()
    }

    override fun onPause() {
        activityResumed = false
        if (deskModeActive) exitChargingDesk(false)
        // Safety restore if Android backgrounds the Activity during recognition.
        restoreRecognitionCueVolumes()
        super.onPause()
    }

    override fun onDestroy() {
        wakeGreetingRunnable?.let { speechHandler.removeCallbacks(it) }
        wakeGreetingRunnable = null
        voiceSession = false
        listenAfterSpeech = false
        disposeSpeechRecognizer()
        restoreRecognitionCueVolumes()

        if (receiverRegistered) {
            try {
                unregisterReceiver(wakeReceiver)
            } catch (_: Exception) {
            }
        }
        if (batteryReceiverRegistered) {
            try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
            batteryReceiverRegistered = false
        }
        if (powerReceiverRegistered) {
            try { unregisterReceiver(powerStateReceiver) } catch (_: Exception) {}
            powerReceiverRegistered = false
        }
        if (deskModeActive) exitChargingDesk(false)
        moodRestoreRunnable?.let { speechHandler.removeCallbacks(it) }
        moodRestoreRunnable = null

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
