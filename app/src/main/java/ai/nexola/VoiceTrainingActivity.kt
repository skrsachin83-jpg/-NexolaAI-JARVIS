package ai.nexola

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Collects local labelled WAV samples. This does not train an ONNX model or
 * perform speaker verification; those require dedicated ML models.
 */
class VoiceTrainingActivity : Activity() {
    companion object {
        private const val REQUEST_MIC = 810
        private const val REQUEST_EXPORT = 811
        private const val RATE = 16000
        private fun wakePromptsFor(name: String): List<String> {
            val variants = listOf(name, "Hey $name", "$name, are you there?", "Hello $name", "$name, wake up")
            return List(30) { variants[it % variants.size] }
        }
        private val wakePrompts = wakePromptsFor("Nexula")
        private val jarvisWakePrompts = wakePromptsFor("Jarvis")
        private val ultronWakePrompts = wakePromptsFor("Ultron")
        private val fridayWakePrompts = wakePromptsFor("Friday")
        private val riyaWakePrompts = wakePromptsFor("Riya")
        private val hardNegativePrompts = listOf(
            "I will call you on Friday after lunch.",
            "Friday is the last working day for this report.",
            "Please remind me about the Friday meeting.",
            "Jarvis is a name in the movie, not a wake command.",
            "I was reading about Jarvis in an article yesterday.",
            "The word harvest sounds a little like Jarvis.",
            "Can you save this as a draft for Friday?",
            "We should discuss the Friday schedule tomorrow.",
            "I met a person whose name is Jarvis.",
            "The jar is on the table beside the vase.",
            "This Friday might be busy because of travel.",
            "Friday, Saturday and Sunday are weekend days.",
            "I heard the word service while watching a video.",
            "Please write Friday in the calendar, not now.",
            "The word Ultron appears in this science-fiction story.",
            "I am comparing Riya and Priya in this example sentence.",
            "Riya is mentioned in the document title only.",
            "The word Friday should not activate anything here.",
            "The driver arrived on a bright Friday morning.",
            "I need a reminder for the first Friday of next month.",
            "Jarvis was printed on the cover of the old notebook.",
            "The word harvest and the name Jarvis are different.",
            "Please read this ordinary sentence without waking.",
            "I like the song playing on Friday evenings.",
            "We will review the project on Thursday, not Friday.",
            "The Friday train is usually crowded in the evening.",
            "I am saying similar sounding words: service, harvest, jar, drive.",
            "Riya and Priya are both names in this ordinary sentence.",
            "Do not wake up; I am only testing normal speech.",
            "This is a regular sentence with no request for an assistant."
        )
        private val negativePrompts = listOf(
            "नमस्ते, आज आप कैसे हैं?", "कृपया मेरे लिए सेटिंग्स खोल दीजिए।",
            "आज सुबह मौसम बहुत अच्छा है।", "मुझे संगीत सुनना पसंद है।",
            "कमरे की लाइट चालू कर दीजिए।", "अभी कितने बजे हैं?",
            "मैं माइक्रोफोन की आवाज़ जाँच रहा हूँ।", "कृपया यह संदेश पढ़कर सुनाइए।",
            "फोन मेज़ के ऊपर रखा हुआ है।", "मैं आपको थोड़ी देर में फिर कॉल करूँगा।",
            "क्या आप इस काम में मेरी मदद कर सकते हैं?", "आज मेरा दिन बहुत व्यस्त है।",
            "कैमरा खोलकर एक तस्वीर खींचिए।", "मैं सामान्य आवाज़ में बात कर रहा हूँ।",
            "मुझे ताज़ा खबरें बताइए।", "फोन की बैटरी लगभग पूरी चार्ज है।",
            "यह रोज़मर्रा की बातचीत का नमूना है।", "अब हम अगला काम शुरू करेंगे।",
            "मैं अभी सामान्य बातचीत रिकॉर्ड कर रहा हूँ।", "यह आख़िरी non-wake sample है।"
        )
        private val ownerPrompts = listOf(
            "नमस्ते, मैं अपनी आवाज़ Nexula में दर्ज कर रहा हूँ।",
            "Nexula, यह मेरी आवाज़ का नमूना है।",
            "मैं सामान्य तरीके से साफ़ और आराम से बोल रहा हूँ।",
            "मुझे Nexula से हिंदी और अंग्रेज़ी में बात करनी है।",
            "यह मेरी व्यक्तिगत आवाज़ का enrollment नमूना है।",
            "मेरी अनुमति के बिना संवेदनशील काम नहीं होना चाहिए।",
            "आज मैं सामान्य गति और आवाज़ में बोल रहा हूँ।",
            "यह मेरी आवाज़ पहचान का नमूना है।",
            "कृपया मेरी बात ध्यान से सुनिए।",
            "मैं इस फोन का उपयोग सामान्य तरीके से करता हूँ।",
            "मेरी आवाज़ स्वाभाविक और स्पष्ट है।",
            "आज मैं शांत कमरे में बोल रहा हूँ।",
            "मैं धीरे और साफ़ शब्दों में बोल सकता हूँ।",
            "अब मैं सामान्य गति से बात कर रहा हूँ।",
            "यह रिकॉर्डिंग मेरे voice enrollment के लिए है।",
            "Nexula, मेरी आवाज़ को पहचानने का प्रयास करो।",
            "मैं हिंदी और अंग्रेज़ी दोनों बोलता हूँ।",
            "यह मेरा व्यक्तिगत voice sample है।",
            "मैं बिना चिल्लाए सामान्य आवाज़ में बोल रहा हूँ।",
            "यह मेरी owner voice enrollment की आख़िरी recording है।"
        )
        private val otherPrompts = listOf(
            "नमस्ते, मैं दूसरे वक्ता के रूप में बोल रहा हूँ।",
            "यह मालिक की आवाज़ नहीं, दूसरे व्यक्ति का नमूना है।",
            "मैं सामान्य गति से स्पष्ट बोल रहा हूँ।",
            "आज मौसम बहुत अच्छा और सुहावना है।",
            "कृपया इस वाक्य को ध्यान से सुनिए।",
            "यह speaker verification के लिए नमूना है।",
            "मैं अपनी सामान्य आवाज़ में बात कर रहा हूँ।",
            "यह दूसरे वक्ता का नमूना है।",
            "आज मैं फोन पर सामान्य बातचीत कर रहा हूँ।",
            "मुझे एक नया काम शुरू करना है।",
            "यह आवाज़ owner से अलग व्यक्ति की है।",
            "मैं साफ़ और सामान्य लहजे में बोल रहा हूँ।",
            "कृपया अगला संदेश पढ़कर सुनाइए।",
            "मेरा आज का दिन अच्छा जा रहा है।",
            "मैं इस recording में अपना नाम नहीं बता रहा हूँ।",
            "यह non-owner voice sample है।",
            "हम अभी आवाज़ की जाँच कर रहे हैं।",
            "कृपया इस वाक्य को दोबारा सुनें।",
            "मैं सामान्य दूरी से microphone में बोल रहा हूँ।",
            "यह दूसरे वक्ता की आख़िरी recording है।"
        )
    }

