package ai.nexola

import android.app.Activity
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.view.Gravity
import android.widget.*
import java.util.Locale

/**
 * Explicit, per-avatar offline voice assignment. No gender inference and no
 * default voice playback: every preview first selects a concrete offline Voice.
 */
class OfflineAvatarVoiceStudioActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var engine: TextToSpeech
    private lateinit var avatarPicker: Spinner
    private lateinit var target: TextView
    private lateinit var voiceName: TextView
    private lateinit var pitchValue: TextView
    private lateinit var rateValue: TextView
    private lateinit var pitch: SeekBar
    private lateinit var rate: SeekBar
    private lateinit var save: Button
    private lateinit var offlineSwitch: Switch
    private val avatars = listOf("JARVIS", "ULTRON", "FRIDAY", "RIYA", "NEXULA")
    private var currentAvatar = "JARVIS"
    private var voices: List<Voice> = emptyList()
    private var voiceIndex = -1
    private var ready = false
    private var updating = false
    private val prefs by lazy { getSharedPreferences("nexolaai", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        engine = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            runOnUiThread { toast("इस फोन का offline Text-to-Speech engine शुरू नहीं हुआ।") }
            return
        }
        ready = true
        loadAvatar(currentAvatar)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(20))
            setBackgroundColor(0xFF0B0B10.toInt())
        }
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(label("OFFLINE VOICE STUDIO", 22f, 0xFFFFD36A.toInt(), true))
        body.addView(label("हर किरदार के लिए अलग offline आवाज़ चुनें। आवाज़ का gender अपने-आप detect नहीं किया जाता।", 13f))
        showMissingVoiceCard(body)
        body.addView(label("किरदार चुनें", 14f, 0xFFFFD36A.toInt(), true))
        avatarPicker = Spinner(this)
        avatarPicker.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, avatars)
        body.addView(avatarPicker)
        target = label("", 14f, 0xFFFFFFFF.toInt(), true)
        body.addView(target)
        body.addView(label("उपलब्ध offline आवाज़", 13f, 0xFFFFD36A.toInt(), true))
        voiceName = label("आवाज़ें लोड हो रही हैं…", 13f)
        body.addView(voiceName)
        val next = button("अगली आवाज़")
        body.addView(next)
        body.addView(label("Pitch", 13f, 0xFFFFD36A.toInt(), true))
        pitchValue = label("1.00", 12f)
        body.addView(pitchValue)
        pitch = SeekBar(this).apply { max = 200; progress = 100 }
        body.addView(pitch)
        body.addView(label("Rate", 13f, 0xFFFFD36A.toInt(), true))
        rateValue = label("1.00", 12f)
        body.addView(rateValue)
        rate = SeekBar(this).apply { max = 200; progress = 100 }
        body.addView(rate)
        save = button("ये रखो")
        body.addView(save)
        offlineSwitch = Switch(this).apply {
            text = "इस किरदार के लिए Offline mode चालू करें"
            setTextColor(0xFFFFFFFF.toInt())
            isEnabled = true
        }
        body.addView(offlineSwitch)
        body.addView(label("Offline mode तभी चालू होगा जब इस avatar की चुनी हुई आवाज़ सेव हो।", 11f))
        setContentView(root)

        avatarPicker.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                if (!updating) { currentAvatar = avatars[position]; if (ready) loadAvatar(currentAvatar) }
            }
        }
        next.setOnClickListener { previewNextVoice() }
        pitch.setOnSeekBarChangeListener(sliderListener { value ->
            pitchValue.text = "%.2f".format(Locale.US, value)
        })
        rate.setOnSeekBarChangeListener(sliderListener { value ->
            rateValue.text = "%.2f".format(Locale.US, value)
        })
        save.setOnClickListener { saveVoice() }
        offlineSwitch.setOnCheckedChangeListener { _, enabled ->
            if (!updating) {
                if (!hasSavedProfile(currentAvatar)) {
                    updating = true; offlineSwitch.isChecked = false; updating = false
                    toast("पहले इस किरदार की आवाज़ सेव करें।")
                } else {
                    prefs.edit().putBoolean(key("offline_enabled"), enabled).apply()
                }
            }
        }
    }

    private fun showMissingVoiceCard(body: LinearLayout) {
        if (prefs.getBoolean("offline_voice_missing_card_dismissed", false)) return
        val missing = avatars.filterNot { hasSavedProfile(it) }
        if (missing.isEmpty()) return
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10)); setBackgroundColor(0xFF20202A.toInt()) }
        card.addView(label("OFFLINE VOICE SETUP NEEDED", 13f, 0xFFFFD36A.toInt(), true))
        card.addView(label("इन characters की offline आवाज़ अभी सेव नहीं है: ${missing.joinToString(", ")}", 12f))
        card.addView(label("यह सिर्फ जानकारी है। कोई आवाज़ अपने-आप सेट या चालू नहीं होगी।", 11f))
        val dismiss = button("समझ गया"); card.addView(dismiss); body.addView(card, 2)
        dismiss.setOnClickListener { prefs.edit().putBoolean("offline_voice_missing_card_dismissed", true).apply(); body.removeView(card) }
    }

    private fun loadAvatar(avatar: String) {
        currentAvatar = avatar
        val spec = specFor(avatar)
        target.text = "लक्ष्य: ${spec.target}"
        val offline = engine.voices.orEmpty().filter { !it.isNetworkConnectionRequired }
        val matching = offline.filter { it.locale.language.equals(spec.language, true) }
        val candidates = (if (matching.isNotEmpty()) matching else offline).distinctBy { it.name }
        voices = if (avatar == "FRIDAY") {
            candidates.sortedWith(compareBy<Voice> {
                when (it.locale.country.uppercase(Locale.ROOT)) {
                    "IE" -> 0
                    "GB" -> 1
                    "IN" -> 2
                    else -> 3
                }
            }.thenBy { it.name })
        } else if (avatar == "JARVIS") {
            candidates.sortedWith(compareBy<Voice> {
                if (it.locale.country.equals("GB", true)) 0 else 1
            }.thenBy { it.name })
        } else candidates.sortedBy { it.name }

        val savedName = prefs.getString(key("voice_name"), null)
        voiceIndex = voices.indexOfFirst { it.name == savedName }.let { if (it >= 0) it else -1 }
        val saved = hasSavedProfile(avatar)
        val pitchStart = if (saved) prefs.getFloat(key("pitch"), spec.pitch) else spec.pitch
        val rateStart = if (saved) prefs.getFloat(key("rate"), spec.rate) else spec.rate
        updating = true
        pitch.progress = (pitchStart * 100).toInt().coerceIn(25, 200)
        rate.progress = (rateStart * 100).toInt().coerceIn(25, 200)
        offlineSwitch.isChecked = saved && prefs.getBoolean(key("offline_enabled"), false)
        offlineSwitch.isEnabled = true
        updating = false
        updateVoiceLabel()
        save.isEnabled = voices.isNotEmpty()
    }

    private fun previewNextVoice() {
        if (!ready || voices.isEmpty()) {
            toast("इस फोन में matching offline आवाज़ उपलब्ध नहीं है।")
            return
        }
        voiceIndex = (voiceIndex + 1) % voices.size
        val voice = voices[voiceIndex]
        val result = engine.setVoice(voice)
        if (result == TextToSpeech.ERROR) {
            toast("यह offline आवाज़ चुनी नहीं जा सकी।")
            return
        }
        engine.setPitch(pitch.progress / 100f)
        engine.setSpeechRate(rate.progress / 100f)
        updateVoiceLabel()
        val sample = when (currentAvatar) {
            "RIYA" -> "नमस्ते, मैं रिया हूँ। आप कैसे हैं?"
            "NEXULA" -> "Welcome Sir, Nexula is online. मैं आपकी क्या सहायता करूँ?"
            "FRIDAY" -> "Hello Boss. Friday is online and ready to assist."
            "ULTRON" -> "I am Ultron. Systems are online."
            else -> "Good evening, Sir. I am Jarvis. How may I assist you?"
        }
        engine.stop()
        engine.speak(sample, TextToSpeech.QUEUE_FLUSH, null, "offline_preview_${currentAvatar}")
    }

    private fun saveVoice() {
        if (!ready || voiceIndex !in voices.indices) {
            toast("पहले अगली आवाज़ दबाकर कोई offline आवाज़ सुनें।")
            return
        }
        val selected = voices[voiceIndex]
        val newPitch = pitch.progress / 100f
        val newRate = rate.progress / 100f
        for (other in avatars.filter { it != currentAvatar }) {
            val otherName = prefs.getString("offline_voice_voice_name_${other}", null)
            val otherPitch = prefs.getFloat("offline_voice_pitch_${other}", Float.NaN)
            if (otherName == selected.name && (otherPitch.isNaN() || kotlin.math.abs(newPitch - otherPitch) < 0.25f)) {
                toast("ये आवाज़ किसी दूसरे किरदार जैसी है")
                return
            }
        }
        prefs.edit()
            .putString(key("voice_name"), selected.name)
            .putFloat(key("pitch"), newPitch)
            .putFloat(key("rate"), newRate)
            .putBoolean(key("is_set"), true)
            .apply()
        updating = true
        offlineSwitch.isEnabled = true
        offlineSwitch.isChecked = prefs.getBoolean(key("offline_enabled"), false)
        updating = false
        toast("${displayName(currentAvatar)} की offline आवाज़ सेव हो गई।")
    }

    private fun hasSavedProfile(avatar: String): Boolean =
        prefs.getBoolean("offline_voice_is_set_${avatar}", false) &&
            !prefs.getString("offline_voice_voice_name_${avatar}", null).isNullOrBlank()

    private fun key(field: String) = "offline_voice_${field}_${currentAvatar}"
    private fun updateVoiceLabel() {
        voiceName.text = if (voiceIndex in voices.indices) {
            "${voices[voiceIndex].name} • ${voices[voiceIndex].locale.toLanguageTag()} • Offline"
        } else if (voices.isEmpty()) "इस फोन में कोई offline voice उपलब्ध नहीं है।"
        else "आवाज़ चुनने के लिए “अगली आवाज़” दबाएँ।"
    }

    private fun sliderListener(onValue: (Float) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            if (progress < 25) {
                seekBar?.progress = 25
                onValue(0.25f)
            } else {
                onValue(progress.coerceAtMost(200) / 100f)
            }
        }
        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
        override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
    }

    private data class VoiceSpec(val language: String, val pitch: Float, val rate: Float, val target: String)
    private fun specFor(avatar: String) = when (avatar) {
        "NEXULA" -> VoiceSpec("hi", 1.12f, 1.0f, "Female • साफ, शांत, professional Hindi/English")
        "RIYA" -> VoiceSpec("hi", 1.22f, 0.98f, "Female • कोमल, स्नेहपूर्ण Hindi")
        "JARVIS" -> VoiceSpec("en", 0.88f, 0.92f, "Male • शांत, analytical British/Indian English")
        "FRIDAY" -> VoiceSpec("en", 1.15f, 1.12f, "Female • तेज़, चुस्त English/Hinglish")
        else -> VoiceSpec("en", 0.72f, 0.85f, "Male • गंभीर, तीक्ष्ण English/Hindi")
    }
    private fun displayName(avatar: String) = avatar.lowercase().replaceFirstChar { it.uppercase() }
    private fun label(text: String, size: Float, color: Int = 0xFFD5D5DD.toInt(), bold: Boolean = false) =
        TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(7), 0, dp(7))
        }
    private fun button(text: String) = Button(this).apply { this.text = text }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        if (::engine.isInitialized) { engine.stop(); engine.shutdown() }
        super.onDestroy()
    }
}
