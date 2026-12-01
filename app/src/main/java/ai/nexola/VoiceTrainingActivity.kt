package ai.nexola

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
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
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Collects labelled, private WAV samples and exports a user-controlled ZIP dataset.
 * Exporting samples is not itself model training; a validated model must be trained
 * and installed separately before wake detection changes.
 */
class VoiceTrainingActivity : Activity() {
    companion object {
        private const val REQUEST_MIC = 810
        private const val REQUEST_EXPORT = 811
        private const val RATE = 16000
        private val wakePrompts = List(20) { "Nexula" }
        private val wakeGuidance = listOf(
            "Normal, natural voice", "Slightly softer voice", "Clear, confident voice",
            "Normal conversational distance", "A little farther from the phone",
            "Quiet-room recording", "Slightly louder, without shouting",
            "Relaxed speaking pace", "A little quicker, still clear",
            "A little slower, still natural", "Gentle voice", "Firm voice",
            "Turn slightly left while speaking", "Turn slightly right while speaking",
            "Phone at your usual distance", "Phone a little farther away",
            "Normal voice again", "Soft but clear voice",
            "Confident everyday voice", "Final natural sample"
        )
        private val ownerPrompts = listOf(
            "मेरा नाम नहीं, मेरी आवाज़ पहचानने के लिए यह नमूना रिकॉर्ड हो रहा है।",
            "Nexula, यह मेरी आवाज़ है। मैं आपका मालिक हूँ।",
            "मैं सामान्य तरीके से बोल रहा हूँ ताकि मेरी आवाज़ का नमूना साफ़ रिकॉर्ड हो।",
            "कृपया मेरी आवाज़ और दूसरे लोगों की आवाज़ में अंतर समझने के लिए यह नमूना रखें।",
            "आज मैं Nexula को अपनी आवाज़ के आठ नमूने दे रहा हूँ।",
            "Nexula, मेरे निजी काम से पहले ज़रूरी अनुमति ज़रूर लेना।",
            "This is my natural speaking voice for my personal voice dataset.",
            "This is my final owner voice sample for Nexula."
        )
    }

    private enum class Mode { WAKE, OWNER }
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
    private lateinit var export: Button

    private val prompts: List<String>
        get() = if (mode == Mode.WAKE) wakePrompts else ownerPrompts

    private val folder: File
        get() = File(filesDir, if (mode == Mode.WAKE) "voice_training/jarvis_wake" else "voice_training/owner_enrollment")