    private enum class Mode { WAKE, JARVIS, ULTRON, FRIDAY, RIYA, NEGATIVE, HARD_NEGATIVE, OWNER, OTHER }
    private var mode = Mode.WAKE
    private var index = 0
    private var recording = false
    private var wakeWasActive = false
    private var player: MediaPlayer? = null
    private var voicePreview: HumanVoice? = null
    private lateinit var prompt: TextView
    private lateinit var progress: TextView
    private lateinit var record: Button
    private lateinit var playback: Button
    private lateinit var next: Button

    private val prompts: List<String>
        get() = when (mode) {
            Mode.WAKE -> wakePrompts
            Mode.JARVIS -> jarvisWakePrompts
            Mode.ULTRON -> ultronWakePrompts
            Mode.FRIDAY -> fridayWakePrompts
            Mode.RIYA -> riyaWakePrompts
            Mode.NEGATIVE -> negativePrompts
            Mode.HARD_NEGATIVE -> hardNegativePrompts
            Mode.OWNER -> ownerPrompts
            Mode.OTHER -> otherPrompts
        }

    private val wakeName: String?
        get() = when (mode) {
            Mode.WAKE -> "Nexula"
            Mode.JARVIS -> "Jarvis"
            Mode.ULTRON -> "Ultron"
            Mode.FRIDAY -> "Friday"
            Mode.RIYA -> "Riya"
            else -> null
        }

