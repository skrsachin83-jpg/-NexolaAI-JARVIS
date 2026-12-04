package ai.nexola

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/*
 * NEXULA WAKE WORD ENGINE  (pure Kotlin, no Android classes)
 * ---------------------------------------------------------------
 * Port of the official heed-wakeword reference
 *   heed/audio.py  +  examples/inference_browser/{preprocessing,wakeword}.js
 *
 * Chain (per 100 ms chunk of 16 kHz mono audio, float -1..1):
 *   causal HPF 100 Hz (8th-order Butterworth) + 50 Hz + 60 Hz notch
 *   -> 1 second ring buffer
 *   -> STFT (n_fft 512, Hann 400, hop 160, centered, reflect pad)
 *   -> 40 mel bins, log(max(power, 1e-9))
 *   -> CMN (subtract per-bin mean over time)
 *   -> model input [1, 40, 101]   (101 = 16000/160 + 1, JSON "window_frames":100 is the hop count)
 *   -> logit -> sigmoid -> prob; trigger = prob > threshold for N frames in a row.
 */

object WakeDsp {
    const val SAMPLE_RATE = 16000
    const val N_FFT = 512
    const val WIN_LENGTH = 400
    const val HOP = 160
    const val N_MELS = 40
    const val N_FRAMES = 101
    const val N_BINS = 257
    const val WINDOW_SAMPLES = 16000
    const val MEL_FMIN_HZ = 0.0
    const val MEL_FMAX_HZ = 8000.0

    // Filter coefficients: scipy.signal designs, copied from heed filter-coeffs.js
    // (HPF = butter(8, 100 Hz, highpass) as 4 SOS sections, notch = iirnotch(f, Q=30)).
    val HPF_SECTIONS: Array<DoubleArray> = arrayOf(
        doubleArrayOf(0.9042459858119793, -1.8084919716239587, 0.9042459858119793, -1.9243597360235134, 0.9258444923331056),
        doubleArrayOf(1.0, -2.0, 1.0, -1.935283933705594, 0.9367771186738887),
        doubleArrayOf(1.0, -2.0, 1.0, -1.9557989964479017, 0.9573080099893462),
        doubleArrayOf(1.0, -2.0, 1.0, -1.9832678076605255, 0.9847980149995752)
    )
    val HPF_ZI: Array<DoubleArray> = arrayOf(
        doubleArrayOf(-0.9042459858119207, 0.9042459858119251),
        doubleArrayOf(0.0, 0.0),
        doubleArrayOf(0.0, 0.0),
        doubleArrayOf(0.0, 0.0)
    )
    val NOTCH50_SECTIONS: Array<DoubleArray> = arrayOf(
        doubleArrayOf(0.9996728578106041, -1.9989603227048798, 0.9996728578106046, -1.9989603227048796, 0.9993457156212082)
    )
    val NOTCH50_ZI: Array<DoubleArray> = arrayOf(
        doubleArrayOf(0.00032714218982763185, 0.0003271421889648693)
    )
    val NOTCH60_SECTIONS: Array<DoubleArray> = arrayOf(
        doubleArrayOf(0.9996074550501642, -1.9986599884535616, 0.9996074550501639, -1.9986599884535616, 0.999214910100328)
    )
    val NOTCH60_ZI: Array<DoubleArray> = arrayOf(
        doubleArrayOf(0.0003925449500836464, 0.0003925449495881815)
    )

    /** torch.hann_window(400), periodic. */
    val HANN: DoubleArray = DoubleArray(WIN_LENGTH) { n ->
        0.5 - 0.5 * cos(2.0 * PI * n / WIN_LENGTH)
    }

    /** Hann window centered inside the 512-point FFT frame (torch.stft does the same). */
    val FRAME_WINDOW: DoubleArray = DoubleArray(N_FFT).also { w ->
        val off = (N_FFT - WIN_LENGTH) / 2
        for (n in 0 until WIN_LENGTH) w[off + n] = HANN[n]
    }

