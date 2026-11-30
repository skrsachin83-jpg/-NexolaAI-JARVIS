package ai.nexola

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShakeWakeDetectorTest {
    @Test
    fun twoFirmShakesInsideWindowTriggerOnce() {
        val detector = ShakeWakeDetector()
        assertFalse(detector.addSample(3.2f, 2.8f, 1_000L))
        assertTrue(detector.addSample(3.4f, 2.8f, 1_700L))
        assertFalse(detector.addSample(3.5f, 2.8f, 1_800L))
    }

    @Test
    fun shakesOutsideWindowDoNotTrigger() {
        val detector = ShakeWakeDetector()
        assertFalse(detector.addSample(3.2f, 2.8f, 1_000L))
        assertFalse(detector.addSample(3.2f, 2.8f, 2_300L))
    }

    @Test
    fun repeatedSensorPeaksInsideDebounceAreNotCountedTwice() {
        val detector = ShakeWakeDetector()
        assertFalse(detector.addSample(3.2f, 2.8f, 1_000L))
        assertFalse(detector.addSample(3.2f, 2.8f, 1_200L))
        assertFalse(detector.addSample(3.2f, 2.8f, 1_400L))
    }

    @Test
    fun belowThresholdMotionIsIgnored() {
        val detector = ShakeWakeDetector()
        assertFalse(detector.addSample(1.5f, 2.8f, 1_000L))
        assertFalse(detector.addSample(1.7f, 2.8f, 1_600L))
    }
}