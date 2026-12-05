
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
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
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
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.FrameLayout
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread
import org.json.JSONObject
import org.json.JSONArray

class MainActivity : Activity() {

    companion object {
        private const val REQUEST_AUDIO = 700
        private const val REQUEST_IMAGE = 701
        private const val REQUEST_CAMERA = 702
        private const val REQUEST_NOTIFICATIONS = 704
        private const val REQUEST_FILE = 705
        private const val REQUEST_MEETING_AUDIO = 708
        private const val REQUEST_MEETING_NOTIFICATIONS = 709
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
    private lateinit var smartLifeTools: NexulaSmartLifeTools
    private lateinit var root: FrameLayout

    private var homeView: JarvisHomeView? = null
    private var chatView: JarvisChatView? = null
    private var voiceView: JarvisVoiceView? = null
    private var visionView: JarvisVisionView? = null
    private var toolsView: JarvisToolsView? = null
    private var moreView: JarvisMoreView? = null

    private var temporaryAvatar: ai.nexola.jarvis.Avatar? = null
    private var avatarResetTask: Runnable? = null
    private var humanVoice: HumanVoice? = null
    private var pendingCloudFallbackText: String? = null
    private var pendingCloudFallbackAvatar: Avatar? = null
    @Volatile private var activeAudioRecord: AudioRecord? = null
    @Volatile private var speechCaptureToken = 0
    private var speechRecognizerActive = false
    private var ttsSpeaking = false
    private var lastVoiceErrorDialogAt = 0L
    private var bargeInCommandHandled = false
    private val speechHandler = Handler(Looper.getMainLooper())
    private var characterExitTask: Runnable? = null
    @Volatile private var isSending = false
    private var meetingNotesStartApproved = false
    private lateinit var notesDialog: android.app.AlertDialog
    private var wakeEnabled = false
    private var voiceSession = false
    private var wakeConversation = false
    private var awaitingCommand = false
    private var sttErrorStreak = 0
    private var listenAfterSpeech = false
    private var receiverRegistered = false
    private var resumeWakeAfterSpeech = false
    private var activityResumed = false
    private val orbOverlay by lazy { ai.nexola.jarvis.OrbOverlay(this) }
    private val shakeDetector by lazy {
        ai.nexola.jarvis.ShakeDetector(this) {
            runOnUiThread {
                if (prefs.getBoolean("shake_wake_enabled", false) &&
                    !voiceSession && !wakeConversation &&
                    ai.nexola.jarvis.OrbStateHolder.snap.state == ai.nexola.jarvis.OrbState.IDLE
                ) onWakeDetected(fromShake = true)
            }
        }
    }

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
                    val avatarId = intent.getStringExtra(WakeWordService.EXTRA_AVATAR_ID) ?: "NEXULA"
                    runOnUiThread { onWakeDetected(avatarId = avatarId) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent?.getBooleanExtra(CallPickerActivity.EXTRA_CALL_LAUNCH, false) == true) {
            val id = intent.getStringExtra(WakeWordService.EXTRA_AVATAR_ID) ?: "JARVIS"
            val source = runCatching { ai.nexola.jarvis.CallSource.valueOf(intent.getStringExtra(CallPickerActivity.EXTRA_CALL_SOURCE) ?: "TILE") }.getOrDefault(ai.nexola.jarvis.CallSource.TILE)
            intent.removeExtra(CallPickerActivity.EXTRA_CALL_LAUNCH)
            handleWakeLaunch(id, source)
        }
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        WakeWordService.uiAttached = true
        if (prefs.getBoolean("shake_wake_enabled", false)) shakeDetector.start() else shakeDetector.stop()
        // If Android reclaimed the process/service while the user had explicitly enabled
        // Wake Word, restart it from this visible Activity. Never auto-enable it otherwise.
        if (wakeEnabled && !WakeWordService.isActive() &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) {
            WakeWordService.start(this)
        }
        if (wakeEnabled && orbOverlay.canShow()) promptBatteryOptimizationIfNeeded()
        if (wakeEnabled && !orbOverlay.canShow() && overlayPromptDue()) showOverlayPermissionDialog()
        if (wakeEnabled || voiceSession || wakeConversation) orbOverlay.hide(0)
        if (prefs.getBoolean("device_profile_pending", false) && ai.nexola.jarvis.DeviceHabitProfile.hasAccess(this)) {
            prefs.edit().putBoolean("device_profile_pending", false).apply()
            showDeviceHabitSummary()
        }
    }

    override fun onPause() {
        activityResumed = false
        WakeWordService.uiAttached = false
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        val conversationActive = voiceSession || wakeConversation
        val wakeListening = wakeEnabled && WakeWordService.state == WakeWordService.STATE_LISTENING
        if (keyguard.isKeyguardLocked && voiceSession && !wakeConversation) {
            ai.nexola.jarvis.LockScreenLauncher.launch(this)
        } else if (!keyguard.isKeyguardLocked && conversationActive && orbOverlay.canShow()) {
            if (ai.nexola.jarvis.OrbBehaviorPolicy.shouldDraw(ai.nexola.jarvis.OrbStateHolder.snap.state)) orbOverlay.showAmbient()
        } else if (!keyguard.isKeyguardLocked && conversationActive && !orbOverlay.canShow() && overlayPromptDue()) {
            showOverlayPermissionDialog()
        }
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Strict zero-haptics policy: disable haptic feedback for the app window.
        window.decorView.isHapticFeedbackEnabled = false

        smartCore = SmartCore(this)
        phoneControl = PhoneControl(this)
        appDiscovery = AppDiscovery(this)
        deviceActions = NexulaDeviceActions(this, appDiscovery, phoneControl)
        smartLifeTools = NexulaSmartLifeTools(this)

        configureHumanVoice()

        wakeEnabled = prefs.getBoolean("wake_enabled", false)
        ai.nexola.jarvis.OrbStateHolder.setAvatar(selectedAvatar())

        buildInterface()
        voiceView?.setVoiceEngineMode(currentVoiceEngineMode())
        voiceView?.setCloudVoiceStatus(voiceEngineStatus())
        homeView?.setAvatar(selectedAvatar())
        voiceView?.setAvatar(selectedAvatar())
        registerWakeReceiver()
        prefetchQuickLines()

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

        val wakeLaunch = intent?.getBooleanExtra(WakeWordService.EXTRA_WAKE_LAUNCH, false) == true
        if (wakeLaunch) {
            intent?.removeExtra(WakeWordService.EXTRA_WAKE_LAUNCH)
            val wakeAvatarId = intent?.getStringExtra(WakeWordService.EXTRA_AVATAR_ID) ?: "NEXULA"
            intent?.removeExtra(WakeWordService.EXTRA_AVATAR_ID)
            handleWakeLaunch(wakeAvatarId)
        } else if (intent?.getBooleanExtra(CallPickerActivity.EXTRA_CALL_LAUNCH, false) == true) {
            val avatarId = intent?.getStringExtra(WakeWordService.EXTRA_AVATAR_ID) ?: "JARVIS"
            val source = runCatching { ai.nexola.jarvis.CallSource.valueOf(intent?.getStringExtra(CallPickerActivity.EXTRA_CALL_SOURCE) ?: "TILE") }
                .getOrDefault(ai.nexola.jarvis.CallSource.TILE)
            intent?.removeExtra(CallPickerActivity.EXTRA_CALL_LAUNCH)
            handleWakeLaunch(avatarId, source)
        } else if (savedInstanceState == null && prefs.getBoolean("startup_greeting_enabled", false)) {
            speakText("Welcome Sir, Nexula is online.", ai.nexola.jarvis.Avatar.NEXULA, quick = true)
        }
    }