    private val folder: File
        get() = File(filesDir, "voice_training/" + when (mode) {
            Mode.WAKE -> "wake_positive"
            Mode.JARVIS -> "wake_jarvis_positive"
            Mode.ULTRON -> "wake_ultron_positive"
            Mode.FRIDAY -> "wake_friday_positive"
            Mode.RIYA -> "wake_riya_positive"
            Mode.NEGATIVE -> "wake_negative"
            Mode.HARD_NEGATIVE -> "wake_hard_negative"
            Mode.OWNER -> "owner_positive"
            Mode.OTHER -> "owner_negative"
        })

    private fun sampleFile(i: Int = index) = File(folder, "sample_%02d.wav".format(Locale.US, i + 1))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wakeWasActive = WakeWordService.isActive()
        if (wakeWasActive) WakeWordService.pause(this)
        voicePreview = HumanVoice(this, "https://nexolaai.skrsachin83.workers.dev")
        migrateLegacySamples()
        index = firstMissingIndex()
        buildScreen()
        refresh()
    }

    override fun onDestroy() {
        stopPlayback()
        voicePreview?.shutdown()
        voicePreview = null
        if (wakeWasActive && WakeWordService.isActive()) WakeWordService.resume(this)
        super.onDestroy()
    }

    /** Preserve samples recorded by earlier Studio versions when the dataset layout is upgraded. */
    private fun migrateLegacySamples() {
        // Legacy Jarvis wake recordings are NOT Nexula positives; never relabel them for this model.
        // Preserve only owner enrollment samples, whose class remains owner-positive.
        val mappings = listOf("owner_enrollment" to "owner_positive")
        mappings.forEach { (legacyName, currentName) ->
            val legacy = File(filesDir, "voice_training/" + legacyName)
            val current = File(filesDir, "voice_training/" + currentName)
            legacy.listFiles()?.filter { it.isFile && (it.extension.equals("wav", true) || it.name == "samples.json") }?.forEach { source ->
                current.mkdirs()
                val destination = File(current, source.name)
                if (!destination.exists()) source.copyTo(destination)
            }
        }
    }

    private fun firstMissingIndex(): Int = prompts.indices.firstOrNull { !sampleFile(it).exists() } ?: 0

    private fun buildScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(20))
            background = NexulaTheme.screenBackground()
        }
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(label("NEXULA VOICE TRAINING STUDIO", 20f, NexulaTheme.CYAN_BRIGHT, true))
        body.addView(label("LOCAL RECORDING • 16 kHz MONO • PRIVATE TO THIS PHONE", 10f, NexulaTheme.TEXT_SECONDARY))
        body.addView(gap(14))
        body.addView(label("VOICE STUDIO • SAVED AVATAR VOICE CHECK", 14f, NexulaTheme.CYAN_BRIGHT, true))
        body.addView(label("Each button requests only that avatar’s saved Voice Studio assignment from the Worker. No stock voice or device TTS fallback is used.", 11f, NexulaTheme.TEXT_SECONDARY))
        body.addView(gap(8))
        // Preview buttons call the Worker with each avatar key; the Worker resolves its saved Voice Studio ID.
        val voicePreviews = listOf(
            Triple("JARVIS • SAVED VOICE", Avatar.JARVIS, "Good evening, Sir. I am Jarvis. How may I assist you?"),
            Triple("ULTRON • SAVED VOICE", Avatar.ULTRON, "I am Ultron. Systems are online. Let us proceed."),
            Triple("FRIDAY • SAVED VOICE", Avatar.FRIDAY, "Hello, Boss. Friday is online and ready when you are."),
            Triple("NEXULA • SAVED VOICE", Avatar.NEXULA, "Welcome Sir, Nexula is online."),
            Triple("RIYA • SAVED VOICE", Avatar.RIYA, "हाय जान, मैं रिया हूँ। बताइए ना, आज आपका दिन कैसा रहा?")
        )
        voicePreviews.forEach { (title, avatar, sample) ->
            val previewButton = button("▶  " + title)
            previewButton.setOnClickListener { voicePreview?.speak(sample, avatar) }
            body.addView(previewButton)
            body.addView(gap(6))
        }
        body.addView(gap(12))
        val wakeMode = button("NEXULA WAKE WORD • 30 SAMPLES")
        wakeMode.setOnClickListener { switchMode(Mode.WAKE) }
        body.addView(wakeMode)
        listOf("JARVIS" to Mode.JARVIS, "ULTRON" to Mode.ULTRON, "FRIDAY" to Mode.FRIDAY, "RIYA" to Mode.RIYA).forEach { (label, selectedMode) ->
            body.addView(button("$label WAKE WORD • 30 SAMPLES").apply {
                setOnClickListener { switchMode(selectedMode) }
            })
        }
        body.addView(gap(8))
        val negativeMode = button("SHARED NON-WAKE SPEECH • 20 SAMPLES")
        negativeMode.setOnClickListener { switchMode(Mode.NEGATIVE) }
        body.addView(negativeMode)
        body.addView(gap(8))
        val hardNegativeMode = button("SIMILAR-SOUND / NAME NEGATIVES • 30 SAMPLES")
        hardNegativeMode.setOnClickListener { switchMode(Mode.HARD_NEGATIVE) }
        body.addView(hardNegativeMode)
        body.addView(gap(8))
        val ownerMode = button("OWNER VOICE • 20 SAMPLES")
        ownerMode.setOnClickListener { switchMode(Mode.OWNER) }
        body.addView(ownerMode)
        body.addView(gap(8))
        val otherMode = button("OTHER SPEAKER • 20 SAMPLES")
        otherMode.setOnClickListener { switchMode(Mode.OTHER) }
        body.addView(otherMode)
        body.addView(gap(18))
        progress = label("", 13f, NexulaTheme.CYAN_BRIGHT, true)
        body.addView(progress)
        prompt = label("", 22f, NexulaTheme.TEXT_PRIMARY, true).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(dp(12), dp(26), dp(12), dp(26))
            background = NexulaTheme.panelBackground(this@VoiceTrainingActivity, true)
        }
        body.addView(prompt)
        body.addView(gap(8))
        body.addView(label("Wake positives: say the displayed character name naturally in all 30 samples. Shared and hard negatives: read the displayed everyday sentence exactly, including ordinary mentions of Friday, Jarvis and similar-sounding words. Owner: record your own voice. Other speaker: ask a different adult. Vary pitch and phone distance slightly; do not shout.", 12f, NexulaTheme.TEXT_SECONDARY))
        body.addView(gap(12))
        record = button("●  RECORD SAMPLE")
        record.setOnClickListener { recordSample() }
        body.addView(record)
        body.addView(gap(8))
        playback = button("▶  PLAYBACK")
        playback.setOnClickListener { playSample() }
        body.addView(playback)
        body.addView(gap(8))
        next = button("NEXT SAMPLE")
        next.setOnClickListener { nextSample() }
        body.addView(next)
        body.addView(gap(18))
        val export = button("EXPORT VOICE DATASET (.ZIP)")
        export.setOnClickListener { exportDataset() }
        body.addView(export)
        body.addView(gap(8))
        val verify = button("TEST OWNER VOICE MODEL")
        verify.setOnClickListener { testOwnerVoice() }
        body.addView(verify)
        body.addView(gap(18))
        val warning = label(
            "DATASET RECORDING (SEPARATE FROM THE FIVE AVATAR VOICES): There are five per-character positive groups (30 each), shared non-wake negatives, similar-name hard negatives, owner positives and other-speaker negatives. Record the displayed wake name for its own positive group. Read the negative sentences naturally, including ordinary mentions of Friday/Jarvis and similar-sounding words. Record only if preparing wake-word detection or owner-speaker verification data. Export the ZIP for a separate ML training/validation workflow. These recordings do not train or clone JARVIS, ULTRON, FRIDAY, NEXULA or RIYA, and do not change installed ONNX models.",
            12f, NexulaTheme.WARNING
        )
        warning.setPadding(dp(12), dp(14), dp(12), dp(14))
        warning.background = NexulaTheme.panelBackground(this, false)
        body.addView(warning)
        body.addView(gap(8))
        body.addView(label("Privacy: recordings stay in Nexula's private app storage. They are not uploaded to the Worker or any server.", 11f, NexulaTheme.TEXT_SECONDARY))
        setContentView(page)
        NexulaTheme.applyTo(this)
    }

    private fun switchMode(value: Mode) {
        if (recording) return
        stopPlayback()
        mode = value
        index = firstMissingIndex()
        refresh()
    }

    private fun refresh() {
        val total = prompts.size
        val saved = (0 until total).count { sampleFile(it).exists() }
        val heading = when (mode) {
            Mode.WAKE -> "NEXULA WAKE POSITIVE"
            Mode.JARVIS -> "JARVIS WAKE POSITIVE"
            Mode.ULTRON -> "ULTRON WAKE POSITIVE"
            Mode.FRIDAY -> "FRIDAY WAKE POSITIVE"
            Mode.RIYA -> "RIYA WAKE POSITIVE"
            Mode.NEGATIVE -> "SHARED NON-WAKE NEGATIVE"
            Mode.HARD_NEGATIVE -> "SIMILAR-SOUND / NAME NEGATIVE"
            Mode.OWNER -> "OWNER VOICE POSITIVE"
            Mode.OTHER -> "OTHER SPEAKER NEGATIVE"
        }
        progress.text = heading + " • SAMPLE " + (index + 1) + "/" + total + " • SAVED " + saved + "/" + total
        prompt.text = prompts[index]
        playback.isEnabled = sampleFile().exists()
        playback.alpha = if (playback.isEnabled) 1f else 0.45f
        record.isEnabled = !recording
        next.isEnabled = !recording
        next.text = if (index == total - 1) "FINISH / REVIEW SAMPLES" else "NEXT SAMPLE"
    }

    private fun recordSample() {
        voicePreview?.stop()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
            return
        }
        if (recording) return
        recording = true
        record.text = "●  RECORDING…"
        record.isEnabled = false
        val target = sampleFile()
        val phrase = when (mode) {
            Mode.WAKE, Mode.JARVIS, Mode.ULTRON, Mode.FRIDAY, Mode.RIYA -> "wake_" + wakeName!!.lowercase(Locale.US)
            Mode.NEGATIVE -> "not_wake"
            Mode.HARD_NEGATIVE -> "hard_negative"
            Mode.OWNER -> "owner"
            Mode.OTHER -> "other"
        }
        val duration = when (mode) {
            Mode.WAKE, Mode.JARVIS, Mode.ULTRON, Mode.FRIDAY, Mode.RIYA -> 2500
            Mode.NEGATIVE, Mode.HARD_NEGATIVE -> 4500
            Mode.OWNER, Mode.OTHER -> 5000
        }
        thread(name = "nexula-voice-training") {
            val error = try {
                val pcm = capture(duration)
                val quality = analyzePcm(pcm)
                check(quality.rmsDbfs >= -52.0) { "Recording too quiet or silent. Move closer and retry." }
                check(quality.clippedRatio <= 0.02) { "Recording is distorted. Move the phone farther away and retry." }
                target.parentFile?.mkdirs()
                writeWav(target, pcm)
                writeManifest(target, phrase, prompts[index], quality, duration)
                null
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
            runOnUiThread {
                recording = false
                record.text = "●  RECORD SAMPLE"
                Toast.makeText(this, if (error == null) "Sample saved on this phone." else "Recording failed: " + error, Toast.LENGTH_LONG).show()
                refresh()
            }
        }
    }

    private fun capture(durationMs: Int): ByteArray {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(min > 0) { "Microphone unavailable" }
        val audio = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 8192))
        check(audio.state == AudioRecord.STATE_INITIALIZED) { "Could not initialize microphone" }
        val expected = RATE * 2 * durationMs / 1000
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        try {
            audio.startRecording()
            val started = System.currentTimeMillis()
            while (output.size() < expected && System.currentTimeMillis() - started < durationMs + 2500) {
                val count = audio.read(buffer, 0, minOf(buffer.size, expected - output.size()))
                if (count < 0) throw IllegalStateException("Microphone read error: " + count)
                if (count > 0) output.write(buffer, 0, count)
            }
        } finally {
            try { audio.stop() } catch (_: Exception) {}
            audio.release()
        }
        check(output.size() >= expected / 2) { "Recording too short; try again" }
        return output.toByteArray()
    }

    private fun writeWav(file: File, pcm: ByteArray) {
        RandomAccessFile(file, "rw").use { out ->
            out.setLength(0)
            out.writeBytes("RIFF"); intLE(out, 36 + pcm.size)
            out.writeBytes("WAVE"); out.writeBytes("fmt "); intLE(out, 16)
            shortLE(out, 1); shortLE(out, 1); intLE(out, RATE); intLE(out, RATE * 2)
            shortLE(out, 2); shortLE(out, 16); out.writeBytes("data")
            intLE(out, pcm.size); out.write(pcm)
        }
    }

    private fun intLE(out: RandomAccessFile, v: Int) {
        out.write(v and 255); out.write((v shr 8) and 255)
        out.write((v shr 16) and 255); out.write((v shr 24) and 255)
    }

    private fun shortLE(out: RandomAccessFile, v: Int) {
        out.write(v and 255); out.write((v shr 8) and 255)
    }

    private data class AudioQuality(val rmsDbfs: Double, val peak: Int, val clippedRatio: Double)

    private fun analyzePcm(pcm: ByteArray): AudioQuality {
        var sumSquares = 0.0
        var peak = 0
        var clipped = 0
        val count = pcm.size / 2
        for (i in 0 until count) {
            val raw = (pcm[i * 2 + 1].toInt() shl 8) or (pcm[i * 2].toInt() and 0xff)
            val sample = if (raw > 32767) raw - 65536 else raw
            val magnitude = kotlin.math.abs(sample)
            if (magnitude > peak) peak = magnitude
            if (magnitude >= 32700) clipped++
            val v = sample / 32768.0
            sumSquares += v * v
        }
        val rms = if (count == 0) 0.0 else kotlin.math.sqrt(sumSquares / count)
        val db = if (rms <= 1e-9) -120.0 else 20.0 * kotlin.math.log10(rms)
        return AudioQuality(db, peak, if (count == 0) 1.0 else clipped.toDouble() / count)
    }

    private fun writeManifest(file: File, phrase: String, prompt: String, quality: AudioQuality, durationMs: Int) {
        val manifest = File(folder, "samples.json")
        val root = if (manifest.exists()) JSONObject(manifest.readText()) else JSONObject()
        val old = root.optJSONArray("samples") ?: JSONArray()
        val fresh = JSONArray()
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i)
            if (item != null && item.optString("file") != file.name) fresh.put(item)
        }
        fresh.put(JSONObject()
            .put("file", file.name)
            .put("phrase", phrase)
            .put("prompt", prompt)
            .put("sample_rate", RATE)
            .put("channels", 1)
            .put("bits_per_sample", 16)
            .put("duration_ms", durationMs)
            .put("rms_dbfs", quality.rmsDbfs)
            .put("peak_pcm", quality.peak)
            .put("clipped_ratio", quality.clippedRatio)
            .put("quality_checked", true)
            .put("format", "pcm_s16le_wav")
            .put("saved_at", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())))
        root.put("schema_version", 2).put("samples", fresh)
        manifest.writeText(root.toString(2))
    }

    private fun testOwnerVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
            return
        }
        if (recording) return
        recording = true
        record.isEnabled = false
        Toast.makeText(this, "Speak naturally for five seconds.", Toast.LENGTH_SHORT).show()
        thread(name = "nexula-owner-verify") {
            val message = try {
                val pcm = capture(5000)
                val shorts = ShortArray(pcm.size / 2) { i ->
                    val raw = (pcm[i * 2 + 1].toInt() shl 8) or (pcm[i * 2].toInt() and 0xff)
                    if (raw > 32767) (raw - 65536).toShort() else raw.toShort()
                }
                OwnerVoiceVerifier(this).use { verifier ->
                    val result = verifier.verifyOwner(shorts)
                    if (result.modelAvailable) {
                        result.message + " Score: " + String.format(Locale.US, "%.2f", result.probability)
                    } else result.message
                }
            } catch (e: Exception) {
                "Owner voice test failed: " + (e.message ?: e.javaClass.simpleName)
            }
            runOnUiThread {
                recording = false
                record.isEnabled = true
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                refresh()
            }
        }
    }

    private fun exportDataset() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "Nexula-Voice-Training-Dataset.zip")
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, 811)
    }

    @Deprecated("Deprecated by Android but retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 811 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        thread(name = "nexula-dataset-export") {
            val message = try {
                contentResolver.openOutputStream(uri)?.use { output ->
                    ZipOutputStream(output).use { zip ->
                        val root = File(filesDir, "voice_training")
                        val files = root.walkTopDown().filter { it.isFile }.toList()
                        check(files.isNotEmpty()) { "No voice samples recorded yet." }
                        for (file in files) {
                            val name = file.relativeTo(root).invariantSeparatorsPath
                            zip.putNextEntry(ZipEntry("voice_training/" + name))
                            file.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                        }
                        zip.putNextEntry(ZipEntry("README.txt"))
                        zip.write("Multi-name wake phrase dataset. Positive folders are per character; wake_negative is shared; wake_hard_negative contains similar-sounding and everyday name mentions. 16 kHz mono PCM WAV. Recordings are not trained models. Owner samples are not authentication credentials.".toByteArray(Charsets.UTF_8))
                        zip.closeEntry()
                    }
                } ?: throw IllegalStateException("Cannot create ZIP output.")
                "Voice dataset ZIP exported."
            } catch (e: Exception) {
                "Export failed: " + (e.message ?: e.javaClass.simpleName)
            }
            runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
        }
    }

    private fun playSample() {
        voicePreview?.stop()
        val file = sampleFile()
        if (!file.exists()) return
        stopPlayback()
        try {
            player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener { stopPlayback() }
                prepare()
                start()
            }
        } catch (e: Exception) {
            stopPlayback()
            Toast.makeText(this, "Playback failed: " + e.message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopPlayback() {
        try { player?.stop() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
        player = null
    }

    private fun nextSample() {
        if (index < prompts.lastIndex) {
            index++
            refresh()
        } else {
            val saved = prompts.indices.count { sampleFile(it).exists() }
            Toast.makeText(this, "Saved " + saved + " of " + prompts.size + " samples. You can return and retake any sample.", Toast.LENGTH_LONG).show()
        }
    }

    private fun button(value: String) = Button(this).apply {
        text = value; isAllCaps = false; textSize = 14f
        setTextColor(NexulaTheme.TEXT_PRIMARY)
        background = NexulaTheme.actionButtonBackground(this@VoiceTrainingActivity)
        minHeight = dp(52)
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(2), dp(4), dp(2), dp(4))
        }

    private fun gap(value: Int) = TextView(this).apply { height = dp(value) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
