package org.aionlink.open

/**
 * Build 215: pure decision logic for the car touch-layer handshake
 * (the dark-blue transparent overlay, touch dead, image normal —
 * seen in Dashboard, Lite AND Mirror, so the primary layer is the
 * car's own ICCOA touch layer, not an AionLink view).
 *
 * Old behaviour (build 154): cycles ran on the video clock
 * (video+4s, then every ~5.2s, max 5) and each cycle sent PAUSED
 * first, RESUMED 700ms later. Two holes, proven in the build-212
 * diagnostics: invoke_app can arrive ~9s after video (or minutes
 * later on manual re-entry), so wall-clock cycles wasted
 * themselves on invokes=0; and a PAUSED-first cycle can create
 * the paused overlay it is trying to cure when the car was
 * already active and the owner simply had not touched yet.
 *
 * New rule: retries are driven by state (invoke_app /
 * notify_car_to_foreground), RESUMED only, bounded backoff, stop
 * on the first UIBC event after the trigger. PAUSED is a last
 * resort only: RESUMED retries exhausted AND no UIBC event has
 * ever arrived this session. If UIBC worked before, never PAUSED.
 */
object OverlayHandshake {
    /** Delays before each RESUMED retry, after the immediate send. */
    val RETRY_DELAYS_MS = listOf(1_000L, 2_000L, 4_000L, 8_000L)

    /** Wait after the last retry before the final verdict. */
    const val FINAL_WAIT_MS = 8_000L

    /** No UIBC this long after invoke_app = overlay suspect: audit. */
    const val AUDIT_AFTER_INVOKE_MS = 10_000L

    enum class Action {
        /** Send RESUMED now (immediate send or a retry). */
        SEND_RESUMED,
        /** Last resort: PAUSED, then RESUMED 700ms later, once. */
        LAST_RESORT_PAUSED_THEN_RESUMED,
        /** UIBC arrived after the trigger: touch layer is alive. */
        STOP_UIBC_SEEN,
        /** Retries exhausted; do not PAUSED (UIBC worked before). */
        GIVE_UP,
    }

    /**
     * Decide the next step. [attempt] 0 is the immediate send on the
     * trigger; attempts 1..RETRY_DELAYS_MS.size are the retries;
     * attempt RETRY_DELAYS_MS.size + 1 is the final verdict after
     * [FINAL_WAIT_MS]. [uibcSinceTrigger] stops everything;
     * [uibcEver] (any UIBC this session) bars the PAUSED last resort.
     */
    fun action(attempt: Int, uibcSinceTrigger: Boolean, uibcEver: Boolean): Action = when {
        uibcSinceTrigger -> Action.STOP_UIBC_SEEN
        attempt <= RETRY_DELAYS_MS.size -> Action.SEND_RESUMED
        !uibcEver -> Action.LAST_RESORT_PAUSED_THEN_RESUMED
        else -> Action.GIVE_UP
    }

    /** Delay before [attempt] (attempt >= 1); final verdict waits longer. */
    fun delayBeforeAttemptMs(attempt: Int): Long =
        RETRY_DELAYS_MS.getOrElse(attempt - 1) { FINAL_WAIT_MS }
}

/**
 * Build 215: a mini-app surface may take touch only when its host
 * display exists. Before that (shell connecting, Maps starting,
 * host failed) the surface is transparent and used to swallow
 * every touch in its rect (return true with displayId=-1) — the
 * Dashboard-only half of the overlay report. displayId 0 is the
 * phone's own display, never a mini-app display.
 */
fun miniSurfaceReady(displayId: Int, wanted: Boolean): Boolean =
    wanted && displayId > 0
