package ai.nexola

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

/** A separate audition screen; it does not alter the existing cloud voice assignments. */
class KokoroVoiceStudioActivity : Activity() {
    private lateinit var engine: KokoroOfflineVoice
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var voices: LinearLayout
    private lateinit var downloadButton: Button
    private lateinit var loadButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine = KokoroOfflineVoice(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 32, 36, 32)
        }
        val title = TextView(this).apply {
            text = "Kokoro Offline Voice Studio"
            textSize = 22f
        }
        status = TextView(this).apply {
            text = "पहली बार लगभग 300 MB मॉडल डाउनलोड करना होगा। मॉडल Nexula के निजी स्टोरेज में रहेगा।"
            textSize = 14f
            setPadding(0, 18, 0, 18)
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            visibility = ProgressBar.GONE
        }
        downloadButton = Button(this).apply {
            text = "Download Offline Voice Model"
            setOnClickListener {
                isEnabled = false
                status.text = "मॉडल डाउनलोड हो रहा है… ऐप बंद न करें।"
                progress.visibility = ProgressBar.VISIBLE
                engine.downloadModel()
            }
        }
        loadButton = Button(this).apply {
            text = "Load Kokoro Engine"
            isEnabled = false
            setOnClickListener {
                isEnabled = false
                status.text = "Kokoro मॉडल फोन में लोड हो रहा है…"
                engine.initialize()
            }
        }
        voices = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = false
            isFocusable = false
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isClickable = false
            isFocusable = false
            addView(voices)
        }

        root.addView(title)
        root.addView(status)
        root.addView(progress, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        root.addView(downloadButton)
        root.addView(loadButton)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)

        engine.onProgress = { done, total ->
            if (total > 0L) {
                progress.progress = ((done * 1000L) / total).toInt().coerceIn(0, 1000)
                status.text = "डाउनलोड: ${formatMb(done)} / ${formatMb(total)} MB"
            } else {
                status.text = "डाउनलोड: ${formatMb(done)} MB"
            }
            if (engine.isModelInstalled) {
                status.text = "मॉडल फोन में सुरक्षित सेव हो गया है। अब इंजन लोड करें।"
                downloadButton.isEnabled = false
                loadButton.isEnabled = true
                progress.visibility = ProgressBar.GONE
            }
        }
        engine.onReady = {
            status.text = "Kokoro तैयार है। हर आवाज़ को सुनकर जाँचें; अभी किसी Avatar की आवाज़ नहीं बदली गई है।"
            renderVoices()
        }
        engine.onSpeakStart = { id -> status.text = "अब सुनें: $id" }
        engine.onSpeakDone = { id -> status.text = "टेस्ट पूरा: $id" }
        engine.onError = { error ->
            status.text = "समस्या: $error"
            downloadButton.isEnabled = !engine.isModelInstalled
            loadButton.isEnabled = engine.isModelInstalled && !engine.isReady
        }

        if (engine.isModelInstalled) {
            status.text = "मॉडल पहले से इस ऐप के निजी स्टोरेज में मौजूद है।"
            downloadButton.isEnabled = false
            loadButton.isEnabled = true
        }
    }

    private fun renderVoices() {
        voices.removeAllViews()
        val ids = engine.availableVoiceIds()
        val hindi = ids.filter { it.startsWith("h") }
        val english = ids.filterNot { it.startsWith("h") }
        addSection("हिंदी आवाज़ें", hindi)
        addSection("अन्य आवाज़ें", english)
        if (ids.isEmpty()) status.text = "इस मॉडल में कोई voice ID उपलब्ध नहीं हुई।"
    }

    private fun addSection(label: String, ids: List<String>) {
        if (ids.isEmpty()) return
        val heading = TextView(this).apply {
            text = label
            textSize = 18f
            setPadding(0, 24, 0, 8)
        }
        voices.addView(heading)
        ids.forEach { id ->
            val button = Button(this).apply {
                text = "▶  $id — सुनें"
                gravity = Gravity.CENTER_VERTICAL
                isEnabled = true
                isClickable = true
                isFocusable = true
                minHeight = (52 * resources.displayMetrics.density).toInt()
                setOnClickListener {
                    status.text = "$id चुनी गई — आवाज़ टेस्ट शुरू हो रहा है…"
                    val sample = if (id.startsWith("h")) {
                        "नमस्कार सर। मैं Nexula की ऑफलाइन आवाज़ हूँ।"
                    } else {
                        "Good morning, Sir. This is a local Kokoro voice test."
                    }
                    engine.speak(sample, id, id)
                }
            }
            voices.addView(button)
        }
    }

    private fun formatMb(bytes: Long): String =
        String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0))

    override fun onDestroy() {
        engine.close()
        super.onDestroy()
    }
}
