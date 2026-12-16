package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for build 71 (pure functions only — the Android halves are
 * wired to these and compile-verified; the car test proves them end to
 * end). Each test reproduces one of the four reported issues in its
 * failing condition and proves the fix:
 *  1. a suppressed YouTube video (playWhenReady, not playing) must keep
 *     the Home pill — the bridge JSON now carries playWhenReady/ended;
 *  2. the share-then-connect gate must fire exactly when a grant is
 *     missing and the gate has not released or been declined;
 *  3. the Wi-Fi gate must block a connection attempt with Wi-Fi off;
 *  4. the freshest fix wins across providers, and the location JSON
 *     carries hasFix/fixAgeMs so the page never falls back to HOME.
 */
class Build71Test {

    // -- Issue 3: Wi-Fi gate -------------------------------------------------

    @Test
    fun wifiOffBlocksTheConnection() {
        assertEquals(WifiGate.WIFI_OFF, wifiGateState(wifiEnabled = false))
    }

    @Test
    fun wifiOnLetsTheConnectionThrough() {
        assertEquals(WifiGate.READY, wifiGateState(wifiEnabled = true))
    }

    // -- Issue 2: share-then-connect gate -----------------------------------

    @Test
    fun shareGateFiresWhenAGrantIsMissing() {
        // Mirror, no grant: the gate must hold the connection until the
        // share choice is finished — this is the build-71 ordering bug,
        // modelled: before the gate, the car-found alert started the
        // connection immediately and the car was already connected
        // before she picked a share mode. (Build 76: the dashboard no
        // longer asks at all — Bluetooth sound — so it never gates.)
        assertFalse(shareGateNeeded(
            ProjectionMode.DASHBOARD, hasGrant = false, audioPermitted = true,
            gateReleased = false, declinedThisAttempt = false))
        assertTrue(shareGateNeeded(
            ProjectionMode.MIRROR, hasGrant = false, audioPermitted = true,
            gateReleased = false, declinedThisAttempt = false))
    }

    @Test
    fun shareGateDoesNotFireWhenAGrantAlreadyExists() {
        // A pre-started share (or a grant from this attempt): the
        // connection must NOT wait for another dialog.
        assertFalse(shareGateNeeded(
            ProjectionMode.DASHBOARD, hasGrant = true, audioPermitted = true,
            gateReleased = false, declinedThisAttempt = false))
        assertFalse(shareGateNeeded(
            ProjectionMode.MIRROR, hasGrant = true, audioPermitted = false,
            gateReleased = false, declinedThisAttempt = false))
    }

    @Test
    fun shareGateDoesNotFireTwiceInOneConnection() {
        // Released (granted, timed out) or declined: the gate must not
        // re-fire — one prompt per connection, never a loop.
        assertFalse(shareGateNeeded(
            ProjectionMode.MIRROR, hasGrant = false, audioPermitted = true,
            gateReleased = true, declinedThisAttempt = false))
        assertFalse(shareGateNeeded(
            ProjectionMode.MIRROR, hasGrant = false, audioPermitted = true,
            gateReleased = false, declinedThisAttempt = true))
    }

    @Test
    fun shareGateNeverFiresForLite() {
        assertFalse(shareGateNeeded(
            ProjectionMode.LITE, hasGrant = false, audioPermitted = true,
            gateReleased = false, declinedThisAttempt = false))
    }

    @Test
    fun shareGateNeverFiresForDashboardWithoutAudioPermission() {
        // Build 76: dashboard sound is Bluetooth; the dashboard never
        // asks for a grant, with or without RECORD_AUDIO.
        assertFalse(shareGateNeeded(
            ProjectionMode.DASHBOARD, hasGrant = false, audioPermitted = false,
            gateReleased = false, declinedThisAttempt = false))
    }

    // -- Issue 4: freshest fix ----------------------------------------------

    private fun fix(lat: Double, lng: Double, timeMs: Long, fromGps: Boolean, speedKmh: Int = 50) =
        FixPoint(lat, lng, speedKmh, timeMs, fromGps)

