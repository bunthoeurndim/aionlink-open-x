package org.aionlink.open

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM tests for the build-76 multi-touch policy (pure functions in
 * TouchPolicy.kt): which MotionEvent action a UIBC touch becomes, so a
 * pinch reaches the dashboard maps. The Android halves (MotionEvent
 * synthesis, accessibility strokes) are wired to this and
 * compile-verified; the car test proves pinch end to end.
 */
class TouchPolicyTest {

    @Test
    fun plainActionsPassThroughMasked() {
        assertEquals(TOUCH_DOWN, touchEventAction(0, listOf(0), emptyList()))
        assertEquals(TOUCH_MOVE, touchEventAction(2, listOf(0, 1), listOf(0, 1)))
        assertEquals(TOUCH_UP, touchEventAction(1, listOf(0), listOf(0)))
        assertEquals(TOUCH_CANCEL, touchEventAction(3, listOf(0, 1), listOf(0, 1)))
    }

    @Test
    fun encodedIndexIsKept() {
        // Android-style action: masked | index shl 8.
        assertEquals(TOUCH_POINTER_DOWN or (1 shl 8),
            touchEventAction(TOUCH_POINTER_DOWN or (1 shl 8), listOf(0, 1), listOf(0)))
        // A bare 6 carries no index bits (index 0 encodes identically),
        // so it is inferred as the last listed finger instead.
        assertEquals(TOUCH_POINTER_UP or (1 shl 8),
            touchEventAction(TOUCH_POINTER_UP, listOf(0, 1), listOf(0, 1)))
    }

    @Test
    fun pointerDownIndexIsTheNewFinger() {
        assertEquals(TOUCH_POINTER_DOWN or (1 shl 8),
            touchEventAction(TOUCH_POINTER_DOWN, listOf(0, 1), listOf(0)))
        // New finger listed first (trackIDs are the car's choice).
        assertEquals(TOUCH_POINTER_DOWN or (0 shl 8),
            touchEventAction(TOUCH_POINTER_DOWN, listOf(7, 0), listOf(0)))
    }

    @Test
    fun pointerUpFallsBackToLastListed() {
        // Caller appends an omitted lifting finger last.
        assertEquals(TOUCH_POINTER_UP or (1 shl 8),
            touchEventAction(TOUCH_POINTER_UP, listOf(0, 1), listOf(0, 1)))
    }
}
