package dev.chat.feature.timeline.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerLogicTest {

    @Test
    fun toggleCaptureModeRoundTrips() {
        assertEquals(
            ComposerCaptureMode.VideoNote,
            ComposerMetrics.toggleCaptureMode(ComposerCaptureMode.Voice),
        )
        assertEquals(
            ComposerCaptureMode.Voice,
            ComposerMetrics.toggleCaptureMode(ComposerCaptureMode.VideoNote),
        )
    }

    @Test
    fun capsuleCornerRadiusMorphsForExpandedShape() {
        assertEquals(28f, ComposerMetrics.capsuleCornerRadiusDp(isExpandedShape = false), 0.001f)
        assertEquals(22f, ComposerMetrics.capsuleCornerRadiusDp(isExpandedShape = true), 0.001f)
    }

    @Test
    fun normalizeLiveWaveformReturnsEmptyWhenTargetNonPositive() {
        assertEquals(emptyList<Int>(), ComposerMetrics.normalizeLiveWaveform(listOf(40, 60), 0))
        assertEquals(emptyList<Int>(), ComposerMetrics.normalizeLiveWaveform(listOf(40, 60), -3))
    }

    @Test
    fun normalizeLiveWaveformPadsEmptySamplesWithRestingLevel() {
        val bars = ComposerMetrics.normalizeLiveWaveform(emptyList(), 6)
        assertEquals(List(6) { ComposerMetrics.RESTING_WAVEFORM_LEVEL }, bars)
    }

    @Test
    fun normalizeLiveWaveformLeftPadsPartialSamples() {
        val bars = ComposerMetrics.normalizeLiveWaveform(listOf(35, 80), 5)
        assertEquals(
            listOf(
                ComposerMetrics.RESTING_WAVEFORM_LEVEL,
                ComposerMetrics.RESTING_WAVEFORM_LEVEL,
                ComposerMetrics.RESTING_WAVEFORM_LEVEL,
                35,
                80,
            ),
            bars,
        )
    }

    @Test
    fun normalizeLiveWaveformTruncatesOldestSamplesAndClampsRange() {
        val bars = ComposerMetrics.normalizeLiveWaveform(listOf(50, -5, 42, 150), 3)
        assertEquals(listOf(10, 42, 100), bars)
    }
}