    @Test
    fun freshestFixPrefersTheNewerProvider() {
        val gps = fix(11.55, 104.92, 1_000L, fromGps = true)
        val net = fix(11.56, 104.93, 2_000L, fromGps = false)
        // The network fix is newer: it wins even though GPS is more accurate.
        assertEquals(net, freshestFix(gps, net))
        val gpsNewer = fix(11.55, 104.92, 3_000L, fromGps = true)
        assertEquals(gpsNewer, freshestFix(gpsNewer, net))
    }

    @Test
    fun freshestFixTiesGoToGps() {
        val gps = fix(11.55, 104.92, 1_000L, fromGps = true)
        val net = fix(11.56, 104.93, 1_000L, fromGps = false)
        assertEquals(gps, freshestFix(gps, net))
    }

    @Test
    fun freshestFixHandlesMissingProviders() {
        val gps = fix(11.55, 104.92, 1_000L, fromGps = true)
        assertEquals(gps, freshestFix(gps, null))
        val net = fix(11.56, 104.93, 2_000L, fromGps = false)
        assertEquals(net, freshestFix(null, net))
        assertNull(freshestFix(null, null))
    }

    @Test
    fun fixAgeIsMinusOneWithNoFix() {
        assertEquals(-1L, fixAgeMs(null, 10_000L))
        assertEquals(500L, fixAgeMs(9_500L, 10_000L))
        // A fix stamped in the future (clock skew) reads as fresh, not negative.
        assertEquals(0L, fixAgeMs(11_000L, 10_000L))
    }

    // -- Issue 4: location JSON shape ---------------------------------------

    @Test
    fun locationJsonCarriesFreshness() {
        val json = locationJson(11.568, 104.938, 52, "Phnom Penh", hasFix = true, fixAgeMs = 200L)
        assertTrue(json.contains("\"speedKmh\":52"))
        assertTrue(json.contains("\"lat\":11.568"))
        assertTrue(json.contains("\"hasFix\":true"))
        assertTrue(json.contains("\"fixAgeMs\":200"))
    }

    @Test
    fun locationJsonWithNoFixIsHonest() {
        // The failing condition, modelled: no fix at all must read
        // speed -1 and hasFix false — the page shows "--" and stays
        // put, instead of falling back to the HOME coordinates.
        val json = locationJson(0.0, 0.0, -1, "", hasFix = false, fixAgeMs = -1L)
        assertTrue(json.contains("\"speedKmh\":-1"))
        assertTrue(json.contains("\"hasFix\":false"))
        assertTrue(json.contains("\"fixAgeMs\":-1"))
    }

    // -- Issue 1: YouTube JSON shape ----------------------------------------

    @Test
    fun ytJsonCarriesPlayWhenReadyAndEnded() {
        // The suppressed video, modelled: not playing, not buffering,
        // but playWhenReady — the page treats this as YouTube-owned.
        val suppressed = ytNowPlayingJson(
            title = "Die With A Smile", isPlaying = false, isBuffering = false,
            playWhenReady = true, positionSec = 37, durationSec = 253,
            hasVideo = true, art = "", ended = false)
        assertTrue(suppressed.contains("\"playWhenReady\":true"))
        assertTrue(suppressed.contains("\"isPlaying\":false"))
        assertTrue(suppressed.contains("\"ended\":false"))
        assertTrue(suppressed.contains("\"hasVideo\":true"))
        assertTrue(suppressed.contains("\"positionSec\":37"))
        // An ended video (autoplay off) also reports playWhenReady —
        // the page excludes it via `ended`, so it must be present.
        val ended = ytNowPlayingJson(
            title = "Die With A Smile", isPlaying = false, isBuffering = false,
            playWhenReady = true, positionSec = 253, durationSec = 253,
            hasVideo = true, art = "", ended = true)
        assertTrue(ended.contains("\"ended\":true"))
        // No video loaded: the pill must not claim YouTube.
        val none = ytNowPlayingJson(
            title = "", isPlaying = false, isBuffering = false,
            playWhenReady = false, positionSec = 0, durationSec = 0,
            hasVideo = false, art = "", ended = false)
        assertTrue(none.contains("\"hasVideo\":false"))
        assertTrue(none.contains("\"playWhenReady\":false"))
    }
}
