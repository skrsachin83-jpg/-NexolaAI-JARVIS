package ai.nexola

import android.content.Context
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.max

/**
 * Optional owner-vs-other voice score using the separately trained owner.onnx.
 * This is an experimental convenience signal, NOT secure authentication.
 * It must never be the sole gate for payments, account access, or destructive actions.
 */
class OwnerVoiceVerifier(context: Context) : AutoCloseable {
    data class Result(
        val modelAvailable: Boolean,
        val probability: Float,
        val matchesOwner: Boolean,
        val message: String
    )

    private val threshold: Float
    private val scorer: WakeScorer?
    private val preprocessor = StreamingPreprocessor()

    init {
        val config = try {
            JSONObject(context.assets.open("owner.json").bufferedReader().use { it.readText() })
        } catch (_: Exception) {
            JSONObject()
        }
        threshold = config.optDouble("threshold", 0.70).toFloat()
        scorer = try {
            val bytes = context.assets.open("owner.onnx").use { it.readBytes() }
            OnnxWakeScorer(bytes)
        } catch (_: Exception) {
            null
        }
    }

    fun isAvailable(): Boolean = scorer != null

    /**
     * Supply at least one second of 16 kHz mono PCM. The loudest one-second
     * window is selected, matching the training script's segment selection.
     */
    fun verifyOwner(samples: ShortArray): Result {
        val model = scorer ?: return Result(
            modelAvailable = false,
            probability = 0f,
            matchesOwner = false,
            message = "Owner model is not installed. Train and install owner.onnx first."
        )
        if (samples.size < WakeDsp.SAMPLE_RATE) {
            return Result(false, 0f, false, "At least one second of voice audio is required.")
        }
        val window = WakeDsp.SAMPLE_RATE
        val step = WakeDsp.SAMPLE_RATE / 4
        var bestStart = 0
        var bestEnergy = -1.0
        var start = 0
        while (start + window <= samples.size) {
            var energy = 0.0
            for (i in start until start + window) {
                val v = samples[i] / 32768.0
                energy += v * v
            }
            if (energy > bestEnergy) {
                bestEnergy = energy
                bestStart = start
            }
            start += step
        }
        val chunk = FloatArray(window) { i -> samples[bestStart + i] / 32768f }
        preprocessor.reset()
        preprocessor.ingest(chunk, chunk.size)
        val logit = try {
            model.logit(preprocessor.computeMel())
        } catch (e: Exception) {
            return Result(true, 0f, false, "Owner model inference failed: " + (e.message ?: "unknown error"))
        }
        val probability = (1.0 / (1.0 + exp(-logit.toDouble()))).toFloat()
        return Result(
            modelAvailable = true,
            probability = probability,
            matchesOwner = probability >= threshold,
            message = if (probability >= threshold) "Voice resembles enrolled owner samples."
                else "Voice does not match the enrolled owner samples."
        )
    }

    override fun close() {
        try { scorer?.close() } catch (_: Exception) {}
    }
}
