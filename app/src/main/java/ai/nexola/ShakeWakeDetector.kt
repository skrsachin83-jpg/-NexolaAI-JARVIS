package ai.nexola

/** Small, deterministic double-shake gate; sensor sampling and sensitivity stay in the service. */
class ShakeWakeDetector(
    private val windowMs: Long = 1_200L,
    private val peakDebounceMs: Long = 450L
) {
    private var firstShakeAtMs = -1L
    private var lastPeakAtMs = -1_000L

    /** Returns true only after two threshold-crossing peaks inside [windowMs]. */
    fun addSample(force: Float, threshold: Float, nowMs: Long): Boolean {
        if (firstShakeAtMs >= 0L && nowMs - firstShakeAtMs > windowMs) firstShakeAtMs = -1L
        if (force < threshold || nowMs - lastPeakAtMs < peakDebounceMs) return false
        lastPeakAtMs = nowMs
        if (firstShakeAtMs >= 0L && nowMs - firstShakeAtMs <= windowMs) {
            firstShakeAtMs = -1L
            return true
        }
        firstShakeAtMs = nowMs
        return false
    }

    fun reset() {
        firstShakeAtMs = -1L
        lastPeakAtMs = -1_000L
    }
}