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
    fun dashboardNeedsAGrantForCaptureSound() {
        // Build 77: the owner reversed the build-76 Bluetooth choice --
        // dashboard sound is AionLink capture again, so it asks for a
        // grant whenever the audio permission allows capture to flow.
        assertTrue(captureNeeded(ProjectionMode.DASHBOARD, hasGrant = false, audioPermitted = true))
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
    fun mirrorAndLiteMuteThePhoneCompletely() {
        assertTrue(shouldMutePhone(ProjectionMode.MIRROR, captureAudioFlowing = true))
        assertTrue(shouldMutePhone(ProjectionMode.MIRROR, captureAudioFlowing = false))
        assertTrue(shouldMutePhone(ProjectionMode.LITE, captureAudioFlowing = false))
    }

    @Test
    fun dashboardMutesWhenCaptureSoundFlows() {
        // Build 77: with the share granted, dashboard sound is capture
        // audio, so the phone mutes completely and the car plays.
        assertTrue(shouldMutePhone(ProjectionMode.DASHBOARD, captureAudioFlowing = true))
        // Declined share: Bluetooth fallback follows the phone volume,
        // so muting would silence the car too (build-66 lesson).
        assertFalse(shouldMutePhone(ProjectionMode.DASHBOARD, captureAudioFlowing = false))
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