    private fun handleWakeLaunch(avatarId: String = "NEXULA", source: ai.nexola.jarvis.CallSource = ai.nexola.jarvis.CallSource.WAKE_WORD) {
        root.post {
            onWakeDetected(avatarId = avatarId, source = source)
            val locked = (getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked
            if (!locked && orbOverlay.canShow()) moveTaskToBack(true)
        }
    }

    private fun prefetchQuickLines() {
        val voice = humanVoice ?: return
        listOf(ai.nexola.jarvis.Avatar.NEXULA, selectedAvatar()).distinct().forEach { avatar ->
            val voiceAvatar = voiceAvatarFor(avatar)
            if (avatar == ai.nexola.jarvis.Avatar.NEXULA) {
                voice.prefetchQuick(smartCore.cleanForSpeech("Welcome Sir, Nexula is online."), voiceAvatar)
            }
            (avatar.wakeLines + avatar.bootLine).distinct().forEach { line -> voice.prefetchQuick(smartCore.cleanForSpeech(line), voiceAvatar) }
            voice.prefetchQuick(smartCore.cleanForSpeech(switchLine(avatar)), voiceAvatar)
        }
    }

    private fun switchLine(avatar: ai.nexola.jarvis.Avatar): String =
        "जी ${avatar.address}, ${avatar.displayName} हाज़िर है।"

    // MAIN NAVIGATION

    private fun buildInterface() {
        root = FrameLayout(this).apply {
            setBackgroundColor(NexulaTheme.BACKGROUND)
            isHapticFeedbackEnabled = false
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
            setAvatar(selectedAvatar())
            listener = object : JarvisVoiceView.Listener {
                override fun onVoiceToggle() {
                    if (ttsSpeaking) {
                        interruptSpeechAndListen()
                    } else if (voiceSession) {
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

                override fun onVoiceModeChanged(mode: VoiceEngineMode) {
                    prefs.edit().putString(VoiceEngineMode.PREF_KEY, mode.preferenceValue).apply()
                    voiceView?.setVoiceEngineMode(mode)
                    voiceView?.setCloudVoiceStatus(voiceEngineStatus())
                    Toast.makeText(this@MainActivity, "Voice mode: ${mode.label}", Toast.LENGTH_SHORT).show()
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

    private var currentScreen: String = "HOME"
    private val screenHistory = mutableListOf<String>()

    private fun showScreen(destination: String) {
        val next = when (destination.uppercase(Locale.ROOT)) {
            "HOME", "CHAT", "VOICE", "VISION", "TOOLS", "MORE" -> destination.uppercase(Locale.ROOT)
            else -> "HOME"
        }
        if (next != currentScreen) {
            screenHistory.add(currentScreen)
            currentScreen = next
        }
        displayScreen(next)
    }

    private fun displayScreen(destination: String) {
        val screen = when (destination) {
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
    }

    @Deprecated("Deprecated by Android; retained for compatibility")
    override fun onBackPressed() {
        if (screenHistory.isNotEmpty()) {
            val previous = screenHistory.removeAt(screenHistory.lastIndex)
            currentScreen = previous
            displayScreen(previous)
        } else if (currentScreen != "HOME") {
            currentScreen = "HOME"
            displayScreen("HOME")
        } else {
            super.onBackPressed()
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
            ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.IDLE)
            orbOverlay.hide(0)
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
            ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.IDLE)
            orbOverlay.hide(0)
            showToast("Nexula Wake Word चालू है।")
            if (!orbOverlay.canShow() && overlayPromptDue()) {
                AlertDialog.Builder(this)
                    .setTitle("Background listening")
                    .setMessage("दूसरी apps के ऊपर Arc Reactor दिखाने के लिए Overlay अनुमति दें। Samsung फोन पर Wake Word को screen off होने पर चालू रखने के लिए Battery settings में NexolaAI को Unrestricted भी करें।")
                    .setNegativeButton("अभी नहीं", null)
                    .setNeutralButton("Battery settings") { _, _ -> openBatteryOptimizationSettings() }
                    .setPositiveButton("Overlay अनुमति") { _, _ ->
                        try { startActivity(ai.nexola.jarvis.OrbOverlay.permissionIntent(this)) }
                        catch (_: Exception) { showToast("Overlay Settings नहीं खुल सकीं।") }
                    }
                    .show()
            } else {
                promptBatteryOptimizationIfNeeded()
            }
        }
    }

    private fun overlayPromptDue(): Boolean {
        val now = System.currentTimeMillis()
        if (prefs.getBoolean("overlay_permission_prompted", false)) return false
        prefs.edit().putBoolean("overlay_permission_prompted", true).putLong("overlay_prompt_at", now).apply()
        return true
    }

    private fun openOverlaySettings() {
        try { startActivity(ai.nexola.jarvis.OrbOverlay.permissionIntent(this)) }
        catch (_: Exception) { showToast("Overlay Settings नहीं खुलीं।") }
    }

    private fun showOverlayPermissionDialog() {
        if (isFinishing) return
        AlertDialog.Builder(this)
            .setTitle("Home-screen Arc Reactor")
            .setMessage("होम स्क्रीन और दूसरी apps के पीछे Arc दिखाने के लिए Display over other apps की अनुमति दें। Arc taps या swipes को नहीं रोकेगा और जवाब के 2 सेकंड बाद अपने आप चला जाएगा।")
            .setNegativeButton("बाद में", null)
            .setPositiveButton("अनुमति दें") { _, _ -> openOverlaySettings() }
            .show()
    }

    private fun promptBatteryOptimizationIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            prefs.getBoolean("wake_battery_prompted", false)
        ) return
        val power = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        if (power.isIgnoringBatteryOptimizations(packageName)) return
        prefs.edit().putBoolean("wake_battery_prompted", true).apply()
        AlertDialog.Builder(this)
            .setTitle("Allow reliable background listening")
            .setMessage("Android/Samsung battery optimization background microphone service को रोक सकती है। Wake Word को screen off होने पर भरोसेमंद रखने के लिए NexolaAI को Unrestricted battery access दें। Wake Word फिर भी केवल आपके ON करने पर ही चलेगा।")
            .setNegativeButton("अभी नहीं", null)
            .setPositiveButton("Battery settings") { _, _ -> openBatteryOptimizationSettings() }
            .show()
    }

    private fun openBatteryOptimizationSettings() {
        try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Intent(
                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            } else {
                Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                showToast("Battery settings नहीं खुल सकीं।")
            }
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

        if (state == WakeWordService.STATE_LISTENING && wakeEnabled) {
            // The same selected avatar remains visible on Home/Live Voice and in the ambient overlay.
            ai.nexola.jarvis.OrbStateHolder.setAvatar(selectedAvatar())
            homeView?.setAvatar(selectedAvatar())
            voiceView?.setAvatar(selectedAvatar())
            ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.IDLE)
            // Wake detection runs invisibly in the background; show the reactor only after a call.
            orbOverlay.hide(0)
        }

        if (state == WakeWordService.STATE_OFF) {
            wakeEnabled = false
            wakeConversation = false
            prefs.edit().putBoolean("wake_enabled", false).apply()
            homeView?.setWakeWordEnabled(false)
            ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.IDLE)
            orbOverlay.hide(0)
        }

        if (state == WakeWordService.STATE_ERROR) {
            // Keep the user's ON choice intact so START_STICKY / tap-to-resume can recover.
            wakeEnabled = prefs.getBoolean("wake_enabled", false)
            homeView?.setWakeWordEnabled(wakeEnabled)
            homeView?.setHudState(JarvisHUD.State.IDLE)
            orbOverlay.hide(0)
            showToast("Wake Word रुक गया: " + WakeWordService.message + " — notification से resume करें।")
        }

        if (voiceSession && state == WakeWordService.STATE_PAUSED) {
            voiceView?.setVoiceStatus("LIVE VOICE ACTIVE - BACKGROUND READY")
        } else {
            voiceView?.setVoiceStatus(message)
        }
    }

    private fun onWakeDetected(avatarId: String = "NEXULA", fromShake: Boolean = false, source: ai.nexola.jarvis.CallSource = ai.nexola.jarvis.CallSource.WAKE_WORD) {
        if (source == ai.nexola.jarvis.CallSource.WAKE_WORD && !wakeEnabled && !(fromShake && prefs.getBoolean("shake_wake_enabled", false))) return

        // The detector released its mic and wake lock; retain CPU-awake state for the reply/listen cycle.
        WakeWordService.pause(this)
        wakeConversation = true
        voiceSession = false
        listenAfterSpeech = false
        awaitingCommand = false
        sttErrorStreak = 0
        // A model may call only its own character. Missing model IDs are never broadcast.
        val callEvent = if (source == ai.nexola.jarvis.CallSource.WAKE_WORD) ai.nexola.jarvis.CallEvent.fromWakeModel(avatarId) else runCatching { ai.nexola.jarvis.CallEvent(ai.nexola.jarvis.Avatar.valueOf(avatarId.uppercase(Locale.ROOT)), source) }.getOrNull()
        if (callEvent == null) return
        temporaryAvatar = callEvent.avatarId
        prefs.edit().putString("last_called_avatar", callEvent.avatarId.name).apply()
        val avatar = selectedAvatar()
        ai.nexola.jarvis.OrbStateHolder.setAvatar(avatar, visualActive = false)
        homeView?.setAvatar(avatar)
        voiceView?.setAvatar(avatar)
        ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.LISTENING)
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        if (keyguard.isKeyguardLocked) {
            ai.nexola.jarvis.LockScreenLauncher.launch(this)
        } else if (!activityResumed && orbOverlay.canShow()) {
            orbOverlay.showAmbient()
        } else if (!keyguard.isKeyguardLocked && !activityResumed && !orbOverlay.canShow()) {
            ai.nexola.jarvis.CallFallbackNotifier.post(this, avatar.name)
            if (overlayPromptDue()) showOverlayPermissionDialog()
        }

        val greeting = avatar.wakeLines.firstOrNull() ?: avatar.bootLine
        homeView?.setHudState(JarvisHUD.State.SPEAKING)
        voiceView?.setVoiceStatus("${avatar.displayName.uppercase()} ACTIVATED")
        voiceView?.addTranscript(avatar.displayName, greeting, false)
        speakText(greeting, quick = true)
    }

    // CHAT

    private fun sendMessage(raw: String, allowLocalCommands: Boolean = true) {
        val message = raw.trim()

        if (message.isEmpty() || isSending) return
        if (ai.nexola.jarvis.OrbBehaviorPolicy.shouldInterrupt(ai.nexola.jarvis.OrbStateHolder.snap.state, true)) {
            listenAfterSpeech = false
            ttsSpeaking = false
            pendingCloudFallbackText = null
            pendingCloudFallbackAvatar = null
            try { humanVoice?.stop() } catch (_: Exception) {}
            OfflineAvatarSpeech.stop()
            cancelCharacterExit()
        }
        if (!voiceSession) awaitingCommand = false
        sttErrorStreak = 0

        chatView?.addMessage("You", message, true)
        voiceView?.addTranscript("Sir", message, true)

        if (allowLocalCommands) {
            val startMeetingNotes = Regex(
                """^(?:please\s+)?(?:start|begin|record|शुरू करो|रिकॉर्ड शुरू करो)\s+(?:a\s+)?(?:meeting\s+notes|meeting\s+recording)$|^meeting\s+notes\s+(?:start|begin|record|शुरू करो)$""",
                RegexOption.IGNORE_CASE
            ).matches(message.trim())
            if (startMeetingNotes) {
                requestMeetingNotesStart()
                finishLocalReply(
                    message,
                    "${selectedAvatar().address}, शुरू करने से पहले सभी participants को recording की जानकारी दें। पुष्टि के बाद ही recording शुरू होगी।"
                )
                return
            }
            when (val intent = ai.nexola.jarvis.VoiceIntentRouter.route(message, sessionActive = (voiceSession || wakeConversation || ai.nexola.jarvis.OrbStateHolder.snap.state != ai.nexola.jarvis.OrbState.IDLE))) {
                is ai.nexola.jarvis.VoiceIntent.SwitchAvatar -> {
                    avatarResetTask?.let(speechHandler::removeCallbacks)
                    avatarResetTask = null
                    temporaryAvatar = intent.avatar
                    ai.nexola.jarvis.OrbStateHolder.setAvatar(intent.avatar, visualActive = false, explicitSwitch = true)
                    homeView?.setAvatar(intent.avatar)
                    voiceView?.setAvatar(intent.avatar)
                    ai.nexola.jarvis.OrbStateHolder.requestBoot()
                    awaitingCommand = true
                    val confirmation = switchLine(intent.avatar)
                    chatView?.addMessage(intent.avatar.displayName, confirmation, false)
                    voiceView?.addTranscript(intent.avatar.displayName, confirmation, false)
                    speakText(confirmation, quick = true)
                    showToast("${intent.avatar.displayName} Avatar सक्रिय है।")
                    return
                }
                is ai.nexola.jarvis.VoiceIntent.YouTubeSearch -> {
                    val opened = phoneControl.openYouTubeSearch(intent.query)
                    val reply = if (opened) {
                        "${selectedAvatar().address}, YouTube पर ${intent.query} के search results खोल दिए हैं।"
                    } else {
                        "${selectedAvatar().address}, YouTube search अभी नहीं खुल पाया।"
                    }
                    finishLocalReply(message, reply)
                    return
                }
                is ai.nexola.jarvis.VoiceIntent.CalendarRead -> {
                    smartLifeTools.readCalendar(intent.range, selectedAvatar().address) { reply ->
                        finishLocalReply(message, reply)
                    }
                    return
                }
                ai.nexola.jarvis.VoiceIntent.Silence -> {
                    stopVoiceSession()
                    return
                }
                ai.nexola.jarvis.VoiceIntent.EndSession -> {
                    stopVoiceSession()
                    val confirmation = "ठीक है। Live Voice बंद कर दिया।"
                    chatView?.addMessage(selectedAvatar().displayName, confirmation, false)
                    voiceView?.addTranscript(selectedAvatar().displayName, confirmation, false)
                    return
                }
                ai.nexola.jarvis.VoiceIntent.Dismiss -> {
                    stopVoiceSession()
                    return
                }
                else -> Unit
            }
            if (smartLifeTools.handle(message) { reply ->
                finishLocalReply(message, reply)
            }) return

            val memoryReply = smartCore.forgetMemoryCommand(message)
                ?: smartCore.captureMemoryCommand(message)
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
                val parsedReply = ai.nexola.jarvis.MoodTagParser.parse(answer)
                val cleanAnswer = parsedReply.cleanText
                parsedReply.mood?.let { ai.nexola.jarvis.OrbStateHolder.setMood(it) }

                if (success) {
                    smartCore.saveTurn(message, cleanAnswer)
                }

                val speakerName = selectedAvatar().displayName
                chatView?.addMessage(speakerName, cleanAnswer, false)
                voiceView?.addTranscript(speakerName, cleanAnswer, false)

                if (success && cleanAnswer.isNotBlank()) {
                    speakText(cleanAnswer)
                } else {
                    finishConversationCycle()
                }
            }
        }
    }

