package ai.nexola

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Explicitly-started meeting recorder. It never starts from boot, wake word, or app launch.
 * Audio is held in memory in short WAV chunks and is not persisted to disk.
 */
class MeetingNotesService : Service() {
    companion object {
        const val ACTION_START = "ai.nexola.meetingnotes.START"
        const val ACTION_STOP = "ai.nexola.meetingnotes.STOP"
        const val ACTION_FINISHED = "ai.nexola.meetingnotes.FINISHED"
        const val EXTRA_RESUME_WAKE = "resume_wake_after_notes"
        private const val CHANNEL_ID = "meeting_notes_recording"
        private const val NOTIFICATION_ID = 8802
        private const val SAMPLE_RATE = 16_000
        private const val CHUNK_MILLIS = 10_000
        private const val MAX_CHUNKS_QUEUED = 20
        private const val API = "https://nexolaai.skrsachin83.workers.dev"
        private const val ORIGIN = "https://nexolaai.web1337.net"
    }

    @Volatile private var stopRequested = false
    @Volatile private var recordingFinished = false
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var sessionStarted = false
    private val chunks = ArrayBlockingQueue<ByteArray>(MAX_CHUNKS_QUEUED)
    private val transcript = StringBuilder()
    private var sessionError: String? = null
    private var resumeWakeAfterSession = false
    private val prefs by lazy { getSharedPreferences("nexolaai", MODE_PRIVATE) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRequested = true
            updateNotification("Stopping recording and transcribing the final chunk", true)
            try { recorder?.stop() } catch (_: Exception) {}
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START || sessionStarted) return START_NOT_STICKY
        sessionStarted = true
        resumeWakeAfterSession = intent.getBooleanExtra(EXTRA_RESUME_WAKE, false)
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return START_NOT_STICKY
        }
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Recording meeting notes", true))
        thread(name = "MeetingNotesCapture") { captureSession() }
        return START_NOT_STICKY
    }

    private fun captureSession() {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            finishWithError("Microphone configuration is unavailable.")
            return
        }
        val audio = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer * 2, SAMPLE_RATE * 2)
            )
        } catch (error: Exception) {
            finishWithError("Could not open the microphone: ${error.message ?: "unknown error"}")
            return
        }
        if (audio.state != AudioRecord.STATE_INITIALIZED) {
            audio.release()
            finishWithError("Microphone initialization failed.")
            return
        }
        recorder = audio
        val consumer = thread(name = "MeetingNotesTranscription") { consumeChunks() }
        try {
            audio.startRecording()
            val readBuffer = ByteArray(maxOf(2048, minBuffer))
            var chunk = ByteArrayOutputStream()
            var chunkBytes = 0
            val targetBytes = SAMPLE_RATE * 2 * CHUNK_MILLIS / 1000
            while (!stopRequested) {
                val count = audio.read(readBuffer, 0, readBuffer.size)
                if (count > 0) {
                    chunk.write(readBuffer, 0, count)
                    chunkBytes += count
                    if (chunkBytes >= targetBytes) {
                        if (!chunks.offer(chunk.toByteArray())) {
                            sessionError = "Transcription is falling behind; recording was stopped to protect the session."
                            stopRequested = true
                            break
                        }
                        chunk = ByteArrayOutputStream()
                        chunkBytes = 0
                    }
                } else if (count < 0 && !stopRequested) {
                    sessionError = "Microphone read failed ($count)."
                    break
                }
            }
            if (chunkBytes >= SAMPLE_RATE * 2 * 2) {
                if (!chunks.offer(chunk.toByteArray())) {
                    sessionError = "The final audio chunk could not be queued for transcription."
                }
            }
        } catch (error: Exception) {
            if (!stopRequested) sessionError = "Recording failed: ${error.message ?: "unknown error"}"
        } finally {
            try { if (audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) audio.stop() } catch (_: Exception) {}
            audio.release()
            recorder = null
            recordingFinished = true
        }
        try { consumer.join(TimeUnit.MINUTES.toMillis(8)) } catch (_: InterruptedException) {}
        if (consumer.isAlive) {
            consumer.interrupt()
            finishWithError("Transcription took too long. Please try a shorter meeting.")
            return
        }
        if (transcript.isBlank()) {
            finishWithError(sessionError ?: "No speech was transcribed. No meeting summary was saved.")
            return
        }
        updateNotification("Preparing summary", true)
        val summary = summarize(transcript.toString())
        if (summary.isNullOrBlank()) {
            finishWithError(sessionError ?: "The Worker could not summarize this meeting. Transcript was not saved.")
            return
        }
        saveSummary(summary)
        val done = Intent(ACTION_FINISHED).setPackage(packageName)
            .putExtra("success", true)
            .putExtra("message", "Meeting summary saved on this device.")
        sendBroadcast(done)
        updateNotification("Meeting summary saved on this device", false)
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    private fun consumeChunks() {
        while (!recordingFinished || chunks.isNotEmpty()) {
            val pcm = try { chunks.poll(1, TimeUnit.SECONDS) } catch (_: InterruptedException) { null }
            if (pcm == null) continue
            val wav = pcmToWav(pcm, SAMPLE_RATE)
            val text = transcribe(wav)
            if (!text.isNullOrBlank()) {
                if (transcript.isNotEmpty()) transcript.append(' ')
                transcript.append(text.trim())
            } else if (sessionError == null) {
                sessionError = "One or more audio chunks could not be transcribed."
            }
        }
    }

    private fun transcribe(wav: ByteArray): String? {
        val payload = JSONObject()
            .put("mimeType", "audio/wav")
            .put("audio", Base64.encodeToString(wav, Base64.NO_WRAP))
        return postJson("$API/stt", payload, 45_000)?.optString("text")?.trim()
    }

    private fun summarize(text: String): String? {
        val userId = prefs.getString("userId", null) ?: (
            "user_" + UUID.randomUUID().toString().replace("-", "").take(16)
        ).also { prefs.edit().putString("userId", it).apply() }
        val prompt = """
            Summarize these meeting notes in the same language as the transcript.
            Return clear sections with exactly these headings:
            SUMMARY
            DECISIONS
            ACTION ITEMS
            Keep names, dates, owners and deadlines only when clearly present. Do not invent missing owners or decisions.
            If a section has no content, write "None recorded".
            
            TRANSCRIPT:
            ${text.take(100_000)}
        """.trimIndent()
        val messages = JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
        val payload = JSONObject()
            .put("userId", userId)
            .put("conversationId", "meeting-" + UUID.randomUUID())
            .put("message", "Summarize meeting notes")
            .put("engine", "auto")
            .put("messages", messages)
        return postJson("$API/chat", payload, 90_000)?.optString("reply")?.trim()
    }

    private fun postJson(endpoint: String, payload: JSONObject, timeout: Int): JSONObject? {
        var connection: HttpURLConnection? = null
        return try {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000
                readTimeout = timeout
                doOutput = true
                setRequestProperty("Origin", ORIGIN)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            connection = conn
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: return null
            if (code !in 200..299) return null
            JSONObject(body)
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun saveSummary(summary: String) {
        val notes = try { JSONArray(prefs.getString("meeting_notes", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        notes.put(JSONObject()
            .put("id", UUID.randomUUID().toString())
            .put("createdAt", System.currentTimeMillis())
            .put("summary", summary))
        val trimmed = JSONArray()
        val start = (notes.length() - 50).coerceAtLeast(0)
        for (index in start until notes.length()) trimmed.put(notes.getJSONObject(index))
        prefs.edit().putString("meeting_notes", trimmed.toString()).apply()
    }

    private fun finishWithError(message: String) {
        sendBroadcast(Intent(ACTION_FINISHED).setPackage(packageName)
            .putExtra("success", false).putExtra("message", message))
        updateNotification(message, false)
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    private fun pcmToWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val out = ByteArrayOutputStream(44 + pcm.size)
        fun writeInt(value: Int) {
            out.write(value and 0xff); out.write((value shr 8) and 0xff)
            out.write((value shr 16) and 0xff); out.write((value shr 24) and 0xff)
        }
        fun writeShort(value: Int) { out.write(value and 0xff); out.write((value shr 8) and 0xff) }
        out.write("RIFF".toByteArray()); writeInt(36 + pcm.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); writeInt(16); writeShort(1); writeShort(1)
        writeInt(sampleRate); writeInt(sampleRate * 2); writeShort(2); writeShort(16)
        out.write("data".toByteArray()); writeInt(pcm.size); out.write(pcm)
        return out.toByteArray()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, "Meeting Notes recording", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Visible status while Meeting Notes is actively recording." })
        }
    }

    private fun buildNotification(message: String, recording: Boolean): Notification {
        val stopIntent = Intent(this, MeetingNotesService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 8803, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        )
        val openIntent = PendingIntent.getActivity(
            this, 8804, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else Notification.Builder(this)
        builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Nexula Meeting Notes")
            .setContentText(message)
            .setContentIntent(openIntent)
            .setOngoing(recording)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
        if (recording) builder.addAction(Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_pause),
            "Stop", stopPending
        ).build())
        return builder.build()
    }

    private fun updateNotification(message: String, recording: Boolean) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(message, recording))
    }

    override fun onDestroy() {
        stopRequested = true
        try { recorder?.stop() } catch (_: Exception) {}
        // Resume only the already-enabled wake feature; this service never enables it.
        if (resumeWakeAfterSession &&
            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { WakeWordService.start(this) }
        }
        super.onDestroy()
    }
}