    private fun hzToMel(hz: Double): Double = 2595.0 * log10(1.0 + hz / 700.0)
    private fun melToHz(m: Double): Double = 700.0 * (10.0.pow(m / 2595.0) - 1.0)

    /** First FFT bin of each mel triangle, and its weights (triangles are contiguous). */
    val MEL_START: IntArray
    val MEL_WEIGHTS: Array<DoubleArray>

    init {
        val melMin = hzToMel(MEL_FMIN_HZ)
        val melMax = hzToMel(MEL_FMAX_HZ)
        val hzPts = DoubleArray(N_MELS + 2) { i ->
            melToHz(melMin + (melMax - melMin) * i / (N_MELS + 1))
        }
        val freqs = DoubleArray(N_BINS) { k -> k * (SAMPLE_RATE / 2.0) / (N_FFT / 2) }
        val starts = IntArray(N_MELS)
        val weights = Array(N_MELS) { DoubleArray(0) }
        for (m in 0 until N_MELS) {
            val left = hzPts[m]
            val center = hzPts[m + 1]
            val right = hzPts[m + 2]
            var first = -1
            var last = -1
            val w = DoubleArray(N_BINS)
            for (k in 0 until N_BINS) {
                val rising = (freqs[k] - left) / (center - left + 1e-9)
                val falling = (right - freqs[k]) / (right - center + 1e-9)
                val v = max(0.0, min(rising, falling))
                w[k] = v
                if (v > 0.0) {
                    if (first < 0) first = k
                    last = k
                }
            }
            if (first < 0) {
                starts[m] = 0
                weights[m] = DoubleArray(0)
            } else {
                starts[m] = first
                weights[m] = w.copyOfRange(first, last + 1)
            }
        }
        MEL_START = starts
        MEL_WEIGHTS = weights
    }
}

/** Causal biquad cascade (Direct Form II Transposed), state kept across chunks. */
private class BiquadStage(
    private val sections: Array<DoubleArray>,
    private val zi: Array<DoubleArray>
) {
    private val s1 = DoubleArray(sections.size)
    private val s2 = DoubleArray(sections.size)
    private var inited = false

    fun reset() {
        java.util.Arrays.fill(s1, 0.0)
        java.util.Arrays.fill(s2, 0.0)
        inited = false
    }

    /** Filters x[0 until len] in place. */
    fun process(x: DoubleArray, len: Int) {
        if (len <= 0) return
        if (!inited) {
            val x0 = x[0]
            for (s in sections.indices) {
                s1[s] = zi[s][0] * x0
                s2[s] = zi[s][1] * x0
            }
            inited = true
        }
        for (s in sections.indices) {
            val sec = sections[s]
            val b0 = sec[0]
            val b1 = sec[1]
            val b2 = sec[2]
            val a1 = sec[3]
            val a2 = sec[4]
            var t1 = s1[s]
            var t2 = s2[s]
            for (i in 0 until len) {
                val xi = x[i]
                val y = b0 * xi + t1
                t1 = b1 * xi + t2 - a1 * y
                t2 = b2 * xi - a2 * y
                x[i] = y
            }
            s1[s] = t1
            s2[s] = t2
        }
    }
}

/** Streaming preprocessor: audio chunks in, [40 x 101] CMN log-mel out. */
class StreamingPreprocessor {
    private val stages = arrayOf(
        BiquadStage(WakeDsp.HPF_SECTIONS, WakeDsp.HPF_ZI),
        BiquadStage(WakeDsp.NOTCH50_SECTIONS, WakeDsp.NOTCH50_ZI),
        BiquadStage(WakeDsp.NOTCH60_SECTIONS, WakeDsp.NOTCH60_ZI)
    )

    /** Last 1 second of FILTERED audio (what the model actually sees). */
    val filteredBuffer = FloatArray(WakeDsp.WINDOW_SAMPLES)

