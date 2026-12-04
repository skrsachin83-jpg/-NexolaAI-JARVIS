package ai.nexola

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class WakeWordEngineTest {

    private class CountingScorer(private val outputLogit: Float) : WakeScorer {
        var calls = 0
        override fun logit(mel: FloatArray): Float {
            calls++
            assertEquals(WakeDsp.N_MELS * WakeDsp.N_FRAMES, mel.size)
            assertTrue(mel.all { it.isFinite() })
            return outputLogit
        }
        override fun close() {}
    }


    private class FixedScorer(private val value: Float) : WakeScorer {
        override fun logit(mel: FloatArray): Float = value
        override fun close() {}
    }

    private fun voicedChunk() = FloatArray(1600) { index ->
        (0.15 * sin(2.0 * PI * 1000.0 * index / WakeDsp.SAMPLE_RATE)).toFloat()
    }

    @Test
    fun multiModelConflictChoosesLargestProbabilityMinusThreshold() {
        val detector = MultiWakeWordDetector(listOf(
            WakeModelConfig("JARVIS", 0.50f, consecutiveFrames = 1) to FixedScorer(2.0f),
            WakeModelConfig("FRIDAY", 0.80f, consecutiveFrames = 1) to FixedScorer(3.0f)
        ))
        var result: WakeCallCandidate? = null
        repeat(12) { i ->
            val current = detector.step(voicedChunk(), 1600, 1.0 + i * 0.1)
            if (current != null) result = current
        }
        assertEquals("JARVIS", result?.id)
        detector.close()
    }

    @Test
    fun globalRefractoryBlocksEveryNameForOnePointFiveSeconds() {
        val detector = MultiWakeWordDetector(listOf(
            WakeModelConfig("RIYA", 0.5f, consecutiveFrames = 1) to FixedScorer(12f)
        ))
        var first: WakeCallCandidate? = null
        repeat(12) { i ->
            val current = detector.step(voicedChunk(), 1600, 1.0 + i * 0.1)
            if (current != null) first = current
        }
        assertEquals("RIYA", first?.id)
        detector.reset(preserveRefractory = true)
        assertEquals(null, detector.step(voicedChunk(), 1600, 2.0))
        assertEquals("RIYA", detector.step(voicedChunk(), 1600, 2.7)?.id)
        detector.close()
    }

    @Test
    fun emptyModelSetIsSafeAndHasNoArmedNames() {
        val detector = MultiWakeWordDetector(emptyList())
        assertTrue(detector.armedNames().isEmpty())
        assertEquals(null, detector.step(FloatArray(1600), 1600, 1.0))
        detector.close()
    }

    @Test
    fun preprocessorProducesFiniteModelInput() {
        val preprocessor = StreamingPreprocessor()
        val chunk = FloatArray(1600) { index ->
            (0.1 * sin(2.0 * PI * 900.0 * index / WakeDsp.SAMPLE_RATE)).toFloat()
        }
        repeat(10) { preprocessor.ingest(chunk, chunk.size) }
        val input = preprocessor.computeMel()
        assertEquals(40 * 101, input.size)
        assertTrue(input.all { it.isFinite() })
    }

    @Test
    fun silenceIsGatedBeforeModelInvocation() {
        val scorer = CountingScorer(12f)
        val detector = WakeWordDetector(WakeConfig(0.6f), scorer)
        val result = detector.step(FloatArray(1600), 1600, 1.0)
        assertTrue(result.gated)
        assertFalse(result.triggered)
        assertEquals(0, scorer.calls)
    }

    @Test
    fun highConfidenceSignalTriggersAfterConfiguredConsecutiveFrames() {
        val scorer = CountingScorer(12f)
        val detector = WakeWordDetector(
            WakeConfig(threshold = 0.6f, consecutiveFrames = 2),
            scorer
        )
        val signal = FloatArray(1600) { index ->
            (0.15 * sin(2.0 * PI * 1000.0 * index / WakeDsp.SAMPLE_RATE)).toFloat()
        }
        val first = detector.step(signal, signal.size, 1.0)
        val second = detector.step(signal, signal.size, 1.1)
        assertFalse(first.triggered)
        assertTrue(second.triggered)
        assertEquals(2, scorer.calls)
    }
}