    private fun sampleFile(i: Int = index) = File(folder, "sample_%02d.wav".format(Locale.US, i + 1))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wakeWasActive = WakeWordService.isActive()
        if (wakeWasActive) WakeWordService.pause(this)
        voicePreview = HumanVoice(this, "https://nexolaai.skrsachin83.workers.dev")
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
        body.addView(label("VOICE PREVIEW / SOUND CHECK", 14f, NexulaTheme.CYAN_BRIGHT, true))
        body.addView(label("Tap each character to hear its current Cloud TTS voice. This checks playback; it does not train a voice model.", 11f, NexulaTheme.TEXT_SECONDARY))
        body.addView(gap(8))
        val previews = listOf(
            "JARVIS • DEEP GENTLEMAN" to (Avatar.JARVIS to "Good evening, Sir. I am Jarvis. How may I assist you?"),
            "FRIDAY • BRIGHT FEMALE" to (Avatar.FRIDAY to "Hello, Boss. Friday is online and ready when you are."),
            "ULTRON • POWERFUL BARITONE" to (Avatar.ULTRON to "I am Ultron. Systems are online. Let us proceed."),
            "NEXULA • PREMIUM AI" to (Avatar.NEXULA to "Welcome Sir, Nexula is online.")
        )
        previews.forEach { (labelText, sample) ->
            val previewButton = button("▶  $labelText")
            previewButton.setOnClickListener { voicePreview?.speak(sample.second, sample.first) }
            body.addView(previewButton)
            body.addView(gap(6))
        }
        body.addView(gap(12))
        val wakeMode = button("NEXULA WAKE WORD • 20 SAMPLES")
        wakeMode.setOnClickListener { switchMode(Mode.WAKE) }
        body.addView(wakeMode)
        body.addView(gap(8))
        val ownerMode = button("OWNER VOICE ENROLLMENT • 8 SAMPLES")
        ownerMode.setOnClickListener { switchMode(Mode.OWNER) }
        body.addView(ownerMode)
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
        body.addView(label("Speak the displayed phrase once. Keep a short pause before and after. Use your natural voice; do not shout.", 12f, NexulaTheme.TEXT_SECONDARY))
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
        body.addView(gap(8))
        export = button("⇩  EXPORT TRAINING DATASET (ZIP)")
        export.setOnClickListener { requestDatasetExport() }
        body.addView(export)
        body.addView(gap(18))
        val warning = label(
            "TRAINING STATUS: This screen records labelled samples only. It does not train the ONNX wake model or authenticate the owner yet. Export the dataset after recording; model training and validation are a separate step. Do not rely on voice identity alone to authorize sensitive actions.",
            12f, NexulaTheme.WARNING
        )
        warning.setPadding(dp(12), dp(14), dp(12), dp(14))
        warning.background = NexulaTheme.panelBackground(this, false)
        body.addView(warning)
        body.addView(gap(8))
        body.addView(label("Privacy: recordings remain in private app storage until you explicitly export them. Export opens Android's save picker; nothing is uploaded automatically.", 11f, NexulaTheme.TEXT_SECONDARY))
        setContentView(page)
        NexulaTheme.applyTo(this)
    }

    private fun switchMode(value: Mode) {
        if (recording) return
        stopPlayback()
        mode = value
        index = 0
        refresh()
    }

    private fun refresh() {
        val total = prompts.size
        val saved = (0 until total).count { sampleFile(it).exists() }
        progress.text = (if (mode == Mode.WAKE) "NEXULA WAKE WORD" else "OWNER VOICE") +
            " • SAMPLE " + (index + 1) + "/" + total + " • SAVED " + saved + "/" + total
        prompt.text = if (mode == Mode.WAKE) "Nexula\n\n" + wakeGuidance[index] else prompts[index]
        playback.isEnabled = sampleFile().exists()
        playback.alpha = if (playback.isEnabled) 1f else 0.45f
        export.isEnabled = saved > 0 && !recording
        export.alpha = if (export.isEnabled) 1f else 0.45f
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
        val phrase = prompts[index]
        val guidance = if (mode == Mode.WAKE) wakeGuidance[index] else "Owner voice sample"
        val duration = if (mode == Mode.WAKE) 2500 else 4500
        thread(name = "nexula-voice-training") {
            val error = try {
                val pcm = capture(duration)
                target.parentFile?.mkdirs()
                writeWav(target, pcm)
                writeManifest(target, phrase, guidance)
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

    private fun writeManifest(file: File, phrase: String, guidance: String) {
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
            .put("guidance", guidance)
            .put("sample_rate", RATE)
            .put("channels", 1)
            .put("format", "pcm_s16le_wav")
            .put("saved_at", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())))
        root.put("schema_version", 2).put("wake_phrase", "Nexula").put("samples", fresh)
        manifest.writeText(root.toString(2))
    }

    private fun requestDatasetExport() {
        val saved = prompts.indices.count { sampleFile(it).exists() }
        if (saved == 0) {
            Toast.makeText(this, "Record at least one sample before export.", Toast.LENGTH_SHORT).show()
            return
        }
        val name = if (mode == Mode.WAKE) "Nexula-Wake-Training" else "Nexula-Owner-Voice"
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "$name.zip")
        }
        try {
            startActivityForResult(intent, REQUEST_EXPORT)
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open Android save picker: " + e.message, Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_EXPORT || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        exportDataset(uri)
    }

    private fun exportDataset(uri: Uri) {
        export.isEnabled = false
        thread(name = "nexula-dataset-export") {
            val error = try {
                val files = folder.listFiles()?.filter { it.isFile && (it.extension.equals("wav", true) || it.name == "samples.json") }
                    ?: emptyList()
                check(files.isNotEmpty()) { "No recorded samples found" }
                contentResolver.openOutputStream(uri)?.use { raw ->
                    ZipOutputStream(raw).use { zip ->
                        val readme = "Nexula voice dataset\nMode: " + (if (mode == Mode.WAKE) "wake-word positive samples" else "owner voice enrollment") +
                            "\nFormat: 16 kHz, mono, PCM signed 16-bit WAV\nThese recordings are user-provided training data. They have not been used to train or validate a model.\n"
                        zip.putNextEntry(ZipEntry("README.txt"))
                        zip.write(readme.toByteArray(Charsets.UTF_8))
                        zip.closeEntry()
                        files.sortedBy { it.name }.forEach { file ->
                            zip.putNextEntry(ZipEntry(file.name))
                            FileInputStream(file).use { input -> input.copyTo(zip) }
                            zip.closeEntry()
                        }
                    }
                } ?: throw IllegalStateException("Could not write to selected destination")
                null
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
            runOnUiThread {
                export.isEnabled = true
                Toast.makeText(this, if (error == null) "Training dataset ZIP saved. Share it only where you intend." else "Export failed: " + error, Toast.LENGTH_LONG).show()
                refresh()
            }
        }
    }

    private fun playSample() {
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