    private var tmp = DoubleArray(4096)
    private val re = DoubleArray(WakeDsp.N_FFT)
    private val im = DoubleArray(WakeDsp.N_FFT)
    private val power = DoubleArray(WakeDsp.N_BINS)
    private val output = FloatArray(WakeDsp.N_MELS * WakeDsp.N_FRAMES)

    fun reset() {
        for (s in stages) s.reset()
        java.util.Arrays.fill(filteredBuffer, 0f)
    }

    /** Filter new audio once (causal, stateful) and append to the 1 s ring buffer. */
    fun ingest(chunk: FloatArray, len: Int) {
        if (len <= 0) return
        if (tmp.size < len) tmp = DoubleArray(len)
        for (i in 0 until len) tmp[i] = chunk[i].toDouble()
        for (s in stages) s.process(tmp, len)

        val w = WakeDsp.WINDOW_SAMPLES
        if (len >= w) {
            val start = len - w
            for (i in 0 until w) filteredBuffer[i] = tmp[start + i].toFloat()
        } else {
            System.arraycopy(filteredBuffer, len, filteredBuffer, 0, w - len)
            for (i in 0 until len) filteredBuffer[w - len + i] = tmp[i].toFloat()
        }
    }

    /** Full 101-frame log-mel + CMN of the current 1 s window. Returned array is reused. */
    fun computeMel(): FloatArray {
        val nFrames = WakeDsp.N_FRAMES
        val nMels = WakeDsp.N_MELS
        var peak = 0f
        for (sample in filteredBuffer) peak = max(peak, kotlin.math.abs(sample))
        val peakScale = if (peak > 1e-6f) 1.0 / peak.toDouble() else 1.0
        for (i in 0 until nFrames) computeFrame(i, peakScale)
        // CMN per mel bin
        for (m in 0 until nMels) {
            val base = m * nFrames
            var sum = 0.0
            for (f in 0 until nFrames) sum += output[base + f]
            val mean = (sum / nFrames).toFloat()
            for (f in 0 until nFrames) output[base + f] = output[base + f] - mean
        }
        return output
    }

    private fun computeFrame(i: Int, peakScale: Double) {
        val nFft = WakeDsp.N_FFT
        val w = WakeDsp.WINDOW_SAMPLES
        val win = WakeDsp.FRAME_WINDOW
        val lo = i * WakeDsp.HOP - (nFft shr 1)
        for (n in 0 until nFft) {
            var s = lo + n
            if (s < 0) s = -s else if (s >= w) s = 2 * (w - 1) - s
            if (s < 0) s = 0 else if (s >= w) s = w - 1
            re[n] = filteredBuffer[s] * peakScale * win[n]
            im[n] = 0.0
        }
        Fft512.transform(re, im)
        for (k in 0 until WakeDsp.N_BINS) power[k] = re[k] * re[k] + im[k] * im[k]

        for (m in 0 until WakeDsp.N_MELS) {
            val start = WakeDsp.MEL_START[m]
            val wts = WakeDsp.MEL_WEIGHTS[m]
            var acc = 0.0
            for (p in wts.indices) acc += wts[p] * power[start + p]
            output[m * WakeDsp.N_FRAMES + i] = ln(if (acc > 1e-9) acc else 1e-9).toFloat()
        }
    }
}

/** Per-name model configuration; each model retains its own trigger state. */
data class WakeModelConfig(
    val id: String,
    @Volatile var threshold: Float,
    val consecutiveFrames: Int = 2,
    val refractorySeconds: Double = 0.7
)

data class WakeModelOutput(val id: String, val probability: Float, val margin: Float)
data class WakeCallCandidate(val id: String, val probability: Float, val margin: Float)

/**
 * Multi-model detector. Filtering, peak normalization, log-mel and CMN are computed once
 * per audio window; all loaded name scorers receive the same [40,101] feature array.
 */
