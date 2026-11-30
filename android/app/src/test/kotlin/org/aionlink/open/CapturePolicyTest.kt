package org.aionlink.open

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the build-66 capture policy (pure functions in
 * CapturePolicy.kt): which sessions need a screen-capture grant, and when
 * the phone is muted for it. The Android halves (system dialog, foreground
 * service, AudioRecord) are wired to these and compile-verified; the device
 * test proves them end to end.
 */
class CapturePolicyTest {

    // -- captureNeeded ------------------------------------------------------

    @Test
    fun mirrorNeedsAGrantWhenNoneExists() {
        assertTrue(captureNeeded(ProjectionMode.MIRROR, hasGrant = false, audioPermitted = true))
        assertTrue(captureNeeded(ProjectionMode.MIRROR, hasGrant = false, audioPermitted = false))
        assertFalse(captureNeeded(ProjectionMode.MIRROR, hasGrant = true, audioPermitted = true))
    }

    @Test
    fun dashboardNeedsAGrantForAudioWhenPermitted() {
        assertTrue(captureNeeded(ProjectionMode.DASHBOARD, hasGrant = false, audioPermitted = true))
        // Without RECORD_AUDIO the capture cannot start, so asking for the
        // dialog would be pointless.
        assertFalse(captureNeeded(ProjectionMode.DASHBOARD, hasGrant = false, audioPermitted = false))
        assertFalse(captureNeeded(ProjectionMode.DASHBOARD, hasGrant = true, audioPermitted = true))
    }

    @Test
    fun liteNeverNeedsAGrant() {
        assertFalse(captureNeeded(ProjectionMode.LITE, hasGrant = false, audioPermitted = true))
        assertFalse(captureNeeded(ProjectionMode.LITE, hasGrant = true, audioPermitted = true))
    }

    // -- shouldMutePhone ----------------------------------------------------

    @Test
    fun mirrorAlwaysMutes() {
        assertTrue(shouldMutePhone(carMode = false, withAudio = true, audioFromBridge = false))
        assertTrue(shouldMutePhone(carMode = false, withAudio = false, audioFromBridge = false))
    }

    @Test
    fun dashboardMutesOnlyWhenCaptureAudioFlows() {
        // The build-66 reconnect bug, modelled: no grant, so no capture
        // audio — the phone must stay unmuted or the car's Bluetooth audio
        // (which follows the phone volume) is silent too.
        assertFalse(shouldMutePhone(carMode = true, withAudio = false, audioFromBridge = false))
        assertTrue(shouldMutePhone(carMode = true, withAudio = true, audioFromBridge = false))
        assertFalse(shouldMutePhone(carMode = true, withAudio = true, audioFromBridge = true))
        assertFalse(shouldMutePhone(carMode = true, withAudio = false, audioFromBridge = true))
    }

    // -- streamerAudioRequested (build 68) ----------------------------------

    @Test
    fun streamerIsAudioCapableWhenAacRequestedAndCaptureCouldFlow() {
        // The build-68 late-grant bug, modelled: the car asked for AAC and
        // the permission is granted, but the grant has not landed yet — the
        // streamer must still be audio-capable, or the late grant starts
        // capture into a streamer that drops every frame.
        assertTrue(streamerAudioRequested(audioCodecIsAac = true, audioPermitted = true, audioFromBridge = false))
        assertTrue(streamerAudioRequested(audioCodecIsAac = true, audioPermitted = false, audioFromBridge = true))
    }

    @Test
    fun streamerIsVideoOnlyWhenNoAacWasRequestedOrNoAudioSourceExists() {
        assertFalse(streamerAudioRequested(audioCodecIsAac = false, audioPermitted = true, audioFromBridge = false))
        assertFalse(streamerAudioRequested(audioCodecIsAac = true, audioPermitted = false, audioFromBridge = false))
        assertFalse(streamerAudioRequested(audioCodecIsAac = false, audioPermitted = false, audioFromBridge = false))
    }
}