    private fun finishLocalReply(message: String, reply: String) {
        smartCore.saveTurn(message, reply)

        val speakerName = selectedAvatar().displayName
        chatView?.addMessage(speakerName, reply, false)
        voiceView?.addTranscript(speakerName, reply, false)

        speakText(reply)
    }

    private fun finishConversationCycle() {
        if (!voiceSession) scheduleDefaultAvatarRestore()
        val endingWakeCycle = wakeConversation || resumeWakeAfterSpeech
        if (endingWakeCycle) {
            ai.nexola.jarvis.OrbStateHolder.setLevel(0f)
            ai.nexola.jarvis.LockScreenLauncher.close(this)
        }
        if (wakeEnabled && endingWakeCycle) {
            wakeConversation = false
            resumeWakeAfterSpeech = false
            ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.IDLE)
            orbOverlay.hide(ai.nexola.jarvis.OrbBehaviorPolicy.ORB_HIDE_DELAY_MS)
            WakeWordService.resume(this)
        } else if (endingWakeCycle) {
            wakeConversation = false
            resumeWakeAfterSpeech = false
            ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.IDLE)
            orbOverlay.hide(ai.nexola.jarvis.OrbBehaviorPolicy.ORB_HIDE_DELAY_MS)
        }

        if (voiceSession) {
            startSpeech()
        } else if (!wakeEnabled && WakeWordService.isActive()) {
            // The foreground microphone host is only needed for an explicitly active Live Voice session.
            WakeWordService.stop(this)
        }
    }

    // CLOUD WORKER

    private fun selectedAvatar(): ai.nexola.jarvis.Avatar {
        temporaryAvatar?.let { return it }
        val saved = prefs.getString("selected_avatar", "JARVIS") ?: "JARVIS"
        return try { ai.nexola.jarvis.Avatar.valueOf(saved) } catch (_: Exception) { ai.nexola.jarvis.Avatar.JARVIS }
    }

    /** Keep the called character visible during the two-second exit fade, then restore the default. */
    private fun scheduleDefaultAvatarRestore() {
        avatarResetTask?.let(speechHandler::removeCallbacks)
        if (temporaryAvatar == null) return
        val task = Runnable {
            avatarResetTask = null
            restoreDefaultAvatarAfterTask()
        }
        avatarResetTask = task
        speechHandler.postDelayed(task, 2500L)
    }

    private fun restoreDefaultAvatarAfterTask() {
        if (temporaryAvatar == null) return
        temporaryAvatar = null
        if (!wakeConversation && !voiceSession) {
            val avatar = selectedAvatar()
            ai.nexola.jarvis.OrbStateHolder.setAvatar(avatar, visualActive = false)
            homeView?.setAvatar(avatar)
            voiceView?.setAvatar(avatar)
        }
    }

    private fun getPersonalityInstruction(): String {
        val avatar = selectedAvatar()
        return """
            You are ${avatar.displayName}, Sir's active AI character.

            LANGUAGE:
            - Respond in the language used by the user.
            - Understand Hindi, English, Hinglish and other languages.
            - Use natural, easy-to-understand language.
            - Respect the selected character's address style.

            PERSONALITY:
            ${avatar.personalityPrompt}
            Your name is ${avatar.displayName}. Stay fully in this character's own identity, mannerisms, attitude and conversational style. Never introduce yourself as Nexula unless Nexula is the active character.

            RULES:
            - Your active character name is ${avatar.displayName}.
            - Be intelligent, helpful and conversational.
            - Maintain context using conversation messages.
            - Keep simple answers short and explain complex topics clearly.
            - Answer directly in the first sentence, without preamble or filler. Use 1–2 short sentences unless more detail is requested.
            - Never guess. If unsure, reply only: "${avatar.address}, मुझे पता नहीं है।"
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

    /** Mic-button barge-in: stop the current avatar immediately, then capture in LISTENING. */
    private fun interruptSpeechAndListen() {
        listenAfterSpeech = false
        ttsSpeaking = false
        pendingCloudFallbackText = null
        pendingCloudFallbackAvatar = null
        try { humanVoice?.stop() } catch (_: Exception) {}
        OfflineAvatarSpeech.stop()
        cancelCharacterExit()
        if (speechRecognizerActive) stopSpeechCapture()
        if (!voiceSession && !wakeConversation) {
            startVoiceSession()
            return
        }
        ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.LISTENING)
        voiceView?.setListening(true)
        voiceView?.setVoiceStatus("LISTENING")
        startSpeech()
    }

    private fun startVoiceSession() {
        voiceSession = true
        wakeConversation = false
        ai.nexola.jarvis.OrbStateHolder.setAvatar(selectedAvatar())
        voiceView?.setAvatar(selectedAvatar())
        ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.LISTENING)

        if (wakeEnabled) {
            WakeWordService.pause(this)
        } else if (!WakeWordService.startPaused(this)) {
            voiceSession = false
            voiceView?.setListening(false)
            voiceView?.setVoiceStatus("BACKGROUND MICROPHONE SERVICE FAILED")
            showToast("Live Voice को background में चलाने के लिए microphone foreground service शुरू नहीं हो सकी।")
            return
        }

        if (!orbOverlay.canShow() && overlayPromptDue()) {
            AlertDialog.Builder(this)
                .setTitle("Floating Arc Reactor")
                .setMessage("Background Live Voice में छोटा centered Arc Reactor दिखाने के लिए Display over other apps अनुमति दें। Orb taps या swipes block नहीं करेगा।")
                .setNegativeButton("अभी नहीं", null)
                .setPositiveButton("अनुमति दें") { _, _ ->
                    try { startActivity(ai.nexola.jarvis.OrbOverlay.permissionIntent(this)) }
                    catch (_: Exception) { showToast("Overlay Settings नहीं खुल सकीं।") }
                }
                .show()
        }

        val avatar = selectedAvatar()
        voiceView?.setVoiceStatus("LISTENING")
        voiceView?.setListening(true)
        homeView?.setHudState(JarvisHUD.State.IDLE)
        ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.LISTENING)

        // Opening the mic is silent: do not play an automatic boot line.
        // Nexula still speaks normal replies and the wake-word greeting.
        startSpeech()
    }

    private fun stopVoiceSession() {
        restoreDefaultAvatarAfterTask()
        voiceSession = false
        wakeConversation = false
        resumeWakeAfterSpeech = false
        listenAfterSpeech = false
        ttsSpeaking = false
        pendingCloudFallbackText = null
        pendingCloudFallbackAvatar = null
        try { humanVoice?.stop() } catch (_: Exception) {}
        OfflineAvatarSpeech.stop()
        if (speechRecognizerActive) {
            stopSpeechCapture()
speechRecognizerActive = false
        }

        voiceView?.setListening(false)
        voiceView?.setVoiceStatus("VOICE SESSION STOPPED")
        homeView?.setHudState(JarvisHUD.State.IDLE)
        ai.nexola.jarvis.OrbStateHolder.setLevel(0f)
        ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.IDLE)
        ai.nexola.jarvis.LockScreenLauncher.close(this)
        orbOverlay.hide(0)

        if (wakeEnabled) {
            WakeWordService.resume(this)
        } else {
            WakeWordService.stop(this)
        }
    }

    // Speech recognition must never modify Android system volume streams.

    // Direct AudioRecord capture avoids Android recognizer start/stop chimes.
    // It does not change system volume or alter any avatar TTS voice.
    private fun stopSpeechCapture() {
        speechCaptureToken++
        speechRecognizerActive = false
        val recorder = activeAudioRecord
        activeAudioRecord = null
        try { if (recorder?.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop() } catch (_: Exception) {}
    }

    private fun startSpeech() {
        if (ttsSpeaking || speechRecognizerActive) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO); return
        }
        if (wakeEnabled && WakeWordService.isActive() && WakeWordService.state != WakeWordService.STATE_PAUSED) {
            resumeWakeAfterSpeech = true; WakeWordService.pause(this)
            speechHandler.postDelayed({ startSpeech() }, 350L); return
        }
        if (wakeConversation || voiceSession) {
            ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.LISTENING)
            val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
            if (keyguard.isKeyguardLocked) ai.nexola.jarvis.LockScreenLauncher.launch(this)
            else if (!activityResumed && orbOverlay.canShow()) orbOverlay.showAmbient()
        }
        val token = ++speechCaptureToken
        speechRecognizerActive = true
        voiceView?.setVoiceStatus("LISTENING")
        thread(name = "nexula-silent-mic-stt") {
            var recorder: AudioRecord? = null
            try {
                val rate = 16000
                val minBuffer = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                check(minBuffer > 0) { "Microphone unavailable" }
                recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, 8192))
                check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Could not initialize microphone" }
                if (token != speechCaptureToken) { recorder.release(); return@thread }
                activeAudioRecord = recorder
                val pcm = ByteArrayOutputStream()
                val buffer = ShortArray(2048)
                var speechStarted = false
                var silenceStarted = 0L
                val startedAt = System.currentTimeMillis()
                recorder.startRecording()
                while (token == speechCaptureToken && System.currentTimeMillis() - startedAt < 12000L) {
                    val count = recorder.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                    if (count < 0) throw IllegalStateException("Microphone read error: $count")
                    if (count == 0) continue
                    var energy = 0.0
                    for (i in 0 until count) { val v = buffer[i].toDouble(); energy += v * v }
                    val now = System.currentTimeMillis()
                    if (kotlin.math.sqrt(energy / count) >= 280.0) { speechStarted = true; silenceStarted = 0L }
                    else if (speechStarted && silenceStarted == 0L) silenceStarted = now
                    val chunk = ByteArray(count * 2)
                    for (i in 0 until count) { val v = buffer[i].toInt(); chunk[i * 2] = (v and 255).toByte(); chunk[i * 2 + 1] = ((v shr 8) and 255).toByte() }
                    pcm.write(chunk)
                    if (speechStarted && silenceStarted != 0L && now - silenceStarted >= 1500L) break
                    if (!speechStarted && now - startedAt >= 4500L) break
                }
                try { recorder.stop() } catch (_: Exception) {}
                recorder.release()
                if (activeAudioRecord === recorder) activeAudioRecord = null
                recorder = null
                if (token != speechCaptureToken) return@thread
                if (!speechStarted || pcm.size() < 3200) {
                    runOnUiThread { if (token == speechCaptureToken) { speechRecognizerActive = false; ai.nexola.jarvis.OrbStateHolder.setLevel(0f); scheduleSpeechRetry() } }
                    return@thread
                }
                runOnUiThread { if (token == speechCaptureToken) voiceView?.setVoiceStatus("PROCESSING VOICE") }
                val transcript = transcribeWav(pcmToWav(pcm.toByteArray(), rate))
                runOnUiThread {
                    if (token != speechCaptureToken) return@runOnUiThread
                    speechRecognizerActive = false
                    ai.nexola.jarvis.OrbStateHolder.setLevel(0f)
                    if (transcript.isNotBlank()) { sttErrorStreak = 0; sendMessage(transcript) } else scheduleSpeechRetry()
                }
            } catch (e: Exception) {
                try { recorder?.stop() } catch (_: Exception) {}
                try { recorder?.release() } catch (_: Exception) {}
                if (activeAudioRecord === recorder) activeAudioRecord = null
                runOnUiThread { if (token == speechCaptureToken) { speechRecognizerActive = false; voiceView?.setVoiceStatus("VOICE INPUT ERROR"); showToast("Microphone/STT error: " + (e.message ?: "unknown error")); scheduleSpeechRetry() } }
            } finally { if (activeAudioRecord === recorder) activeAudioRecord = null }
        }
    }

    private fun pcmToWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val out = ByteArrayOutputStream(pcm.size + 44)
        fun wi(v: Int) { out.write(v and 255); out.write((v shr 8) and 255); out.write((v shr 16) and 255); out.write((v shr 24) and 255) }
        fun ws(v: Int) { out.write(v and 255); out.write((v shr 8) and 255) }
        out.write("RIFF".toByteArray(Charsets.US_ASCII)); wi(36 + pcm.size)
        out.write("WAVE".toByteArray(Charsets.US_ASCII)); out.write("fmt ".toByteArray(Charsets.US_ASCII))
        wi(16); ws(1); ws(1); wi(sampleRate); wi(sampleRate * 2); ws(2); ws(16)
        out.write("data".toByteArray(Charsets.US_ASCII)); wi(pcm.size); out.write(pcm)
        return out.toByteArray()
    }

    private fun transcribeWav(wav: ByteArray): String {
        val payload = JSONObject().put("mimeType", "audio/wav").put("audio", Base64.encodeToString(wav, Base64.NO_WRAP))
        val conn = URL("$api/stt").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"; conn.connectTimeout = 15000; conn.readTimeout = 40000; conn.doOutput = true
            conn.setRequestProperty("Origin", origin); conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = try { JSONObject(body) } catch (_: Exception) { JSONObject() }
            if (code !in 200..299) throw IllegalStateException(json.optString("error").ifBlank { "STT HTTP $code" })
            return json.optString("text").trim()
        } finally { conn.disconnect() }
    }

    private fun scheduleSpeechRetry() {
        if (!voiceSession && !wakeConversation) {
            finishConversationCycle()
            return
        }
        sttErrorStreak++
        if (sttErrorStreak >= 3) {
            if (voiceSession) stopVoiceSession() else finishConversationCycle()
            showToast("आवाज़ पहचान नहीं हो सकी। फिर से Nexula बोलकर कोशिश करें।")
            sttErrorStreak = 0
            return
        }
        voiceView?.setVoiceStatus("आवाज़ साफ़ नहीं मिली — फिर से सुन रहा हूँ")
        speechHandler.postDelayed({
            if (voiceSession || wakeConversation) startSpeech()
        }, 650L)
    }

    @Deprecated("Deprecated by Android; retained for compatibility")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        when (requestCode) {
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

    private fun voiceAvatarFor(avatar: ai.nexola.jarvis.Avatar): Avatar = AvatarVoiceRouting.voiceAvatarFor(avatar)

    private fun currentVoiceEngineMode(): VoiceEngineMode =
        VoiceEngineMode.fromPreference(prefs.getString(VoiceEngineMode.PREF_KEY, null))

    private fun voiceEngineStatus(): String = when (currentVoiceEngineMode()) {
        VoiceEngineMode.AUTO -> humanVoice?.cloudVoiceStatus() ?: "Voice Studio → Free TTS"
        VoiceEngineMode.VOICE_STUDIO_ONLY -> "Voice Studio Only • fallback disabled"
        VoiceEngineMode.FREE_TTS_ONLY -> "Free TTS Only • cloud bypassed"
    }

    private fun speakFreeTts(avatar: Avatar, text: String, cloudReason: String? = null) {
        if (cloudReason != null) voiceView?.setCloudVoiceStatus("Free TTS active • same character")
        OfflineAvatarSpeech.speak(
            this, avatar, text,
            started = {
                ttsSpeaking = true
                ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.SPEAKING)
                homeView?.setHudState(JarvisHUD.State.SPEAKING)
                voiceView?.setVoiceStatus("${avatar.displayName.uppercase()} FREE TTS SPEAKING")
            },
            completed = { onSpeechOutputComplete() },
            failed = { reason -> onSpeechOutputFailure(avatar, reason) }
        )
    }

    private fun configureHumanVoice() {
        humanVoice = HumanVoice(this, api).apply {
            onCloudStatus = { voiceView?.setCloudVoiceStatus(voiceEngineStatus()) }
            onSpeakStart = { voiceAvatar ->
                cancelCharacterExit()
                ttsSpeaking = true
                ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.SPEAKING)
                homeView?.setHudState(JarvisHUD.State.SPEAKING)
                voiceView?.setVoiceStatus("${voiceAvatar.displayName.uppercase()} SPEAKING")
                val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
                if (keyguard.isKeyguardLocked) ai.nexola.jarvis.LockScreenLauncher.launch(this@MainActivity)
                else if (!activityResumed && orbOverlay.canShow()) orbOverlay.showAmbient()
            }
            onSpeakDone = {
                pendingCloudFallbackText = null
                pendingCloudFallbackAvatar = null
                onSpeechOutputComplete()
            }
            onSpeakError = { voiceAvatar, reason ->
                val fallbackText = pendingCloudFallbackText
                val fallbackAvatar = pendingCloudFallbackAvatar
                pendingCloudFallbackText = null
                pendingCloudFallbackAvatar = null
                if (currentVoiceEngineMode() == VoiceEngineMode.AUTO &&
                    fallbackText != null && fallbackAvatar != null &&
                    AvatarVoiceRouting.canFallbackFor(voiceAvatar, fallbackAvatar)
                ) {
                    speakFreeTts(voiceAvatar, fallbackText, "Voice Studio failed: " + reason)
                } else {
                    onSpeechOutputFailure(voiceAvatar, reason)
                }
            }
        }
    }

    private fun cancelCharacterExit() {
        characterExitTask?.let { speechHandler.removeCallbacks(it) }
        characterExitTask = null
    }

    private fun scheduleCharacterExit() {
        cancelCharacterExit()
        val task = object : Runnable {
            override fun run() {
                val current = ai.nexola.jarvis.OrbStateHolder.snap
                // A newer speaking event cancels this timer before the old character can disappear.
                if (current.state != ai.nexola.jarvis.OrbState.SPEAKING) {
                    ai.nexola.jarvis.OrbStateHolder.setAvatar(current.avatar, visualActive = false)
                }
                characterExitTask = null
            }
        }
        characterExitTask = task
        speechHandler.postDelayed(task, 1200)
    }

    private fun onSpeechOutputComplete() {
        ttsSpeaking = false
        if (speechRecognizerActive) {
            stopSpeechCapture()
            speechRecognizerActive = false
        }
        homeView?.setHudState(JarvisHUD.State.IDLE)
        scheduleCharacterExit()
        if (listenAfterSpeech) {
            listenAfterSpeech = false
            if (wakeConversation || voiceSession) {
                ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.LISTENING)
            }
            orbOverlay.hide(ai.nexola.jarvis.OrbBehaviorPolicy.ORB_HIDE_DELAY_MS)
            startSpeech()
        } else {
            ai.nexola.jarvis.OrbStateHolder.setLevel(0f)
            ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.IDLE)
            orbOverlay.hide(ai.nexola.jarvis.OrbBehaviorPolicy.ORB_HIDE_DELAY_MS)
            finishConversationCycle()
        }
    }

    private fun onSpeechOutputFailure(voiceAvatar: Avatar, reason: String) {
        ttsSpeaking = false
        listenAfterSpeech = false
        if (speechRecognizerActive) {
            stopSpeechCapture()
            speechRecognizerActive = false
        }
        homeView?.setHudState(JarvisHUD.State.IDLE)
        voiceView?.setVoiceStatus("${voiceAvatar.displayName.uppercase()} VOICE ERROR")
        ai.nexola.jarvis.OrbStateHolder.setLevel(0f)
        ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.IDLE)
        orbOverlay.hide(ai.nexola.jarvis.OrbBehaviorPolicy.ORB_HIDE_DELAY_MS)
        val offlineProfileSaved = prefs.getBoolean("offline_voice_is_set_${voiceAvatar.name}", false) &&
            !prefs.getString("offline_voice_voice_name_${voiceAvatar.name}", null).isNullOrBlank()
        val offlineEnabled = prefs.getBoolean("offline_voice_offline_enabled_${voiceAvatar.name}", false)
        val setupHint = when {
            !offlineProfileSaved -> "\n\nTools -> Offline Voice Studio me is character ki awaaz set karein"
            !offlineEnabled -> "\n\nTools -> Offline Voice Studio me is character ki saved offline awaaz enable karein"
            else -> ""
        }
        val now = System.currentTimeMillis()
        if (now - lastVoiceErrorDialogAt >= 60_000L) {
            lastVoiceErrorDialogAt = now
            if (!isFinishing && !isDestroyed) {
                AlertDialog.Builder(this)
                    .setTitle("${voiceAvatar.displayName} Voice Error")
                    .setMessage("इस character की चुनी हुई Voice Studio या Free TTS आवाज़ उपलब्ध नहीं है।\n\n" + reason + setupHint + "\n\nकिसी दूसरे character की आवाज़ इस्तेमाल नहीं की गई।")
                    .setPositiveButton("OK", null)
                    .show()
            } else {
                showToast(reason.take(180))
            }
        }
        finishConversationCycle()
    }

    private fun speakText(text: String, voiceAvatarOverride: ai.nexola.jarvis.Avatar? = null, quick: Boolean = false) {
        if (text.isBlank()) { finishConversationCycle(); return }
        val cleanText = smartCore.cleanForSpeech(text)
        if (cleanText.isBlank()) { finishConversationCycle(); return }

        cancelCharacterExit()
        val selected = voiceAvatarOverride ?: selectedAvatar()
        val voiceAvatar = voiceAvatarFor(selected)
        homeView?.setAvatar(selected)
        voiceView?.setAvatar(selected)
        ai.nexola.jarvis.OrbStateHolder.setAvatar(selected, visualActive = false)

        if (wakeEnabled &&
            WakeWordService.state != WakeWordService.STATE_OFF &&
            WakeWordService.state != WakeWordService.STATE_PAUSED
        ) {
            WakeWordService.pause(this)
            resumeWakeAfterSpeech = true
        }

        if (wakeConversation || voiceSession) {
            ai.nexola.jarvis.OrbStateHolder.setState(ai.nexola.jarvis.OrbState.SPEAKING)
            listenAfterSpeech = voiceSession || awaitingCommand
        }
        ttsSpeaking = true
        homeView?.setHudState(JarvisHUD.State.SPEAKING)
        voiceView?.setVoiceStatus("${selected.displayName.uppercase()} SPEAKING")

        val mode = currentVoiceEngineMode()
        if (mode == VoiceEngineMode.FREE_TTS_ONLY) {
            pendingCloudFallbackText = null
            pendingCloudFallbackAvatar = null
            speakFreeTts(voiceAvatar, cleanText)
            return
        }

        // Auto tries this avatar's Voice Studio profile first. Studio Only
        // deliberately fails closed; Auto may use this same avatar's Free TTS.
        pendingCloudFallbackText = if (mode == VoiceEngineMode.AUTO) cleanText else null
        pendingCloudFallbackAvatar = if (mode == VoiceEngineMode.AUTO) voiceAvatar else null
        val voice = humanVoice
        if (voice != null) {
            if (quick) voice.speakQuick(cleanText, voiceAvatar) else voice.speak(cleanText, voiceAvatar)
            return
        }

        pendingCloudFallbackText = null
        pendingCloudFallbackAvatar = null
        if (mode == VoiceEngineMode.AUTO) {
            speakFreeTts(voiceAvatar, cleanText, "Voice Studio client unavailable")
        } else {
            onSpeechOutputFailure(voiceAvatar, "Voice Studio Only mode is selected, but the Voice Studio client is unavailable.")
        }
    }

    // PHONE AND APP CONTROL

    private fun performPhoneAction(command: String, confirmed: Boolean = false): String? {
        val cmd = command.lowercase(Locale.ROOT).trim()
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        if (keyguard.isKeyguardLocked) return "Sir, phone actions lock screen पर बंद हैं। पहले फोन unlock करें।"

        val openWords = listOf(
            "open", "kholo", "khol", "kholna", "khol do",
            "chalao", "chala do", "start", "launch", "show",
            "dikhao", "खोलो", "खोल", "खोल दो", "खोलना",
            "चालू करो", "चलाओ", "दिखाओ"
        )
        if (!confirmed && openWords.any { cmd.contains(it) }) {
            AlertDialog.Builder(this)
                .setTitle("Confirm app action")
                .setMessage("Sir, क्या मैं यह app खोलूँ?\n\n" + command)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Confirm") { _, _ ->
                    val result = performPhoneAction(command, confirmed = true)
                    if (result != null) finishLocalReply(command, result)
                }
                .show()
            return "Sir, app खोलने से पहले आपकी पुष्टि माँगी है।"
        }

        deviceActions.handle(command, confirmed)?.let { return it }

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
            "OFFLINE_VOICE_STUDIO" -> startActivity(Intent(this, OfflineAvatarVoiceStudioActivity::class.java))
            "VOICE_TRAINING" -> startActivity(Intent(this, VoiceTrainingActivity::class.java))
            "WAKE_TEST" -> startActivity(Intent(this, WakeTestActivity::class.java))
            "MEETING_NOTES" -> showMeetingNotesMenu()
            "WAKE_TEST" -> startActivity(Intent(this, WakeTestActivity::class.java))
            "VOICE_SETTINGS" -> showScreen("MORE")
            else -> showToast("यह tool अभी उपलब्ध नहीं है।")
        }
    }

    private fun showMeetingNotesMenu() {
        val options = arrayOf("Start a new recording", "View saved summaries")
        android.app.AlertDialog.Builder(this)
            .setTitle("Meeting Notes")
            .setItems(options) { _, which ->
                if (which == 0) requestMeetingNotesStart()
                else showSavedMeetingNotes()
            }
            .setNeutralButton("Close", null)
            .show()
    }

    private fun requestMeetingNotesStart() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Before recording")
            .setMessage(
                "Meeting Notes is OFF until you explicitly start it. When started, Nexula records microphone audio in short chunks and sends those chunks to the existing speech-to-text service, then sends the transcript to the Worker /chat endpoint for a summary; the Worker may retain the submitted transcript in the account chat history. The summary is saved on this device. Audio is not saved as a recording file.\n\n" +
                "Please inform every meeting participant that audio is being recorded and obtain any consent required for your meeting. A persistent notification with a Stop button remains visible while recording. Recording stops only when you press Stop or an error occurs."
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("I have informed participants — Start") { _, _ ->
                meetingNotesStartApproved = true
                ensureMeetingNotesPermissions()
            }
            .show()
    }

    private fun ensureMeetingNotesPermissions() {
        if (!meetingNotesStartApproved) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MEETING_AUDIO)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_MEETING_NOTIFICATIONS)
            return
        }
        meetingNotesStartApproved = false
        val resumeWake = WakeWordService.isActive()
        if (resumeWake) WakeWordService.stop(this)
        val start = Intent(this, MeetingNotesService::class.java)
            .setAction(MeetingNotesService.ACTION_START)
            .putExtra(MeetingNotesService.EXTRA_RESUME_WAKE, resumeWake)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(start) else startService(start)
            showToast("Meeting Notes recording started. Stop it from the persistent notification.")
        } catch (error: Exception) {
            showToast("Meeting Notes शुरू नहीं हो सका: ${error.message ?: "unknown error"}")
        }
    }

    private fun readMeetingNotes(): JSONArray {
        return try { JSONArray(prefs.getString("meeting_notes", "[]") ?: "[]") }
        catch (_: Exception) { JSONArray() }
    }

    private fun showSavedMeetingNotes() {
        val notes = readMeetingNotes()
        val scroll = android.widget.ScrollView(this)
        val list = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(24, 16, 24, 16)
        }
        scroll.addView(list)
        if (notes.length() == 0) {
            list.addView(android.widget.TextView(this).apply {
                text = "No saved meeting summaries on this device."
                textSize = 15f
                setPadding(8, 18, 8, 18)
            })
        } else {
            for (index in notes.length() - 1 downTo 0) {
                val note = notes.optJSONObject(index) ?: continue
                val id = note.optString("id")
                val created = java.text.SimpleDateFormat("dd MMM yyyy, h:mm a", Locale.getDefault())
                    .format(java.util.Date(note.optLong("createdAt")))
                list.addView(android.widget.TextView(this).apply {
                    text = created + "\n\n" + note.optString("summary")
                    textSize = 14f
                    setPadding(10, 12, 10, 8)
                })
                list.addView(android.widget.Button(this).apply {
                    text = "Delete this summary"
                    setOnClickListener {
                        val current = readMeetingNotes()
                        val updated = JSONArray()
                        for (i in 0 until current.length()) {
                            val item = current.optJSONObject(i) ?: continue
                            if (item.optString("id") != id) updated.put(item)
                        }
                        prefs.edit().putString("meeting_notes", updated.toString()).apply()
                        notesDialog.dismiss()
                        showSavedMeetingNotes()
                    }
                })
                list.addView(android.view.View(this).apply {
                    setBackgroundColor(0x3344AADD)
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 1
                    ).apply { topMargin = 12; bottomMargin = 12 }
                })
            }
        }
        notesDialog = android.app.AlertDialog.Builder(this)
            .setTitle("Saved Meeting Summaries")
            .setView(scroll)
            .setPositiveButton("Close", null)
            .create()
        notesDialog.show()
    }

    private fun handleMoreOption(option: String) {
        when (option) {
            "WAKE_WORD" -> showScreen("HOME")
            "WAKE_WORD_SETTINGS" -> startActivity(Intent(this, WakeWordSettingsActivity::class.java))
            "HOME_ARC" -> {
                if (orbOverlay.canShow()) showToast("Home-screen Arc चालू है। Nexula बोलते ही आर्क आएगा।")
                else showOverlayPermissionDialog()
            }

            "VOICE_SETTINGS" -> showVoiceSettings()
            "VOICE_TRAINING" -> startActivity(Intent(this, VoiceTrainingActivity::class.java))
            "AVATAR_SETTINGS" -> showAvatarSettings()
            "SOUND_SETTINGS" -> {
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_SOUND_SETTINGS))
                } catch (_: Exception) {
                    showToast("Android Sound Settings उपलब्ध नहीं हैं।")
                }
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

    private fun showDeviceHabitSummary() {
        val summary = ai.nexola.jarvis.DeviceHabitProfile.buildLocalSummary(this)
        AlertDialog.Builder(this)
            .setTitle("Device Avatar — पिछले 7 दिन")
            .setMessage(summary)
            .setPositiveButton("ठीक है", null)
            .show()
    }

    private fun showAvatarSettings() {
        // Riya is intentionally hidden from the normal avatar picker; activate by saying "Riya".
        val avatars = ai.nexola.jarvis.Avatar.values().filter { it != ai.nexola.jarvis.Avatar.RIYA }
        val labels = avatars.map { avatar ->
            when (avatar) {
                ai.nexola.jarvis.Avatar.JARVIS -> "JARVIS — शांत, प्रोफेशनल, नीला"
                ai.nexola.jarvis.Avatar.NEXULA -> "NEXULA — मुख्य AI, नीला-बैंगनी"
                ai.nexola.jarvis.Avatar.FRIDAY -> "FRIDAY — खुशमिज़ाज, तेज़, नारंगी"
                ai.nexola.jarvis.Avatar.ULTRON -> "ULTRON — गंभीर, व्यंग्यात्मक, लाल"
                ai.nexola.jarvis.Avatar.DEVICE -> "DEVICE — फोन की आदतों के अनुसार सीखने वाला"
                ai.nexola.jarvis.Avatar.RIYA -> "RIYA — hidden romantic companion"
            }
        }.toTypedArray()
        val current = avatars.indexOf(selectedAvatar()).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("अपना Avatar चुनें")
            .setSingleChoiceItems(labels, current) { dialog, which ->
                val selected = avatars[which]
                prefs.edit().putString("selected_avatar", selected.name).apply()
                ai.nexola.jarvis.OrbStateHolder.setAvatar(selected)
                dialog.dismiss()
                if (selected == ai.nexola.jarvis.Avatar.DEVICE &&
                    !ai.nexola.jarvis.DeviceHabitProfile.hasAccess(this)
                ) {
                    AlertDialog.Builder(this)
                        .setTitle("Device Avatar — Usage Access")
                        .setMessage("फोन के पिछले 7 दिनों के app-usage समय से एक स्थानीय Device Profile बनाएं? केवल ऐप का नाम और उपयोग का समय पढ़ा जाएगा। Messages, calls, typing और screen content नहीं पढ़े जाएंगे। कोई usage report AI server पर नहीं भेजी जाएगी। अनुमति वैकल्पिक है।")
                        .setNegativeButton("अभी नहीं", null)
                        .setPositiveButton("Settings खोलें") { _, _ ->
                            prefs.edit().putBoolean("device_profile_pending", true).apply()
                            try { startActivity(ai.nexola.jarvis.DeviceHabitProfile.accessSettingsIntent()) }
                            catch (_: Exception) { showToast("Usage Access settings नहीं खुल सकीं।") }
                        }
                        .show()
                } else {
                    showToast("${selected.displayName} Avatar सक्रिय है।")
                    if (selected == ai.nexola.jarvis.Avatar.DEVICE) showDeviceHabitSummary()
                }
            }
            .setNegativeButton("बंद करें", null)
            .show()
    }

    private fun showVoiceSettings() {
        val selected = selectedAvatar()
        val voiceName = "Voice Studio saved assignment"
        val assignments = listOf(
            "JARVIS  →  Voice Studio assignment",
            "FRIDAY  →  Voice Studio assignment",
            "ULTRON  →  Voice Studio assignment",
            "NEXULA  →  Voice Studio assignment",
            "RIYA  →  Voice Studio assignment",
            "DEVICE  →  NEXULA / same Voice Studio assignment"
        ).joinToString("\n")

        AlertDialog.Builder(this)
            .setTitle("Locked Avatar Voices")
            .setMessage(
                "Active avatar: ${selected.displayName}\n" +
                    "Assigned voice: $voiceName\n\n" +
                    "Every avatar uses only its own saved Voice Studio voice ID.\n" +
                    "DEVICE uses the NEXULA assignment.\n" +
                    "No stock/prebuilt voice, random voice, pitch/speed substitution, or Android system TTS fallback is allowed.\n\n" +
                    "Voice assignments:\n$assignments\n\n" +
                    "Speaking style remains controlled by each avatar's existing persona profile."
            )
            .setPositiveButton("OK", null)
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

        if (requestCode == REQUEST_MEETING_AUDIO) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) ensureMeetingNotesPermissions()
            else {
                meetingNotesStartApproved = false
                showToast("Microphone permission नहीं मिली; Meeting Notes शुरू नहीं हुई।")
            }
            return
        }
        if (requestCode == REQUEST_MEETING_NOTIFICATIONS) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) ensureMeetingNotesPermissions()
            else {
                meetingNotesStartApproved = false
                showToast("Recording notification permission जरूरी है; Meeting Notes शुरू नहीं हुई।")
            }
            return
        }

        if (smartLifeTools.onPermissionResult(requestCode, grantResults)) return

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

    override fun onDestroy() {
        shakeDetector.stop()
        WakeWordService.uiAttached = false
        voiceSession = false
        listenAfterSpeech = false

        if (receiverRegistered) {
            try {
                unregisterReceiver(wakeReceiver)
            } catch (_: Exception) {
            }
        }

        humanVoice?.shutdown()
        humanVoice = null
        speechHandler.removeCallbacksAndMessages(null)
        stopSpeechCapture()

        if (wakeEnabled) {
            wakeConversation = false
            resumeWakeAfterSpeech = false
            WakeWordService.resume(this)
        }

        super.onDestroy()
    }
}