class MultiWakeWordDetector(
    private val models: List<Pair<WakeModelConfig, WakeScorer>>,
    private val globalRefractorySeconds: Double = 1.5,
    private val rmsThresholdDbfs: Double = -55.0,
    private val voiceBandMinFraction: Double = 0.15
) {
    private val pre = StreamingPreprocessor()
    private val above = IntArray(models.size)
    private val lastModelTrigger = DoubleArray(models.size) { Double.NEGATIVE_INFINITY }
    private var lastGlobalTrigger = Double.NEGATIVE_INFINITY

    fun reset() {
        pre.reset()
        above.fill(0)
        lastModelTrigger.fill(Double.NEGATIVE_INFINITY)
        lastGlobalTrigger = Double.NEGATIVE_INFINITY
    }

    fun armedNames(): List<String> = models.map { it.first.id }

    fun setThreshold(id: String, value: Float): Boolean {
        val model = models.firstOrNull { it.first.id.equals(id, ignoreCase = true) } ?: return false
        model.first.threshold = value.coerceIn(0.05f, 0.99f)
        return true
    }

    fun step(chunk: FloatArray, len: Int, nowSec: Double): WakeCallCandidate? {
        pre.ingest(chunk, len)
        val fb = pre.filteredBuffer
        var sumSq = 0.0
        var peak = 0.0
        for (v in fb) {
            val a = kotlin.math.abs(v.toDouble())
            if (a > peak) peak = a
            sumSq += v.toDouble() * v.toDouble()
        }
        val rms = sqrt(sumSq / fb.size)
        val rmsDbfs = if (rms < 1e-9) Double.NEGATIVE_INFINITY else 20.0 * log10(rms)
        var pass = rmsDbfs >= rmsThresholdDbfs
        if (pass) {
            val aLp = 0.936
            var yLp = 0.0
            var bandSumSq = 0.0
            for (v in fb) {
                yLp += aLp * (v - yLp)
                bandSumSq += yLp * yLp
            }
            pass = bandSumSq / (sumSq + 1e-12) >= voiceBandMinFraction
        }
        if (!pass || nowSec - lastGlobalTrigger <= globalRefractorySeconds) {
            if (!pass) above.fill(0)
            return null
        }

        // One common feature tensor is reused read-only by every loaded model.
        val mel = pre.computeMel()
        var best: WakeCallCandidate? = null
        for (i in models.indices) {
            val (cfg, scorer) = models[i]
            val logit = scorer.logit(mel)
            val probability = (1.0 / (1.0 + exp(-logit.toDouble()))).toFloat()
            if (probability >= cfg.threshold) above[i]++ else above[i] = 0
            val ready = above[i] >= cfg.consecutiveFrames &&
                nowSec - lastModelTrigger[i] >= cfg.refractorySeconds
            if (ready) {
                val margin = probability - cfg.threshold
                if (best == null || margin > best.margin) {
                    best = WakeCallCandidate(cfg.id, probability, margin)
                }
            }
        }
        if (best != null) {
            val selected = models.indexOfFirst { it.first.id == best.id }
            above.fill(0)
            lastModelTrigger[selected] = nowSec
            lastGlobalTrigger = nowSec
        }
        return best
    }

    fun close() { models.forEach { try { it.second.close() } catch (_: Exception) {} } }
}

/** In-place radix-2 FFT, N = 512, forward (exp(-2 pi i k n / N)), unnormalized. */
private object Fft512 {
    private const val N = WakeDsp.N_FFT
    private val rev = IntArray(N)
    private val cosT = DoubleArray(N / 2)
    private val sinT = DoubleArray(N / 2)

    init {
        val log2 = 9 // 2^9 = 512
        for (i in 0 until N) {
            var x = i
            var y = 0
            for (j in 0 until log2) {
                y = (y shl 1) or (x and 1)
                x = x shr 1
            }
            rev[i] = y
        }
        for (k in 0 until N / 2) {
            val a = -2.0 * PI * k / N
            cosT[k] = cos(a)
            sinT[k] = kotlin.math.sin(a)
        }
    }

