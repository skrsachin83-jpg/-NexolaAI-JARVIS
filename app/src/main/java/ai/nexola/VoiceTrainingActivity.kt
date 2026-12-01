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
        private const val RATE = 16000
        private val wakePrompts = listOf(
            "Nexula — normal voice", "Nexula — softer voice", "Nexula — louder voice",
            "Nexula — conversational voice", "Nexula — usual phone distance",
            "Nexula — a little farther away", "Nexula — clear and steady",
            "Nexula — slightly quicker", "Nexula — slightly slower", "Nexula — normal voice",
            "Nexula — relaxed voice", "Nexula — confident voice", "Nexula — quiet room",
            "Nexula — normal voice", "Nexula — softer voice", "Nexula — louder voice",
            "Nexula — conversational voice", "Nexula — clear and steady",
            "Nexula — normal voice", "Nexula — final natural sample"
        )
        private val ownerPrompts = listOf(
            "My voice is being enrolled for Nexula owner recognition.",
            "Nexula, this is my voice. Please recognize me as the owner.",
            "I am speaking naturally so Nexula can learn my voice characteristics.",
            "I want Nexula to distinguish my voice from other speakers.",
            "These recordings are stored privately on this phone.",
            "Nexula should request confirmation before sensitive actions.",
            "This is my personal voice enrollment sample.",
            "This is the final sample for my owner voice enrollment."
        )
    }

    private enum class Mode { WAKE, OWNER }
    private var mode = Mode.WAKE
    private var index = 0
    private var recording = false
    private var wakeWasActive = false
    private var player: MediaPlayer? = null
    private lateinit var prompt: TextView
    private lateinit var progress: TextView
    private lateinit var record: Button
    private lateinit var playback: Button
    private lateinit var next: Button

    private val prompts: List<String>
        get() = if (mode == Mode.WAKE) wakePrompts else ownerPrompts

    private val folder: File
        get() = File(filesDir, if (mode == Mode.WAKE) "voice_training/jarvis_wake" else "voice_training/owner_enrollment")

    private fun sampleFile(i: Int = index) = File(folder, "sample_%02d.wav".format(Locale.US, i + 1))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wakeWasActive = WakeWordService.isActive()
        if (wakeWasActive) WakeWordService.pause(this)
        buildScreen()
        refresh()
    }

    override fun onDestroy() {
        stopPlayback()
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
        body.addView(gap(16))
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
        body.addView(gap(18))
        val export = button("EXPORT VOICE DATASET (.ZIP)")
        export.setOnClickListener { exportDataset() }
        body.addView(export)
        body.addView(gap(18))
        val warning = label(
            "IMPORTANT: These recordings are training data only. They do not instantly change the bundled wake model. The bundled ONNX model is configured for the Nexula wake phrase. These recordings do not update that model; model retraining and validation are a separate step. Owner samples are collected for a future speaker-verification model; Nexula does NOT authenticate speakers yet.",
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
        index = 0
        refresh()
    }

    private fun refresh() {
        val total = prompts.size
        val saved = (0 until total).count { sampleFile(it).exists() }
        progress.text = (if (mode == Mode.WAKE) "JARVIS WAKE WORD" else "OWNER VOICE") +
            " • SAMPLE " + (index + 1) + "/" + total + " • SAVED " + saved + "/" + total
        prompt.text = prompts[index]
        playback.isEnabled = sampleFile().exists()
        playback.alpha = if (playback.isEnabled) 1f else 0.45f
        record.isEnabled = !recording
        next.isEnabled = !recording
        next.text = if (index == total - 1) "FINISH / REVIEW SAMPLES" else "NEXT SAMPLE"
    }

    private fun recordSample() {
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
        val duration = if (mode == Mode.WAKE) 2500 else 4500
        thread(name = "nexula-voice-training") {
            val error = try {
                val pcm = capture(duration)
                target.parentFile?.mkdirs()
                writeWav(target, pcm)
                writeManifest(target, phrase)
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

    private fun writeManifest(file: File, phrase: String) {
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
            .put("sample_rate", RATE)
            .put("channels", 1)
            .put("format", "pcm_s16le_wav")
            .put("saved_at", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())))
        root.put("schema_version", 1).put("samples", fresh)
        manifest.writeText(root.toString(2))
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
                        zip.write("Nexula wake phrase dataset. 16 kHz mono PCM WAV. These are labelled recordings, not a trained model. Owner samples are not authentication credentials.".toByteArray(Charsets.UTF_8))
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
