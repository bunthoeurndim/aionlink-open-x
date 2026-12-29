package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Build 215: dark-blue transparent overlay, touch dead, image normal,
 * in ALL modes (Dashboard/Lite/Mirror), random. Primary layer is the
 * car's ICCOA touch layer (no AionLink view exists in Lite/Mirror);
 * secondary is the Dashboard mini-app surface. These tests pin the
 * pure handshake policy and the mini-surface readiness gate; the
 * car-side behaviour itself is proof-pending on device/car.
 */
class Build215Test {
    private fun src(name: String): String =
        listOf(File("src/main/kotlin/org/aionlink/open/$name"),
            File("android/app/src/main/kotlin/org/aionlink/open/$name"))
            .firstOrNull { it.exists() }?.readText() ?: ""

    @Test fun resumedRetriesBoundedBackoffNoPausedFirst() {
        // Immediate send + 4 retries are RESUMED, never PAUSED.
        for (attempt in 0..OverlayHandshake.RETRY_DELAYS_MS.size) {
            assertEquals(OverlayHandshake.Action.SEND_RESUMED,
                OverlayHandshake.action(attempt, uibcSinceTrigger = false, uibcEver = false))
        }
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L), OverlayHandshake.RETRY_DELAYS_MS)
        assertEquals(1_000L, OverlayHandshake.delayBeforeAttemptMs(1))
        assertEquals(8_000L, OverlayHandshake.delayBeforeAttemptMs(4))
        assertEquals(OverlayHandshake.FINAL_WAIT_MS, OverlayHandshake.delayBeforeAttemptMs(5))
    }

    @Test fun firstUibcStopsRetries() {
        for (attempt in 0..6) {
            assertEquals(OverlayHandshake.Action.STOP_UIBC_SEEN,
                OverlayHandshake.action(attempt, uibcSinceTrigger = true, uibcEver = true))
        }
    }

    @Test fun pausedOnlyLastResortAndNeverAfterUibcWorked() {
        val finalAttempt = OverlayHandshake.RETRY_DELAYS_MS.size + 1
        // Retries exhausted + no UIBC ever: one PAUSED->RESUMED cycle.
        assertEquals(OverlayHandshake.Action.LAST_RESORT_PAUSED_THEN_RESUMED,
            OverlayHandshake.action(finalAttempt, uibcSinceTrigger = false, uibcEver = false))
        // UIBC worked before (re-entry): never PAUSED a live layer.
        assertEquals(OverlayHandshake.Action.GIVE_UP,
            OverlayHandshake.action(finalAttempt, uibcSinceTrigger = false, uibcEver = true))
    }

    @Test fun miniSurfaceReadyGate() {
        assertFalse(miniSurfaceReady(-1, wanted = true))  // host starting
        assertFalse(miniSurfaceReady(0, wanted = true))   // phone display, never mini
        assertFalse(miniSurfaceReady(503, wanted = false)) // hidden keep-alive
        assertTrue(miniSurfaceReady(503, wanted = true))
    }

    @Test fun handshakeIsStateDrivenNotVideoClock() {
        val session = src("ProjectionSession.kt")
        assertTrue(session.contains("startHandshake(\"invoke_app\")"))
        assertTrue(session.contains("startHandshake(\"foreground\")"))
        assertTrue(session.contains("overlay-audit"))
        assertTrue(session.contains("no-UIBC-10s-after-invoke"))
        // The build-154 PAUSED-first video-clock cycle is gone.
        assertFalse(session.contains("touchCycle"))
        assertFalse(session.contains("sendPaused(\"touch-cycle"))
    }

    @Test fun miniSurfaceTouchGatingAndZOrder() {
        val mini = src("MiniApp.kt")
        assertTrue(mini.contains("if (!isReady) return@setOnTouchListener false"))
        assertFalse(mini.contains("if (id < 0) return@setOnTouchListener true"))
        assertTrue(mini.contains("removeView(this)"))
        val car = src("CarModeDisplay.kt")
        assertTrue(car.contains("indexOfChild(gnavBackButton)"))
        assertFalse(car.contains("view.bringToFront()"))
        assertTrue(car.contains("it.value.isReady"))
        val overlay = src("StageOverlay.kt")
        assertTrue(overlay.contains("clickableOnShow"))
        assertTrue(overlay.contains("view.visibility = View.GONE"))
    }
}
