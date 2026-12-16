package com.smith.fcauto.perception

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BallTrackerTest {

    private fun ball(x: Float, y: Float, size: Float = 24f) =
        Det(ObjClass.BALL, 0.9f, x - size / 2, y - size / 2, x + size / 2, y + size / 2)

    @Test
    fun firstDetectionStartsFreshAtMeasuredPosition() {
        val tracker = BallTracker()
        val fix = tracker.update(listOf(ball(100f, 120f)), 1080, 2400, 1000L)
        assertNotNull(fix)
        assertTrue(fix!!.fresh)
        assertEquals(100f, fix.x, 0.01f)
        assertEquals(120f, fix.y, 0.01f)
        assertEquals(12f, fix.r, 0.01f)
    }

    @Test
    fun missingDetectionsUseVelocityInPixelsPerSecondThenExpire() {
        val tracker = BallTracker()
        tracker.update(listOf(ball(100f, 100f)), 1080, 2400, 1000L)
        val second = tracker.update(listOf(ball(150f, 100f)), 1080, 2400, 1100L)!!
        assertTrue(second.fresh)
        assertTrue("velocity should be positive and finite, was ${second.vx}", second.vx > 0f)

        val missed = tracker.update(emptyList(), 1080, 2400, 1200L)!!
        assertFalse(missed.fresh)
        assertTrue("predicted x should move right, was ${missed.x}", missed.x > 150f)
        assertTrue("missing should decay speed, not jump", missed.vx in 0f..second.vx)
        assertTrue(missed.vx > 0f)

        val expired = tracker.update(emptyList(), 1080, 2400, 1700L)
        assertNull("tracker must let go after maxMissMs", expired)
    }

    @Test
    fun fallbackSpotterIsUsedWhenYoloMisses() {
        val tracker = BallTracker()
        tracker.update(listOf(ball(100f, 100f)), 1080, 2400, 1000L)
        var hint: BallFix? = null
        val fix = tracker.update(emptyList(), 1080, 2400, 1100L) { h ->
            hint = h
            ball(h.x + 2f, h.y)
        }!!
        assertNotNull(hint)
        assertEquals("spotter", fix.source)
        assertTrue(fix.fresh)
        assertEquals(102f, fix.x, 0.01f)
    }

    @Test
    fun predictionUsesVelocityAndStaysInsideScreen() {
        val tracker = BallTracker()
        tracker.update(listOf(ball(100f, 100f)), 1080, 2400, 1000L)
        tracker.update(listOf(ball(140f, 100f)), 1080, 2400, 1100L)
        val p = tracker.predict(1150L, 1080, 2400)!!
        assertTrue(p.x > 140f)
        val edge = tracker.predict(9000L, 1080, 2400)!!
        assertTrue(edge.x in 0f..1080f)
        assertTrue(edge.y in 0f..2400f)
    }
}
