package dev.chat.feature.calls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallAudioRoutingTest {

    private val earpiece = CallAudioRouteOption("ep", "Phone", CallAudioRouteType.Earpiece)
    private val speaker = CallAudioRouteOption("sp", "Speaker", CallAudioRouteType.Speaker)
    private val bluetooth = CallAudioRouteOption("bt", "Pixel Buds", CallAudioRouteType.Bluetooth)
    private val wired = CallAudioRouteOption("wh", "Headset", CallAudioRouteType.WiredHeadset)

    @Test
    fun preferredDefaultPrefersBluetoothThenWiredThenVideoSpeakerOrVoiceEarpiece() {
        val all = listOf(earpiece, speaker, wired, bluetooth)
        assertEquals(bluetooth, CallAudioRoutingLogic.preferredDefaultRoute(all, isVideo = false))
        assertEquals(bluetooth, CallAudioRoutingLogic.preferredDefaultRoute(all, isVideo = true))

        val noBt = listOf(earpiece, speaker, wired)
        assertEquals(wired, CallAudioRoutingLogic.preferredDefaultRoute(noBt, isVideo = false))
        assertEquals(wired, CallAudioRoutingLogic.preferredDefaultRoute(noBt, isVideo = true))

        val phoneOnly = listOf(earpiece, speaker)
        assertEquals(earpiece, CallAudioRoutingLogic.preferredDefaultRoute(phoneOnly, isVideo = false))
        assertEquals(speaker, CallAudioRoutingLogic.preferredDefaultRoute(phoneOnly, isVideo = true))
        assertNull(CallAudioRoutingLogic.preferredDefaultRoute(emptyList(), isVideo = false))
    }

    @Test
    fun speakerToggleSwitchesBetweenSpeakerAndBestNonSpeakerRoute() {
        val all = listOf(earpiece, speaker, bluetooth)
        assertEquals(speaker, CallAudioRoutingLogic.nextSpeakerToggleTarget(earpiece, all))
        assertEquals(speaker, CallAudioRoutingLogic.nextSpeakerToggleTarget(bluetooth, all))
        assertEquals(bluetooth, CallAudioRoutingLogic.nextSpeakerToggleTarget(speaker, all))

        val phoneOnly = listOf(earpiece, speaker)
        assertEquals(earpiece, CallAudioRoutingLogic.nextSpeakerToggleTarget(speaker, phoneOnly))
        assertEquals(speaker, CallAudioRoutingLogic.nextSpeakerToggleTarget(earpiece, phoneOnly))
    }

    @Test
    fun formatsCallDurationCleanly() {
        assertEquals("00:00", CallAudioRoutingLogic.formatDuration(0L))
        assertEquals("00:09", CallAudioRoutingLogic.formatDuration(9_500L))
        assertEquals("05:42", CallAudioRoutingLogic.formatDuration(342_000L))
        assertEquals("1:02:03", CallAudioRoutingLogic.formatDuration(3_723_000L))
    }
}