    fun transform(re: DoubleArray, im: DoubleArray) {
        for (i in 0 until N) {
            val j = rev[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= N) {
            val half = len shr 1
            val step = N / len
            var i = 0
            while (i < N) {
                var tw = 0
                for (k in 0 until half) {
                    val wr = cosT[tw]
                    val wi = sinT[tw]
                    val a = i + k
                    val b = a + half
                    val xr = re[b] * wr - im[b] * wi
                    val xi = re[b] * wi + im[b] * wr
                    re[b] = re[a] - xr
                    im[b] = im[a] - xi
                    re[a] += xr
                    im[a] += xi
                    tw += step
                }
                i += len
            }
            len = len shl 1
        }
    }
}

/** Runtime knobs, normally read from wake.json. */
class WakeConfig(
    var threshold: Float,
    val consecutiveFrames: Int = 2,
    val refractorySeconds: Double = 0.7,
    val rmsThresholdDbfs: Double = -55.0,
    val voiceBandMinFraction: Double = 0.15
)

/** Turns a [40 x 101] mel tensor into a logit. Implemented by OnnxWakeScorer. */
interface WakeScorer {
    fun logit(mel: FloatArray): Float
    fun close()
}

class WakeStepResult(
    val prob: Float,
    val triggered: Boolean,
    val gated: Boolean,
    val rmsDbfs: Double,
    val bandFraction: Double
)

/** Streaming detector = preprocessor + energy gate + model + trigger logic. */
class WakeWordDetector(private val cfg: WakeConfig, private val scorer: WakeScorer) {
    private val pre = StreamingPreprocessor()
    private var aboveCount = 0
    private var lastTriggerSec = Double.NEGATIVE_INFINITY

    fun reset() {
        pre.reset()
        aboveCount = 0
        lastTriggerSec = Double.NEGATIVE_INFINITY
    }

    /** Process [len] new samples (float -1..1, 16 kHz mono). nowSec = monotonic seconds. */
    fun step(chunk: FloatArray, len: Int, nowSec: Double): WakeStepResult {
        // Always ingest: keeps the causal filter and the 1 s buffer continuous.
        pre.ingest(chunk, len)

        // Energy gate on the FILTERED 1 s window (same as heed.infer / wakeword.js).
        val fb = pre.filteredBuffer
        var sumSq = 0.0
        for (i in fb.indices) {
            val v = fb[i].toDouble()
            sumSq += v * v
        }
        val rms = sqrt(sumSq / fb.size)
        val rmsDbfs = if (rms < 1e-9) Double.NEGATIVE_INFINITY else 20.0 * log10(rms)
        var bandFrac = 0.0
        var pass = rmsDbfs >= cfg.rmsThresholdDbfs
        if (pass) {
            // One-pole low-pass at ~7 kHz: the 100 Hz side is already removed by the HPF.
            val aLp = 0.936
            var yLp = 0.0
            var bandSumSq = 0.0
            for (i in fb.indices) {
                yLp += aLp * (fb[i] - yLp)
                bandSumSq += yLp * yLp
            }
            bandFrac = bandSumSq / (sumSq + 1e-12)
            pass = bandFrac >= cfg.voiceBandMinFraction
        }
        if (!pass) {
            aboveCount = 0
            return WakeStepResult(0f, false, true, rmsDbfs, bandFrac)
        }

        val mel = pre.computeMel()
        val logit = scorer.logit(mel)
        val prob = (1.0 / (1.0 + exp(-logit.toDouble()))).toFloat()

        if (prob > cfg.threshold) aboveCount++ else aboveCount = 0

        var triggered = false
        if (aboveCount >= cfg.consecutiveFrames && nowSec - lastTriggerSec > cfg.refractorySeconds) {
            triggered = true
            lastTriggerSec = nowSec
            aboveCount = 0
        }
        return WakeStepResult(prob, triggered, false, rmsDbfs, bandFrac)
    }
}
