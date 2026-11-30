package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM unit tests for the StageOverlay margin math (StageOverlay.kt).
 * The view itself needs Android, but the placement rule is pure: the design
 * offset is scaled by the fit scale, the stage origin is not.
 *
 * Build 63: the build-62 code added the stage origin to the UNSCALED design
 * offset, so on the phone preview (fit scale ~0.4) every native view sat
 * ~150-250 dp too far right and down and ran off the stage's right/bottom
 * edge — the build-62 screenshots (YouTube's Trending list cut off, GNav's
 * tiles offset) are exactly this. On-screen dp = (stage + designRect * scale).
 */
class StageOverlayTest {

    @Test
    fun carScaleOneIsIdentity() {
        // Car: stage at (0,0), scale 1 — the rect lands where the design says.
        assertEquals(160 to 0, stageOverlayMargins(160.0, 0.0, 1.0, 0.0, 0.0, 1f))
        assertEquals(160 to 960, stageOverlayMargins(160.0, 960.0, 1.0, 0.0, 0.0, 1f))
    }

    @Test
    fun designOffsetIsScaledButStageOriginIsNot() {
        // Phone preview, landscape: fit scale 0.667, stage origin (90, 0) CSS px,
        // density 1. Design (160, 0) -> on-screen (90 + 160*0.667, 0) = (196, 0).
        assertEquals(196 to 0, stageOverlayMargins(160.0, 0.0, 0.667, 90.0, 0.0, 1f))
        // The old (broken) rule gave (90 + 160, 0) = (250, 0) — 54 dp too far right.
        assertEquals(250 to 0, stageOverlayMargins(160.0, 0.0, 1.0, 90.0, 0.0, 1f))
    }

    @Test
    fun phonePreviewScreenshotNumbers() {
        // Build-62 phone screenshots (2340x1080, density 2.625, fit scale ~0.428):
        // the Home pill (design x=160) rendered at ~x=430 while the YouTube
        // view (same design x=160) rendered at ~x=700 — a ~250 px shift right,
        // and the view ran off the right edge. With the fix both land at the
        // same on-screen x: (stageX + 160*0.428) * 2.625. Taking stageX=90:
        // (90 + 68.5) * 2.625 = 416 px — the pill's ~430 (within measurement
        // noise of the screenshot edges); the old rule gave (90+160)*2.625
        // = 656 px — the view's ~700.
        val fixed = stageOverlayMargins(160.0, 0.0, 0.428, 90.0, 0.0, 2.625f)
        assertEquals(416 to 0, fixed)
        val broken = stageOverlayMargins(160.0, 0.0, 1.0, 90.0, 0.0, 2.625f)
        assertEquals(656 to 0, broken)
    }

    @Test
    fun invalidScaleFallsBackToOne() {
        assertEquals(160 to 130, stageOverlayMargins(160.0, 130.0, 0.0, 0.0, 0.0, 1f))
        assertEquals(160 to 130, stageOverlayMargins(160.0, 130.0, Double.NaN, 0.0, 0.0, 1f))
    }

    @Test
    fun stageOriginAndDensityScaleTogether() {
        // Stage origin (159, 71) CSS px, scale 0.401, density 2.625:
        // (159 + 160*0.401) * 2.625 = 585, (71 + 0) * 2.625 = 186.
        assertEquals(585 to 186, stageOverlayMargins(160.0, 0.0, 0.401, 159.0, 71.0, 2.625f))
    }
}
