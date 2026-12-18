package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Build 80: Shizuku sound route policy (pure functions in
 * ShizukuAudioPolicy.kt + the route parameter of captureNeeded).
 * The Android halves (Shizuku binder, audio-policy loopback, pipe)
 * compile-verify in CI; the owner's phone proves them end to end.
 */
class ShizukuAudioPolicyTest {

    @Test
    fun toggleOffAlwaysShareScreen() {
        assertEquals(SoundRoute.SHARE_SCREEN,
            effectiveSoundRoute(useShizuku = false, ShizukuSoundMode.ALL, shizukuReady = true))
        assertEquals(SoundRoute.SHARE_SCREEN,
            effectiveSoundRoute(useShizuku = false, ShizukuSoundMode.APPS, shizukuReady = true))
    }

    @Test
    fun toggleOnButShizukuNotReadyFallsBack() {
        // Not installed, not running (after restart) or no permission:
        // this connection uses share-screen, the saved toggle stays.
        assertEquals(SoundRoute.SHARE_SCREEN,
            effectiveSoundRoute(useShizuku = true, ShizukuSoundMode.ALL, shizukuReady = false))
        assertEquals(SoundRoute.SHARE_SCREEN,
            effectiveSoundRoute(useShizuku = true, ShizukuSoundMode.APPS, shizukuReady = false))
    }

    @Test
    fun toggleOnAndReadyUsesChosenMode() {
        assertEquals(SoundRoute.SHIZUKU_ALL,
            effectiveSoundRoute(useShizuku = true, ShizukuSoundMode.ALL, shizukuReady = true))
        assertEquals(SoundRoute.SHIZUKU_APPS,
            effectiveSoundRoute(useShizuku = true, ShizukuSoundMode.APPS, shizukuReady = true))
    }

    @Test
    fun onlyShareRouteNeedsShareForSoundAndMutes() {
        assertTrue(routeNeedsShareForSound(SoundRoute.SHARE_SCREEN))
        assertFalse(routeNeedsShareForSound(SoundRoute.SHIZUKU_ALL))
        assertFalse(routeNeedsShareForSound(SoundRoute.SHIZUKU_APPS))
        assertTrue(routeMutesPhone(SoundRoute.SHARE_SCREEN))
        assertFalse(routeMutesPhone(SoundRoute.SHIZUKU_ALL))
        assertFalse(routeMutesPhone(SoundRoute.SHIZUKU_APPS))
    }

    @Test
    fun dashboardWithShizukuNeedsNoGrant() {
        for (route in listOf(SoundRoute.SHIZUKU_ALL, SoundRoute.SHIZUKU_APPS)) {
            assertFalse(captureNeeded(ProjectionMode.DASHBOARD, hasGrant = false, audioPermitted = true, route = route))
            assertFalse(shareGateNeeded(ProjectionMode.DASHBOARD, hasGrant = false, audioPermitted = true,
                gateReleased = false, declinedThisAttempt = false, route = route))
        }
    }

    @Test
    fun mirrorStillNeedsGrantForPictureWithShizuku() {
        for (route in listOf(SoundRoute.SHIZUKU_ALL, SoundRoute.SHIZUKU_APPS)) {
            assertTrue(captureNeeded(ProjectionMode.MIRROR, hasGrant = false, audioPermitted = true, route = route))
        }
    }

    @Test
    fun shareRouteUnchanged() {
        assertTrue(captureNeeded(ProjectionMode.DASHBOARD, hasGrant = false, audioPermitted = true,
            route = SoundRoute.SHARE_SCREEN))
        assertFalse(captureNeeded(ProjectionMode.LITE, hasGrant = false, audioPermitted = true,
            route = SoundRoute.SHIZUKU_ALL))
    }

    @Test
    fun appSelectionRoundTrips() {
        val apps = setOf("com.google.android.apps.youtube.music", "com.spotify.music")
        assertEquals(apps, decodeSoundApps(encodeSoundApps(apps)))
        assertEquals(emptySet<String>(), decodeSoundApps(null))
        assertEquals(emptySet<String>(), decodeSoundApps(""))
        assertEquals(setOf("a.b"), decodeSoundApps(" a.b \n\n a.b "))
    }
}
