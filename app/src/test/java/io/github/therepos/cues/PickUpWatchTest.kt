package io.github.therepos.cues

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PickUpWatchTest {
    /** Feeds the same reading every 200 ms from [from] to [to] and returns the last answer. */
    private fun hold(watch: PickUpWatch, x: Float, y: Float, z: Float, from: Long, to: Long, resting: Boolean): Int {
        var answer = PickUpWatch.SAME
        var t = from
        while (t <= to) {
            answer = watch.update(x, y, z, t, resting)
            if (answer == PickUpWatch.TURNED || answer == PickUpWatch.PICKED_UP) return answer
            t += 200
        }
        return answer
    }

    @Test
    fun aPhoneLeftAloneStaysTheSame() {
        val watch = PickUpWatch()
        watch.start(0f, 9.8f, 0f)
        assertEquals(PickUpWatch.SAME, hold(watch, 0.1f, 9.7f, 0.2f, 0, 60_000, true))
        assertTrue(watch.watching)
    }

    @Test
    fun turnedFromUprightToSidewaysIsNotPickedUp() {
        val watch = PickUpWatch()
        watch.start(0f, 9.8f, 0f)
        // On the way round: no position Cues shows for.
        assertEquals(PickUpWatch.MOVING, watch.update(5f, 6f, 2f, 1000, false))
        assertEquals(PickUpWatch.MOVING, watch.update(7f, 4f, 1f, 1200, false))
        // Resting sideways, and still: after a moment it counts as turned.
        assertEquals(PickUpWatch.TURNED, hold(watch, 9.8f, 0f, 0f, 1400, 6000, true))
        assertTrue(watch.watching)
        // The watch goes on from the new position: staying there changes nothing more.
        assertEquals(PickUpWatch.SAME, hold(watch, 9.8f, 0.1f, 0f, 6200, 30_000, true))
    }

    @Test
    fun theTurnMustComeToRestForAMoment() {
        val watch = PickUpWatch(restMs = 1500)
        watch.start(0f, 9.8f, 0f)
        assertEquals(PickUpWatch.MOVING, watch.update(9.8f, 0f, 0f, 1000, true))
        assertEquals(PickUpWatch.MOVING, watch.update(9.8f, 0f, 0f, 2400, true))
        assertEquals(PickUpWatch.TURNED, watch.update(9.8f, 0f, 0f, 2500, true))
    }

    @Test
    fun turnedBackAgainLaterIsATurnToo() {
        val watch = PickUpWatch()
        watch.start(9.8f, 0f, 0f)
        assertEquals(PickUpWatch.TURNED, hold(watch, 0f, 9.8f, 0f, 1000, 5000, true))
        assertEquals(PickUpWatch.TURNED, hold(watch, 9.8f, 0f, 0f, 20_000, 25_000, true))
        assertEquals(PickUpWatch.TURNED, hold(watch, 0f, 0f, 9.8f, 40_000, 45_000, true))
    }

    @Test
    fun carriedAroundIsPickedUp() {
        val watch = PickUpWatch()
        watch.start(9.8f, 0f, 0f)
        // In the hand the readings keep changing, even where they pass for upright.
        val readings = listOf(
            floatArrayOf(2f, 6f, 6f), floatArrayOf(4f, 5f, 6f), floatArrayOf(1f, 7f, 5f), floatArrayOf(3f, 4f, 7f)
        )
        var answer = PickUpWatch.SAME
        var t = 1000L
        var i = 0
        while (t <= 6000 && answer != PickUpWatch.PICKED_UP) {
            val r = readings[i % readings.size]
            answer = watch.update(r[0], r[1], r[2], t, true)
            assertFalse("carried, not turned", answer == PickUpWatch.TURNED)
            t += 400
            i++
        }
        assertEquals(PickUpWatch.PICKED_UP, answer)
        assertTrue("within a few seconds", t <= 6000)
        assertFalse(watch.watching)
    }

    @Test
    fun heldStillTheWrongWayIsPickedUp() {
        val watch = PickUpWatch()
        watch.start(9.8f, 0f, 0f)
        // Tilted in the hand: not sideways, not upright, not flat.
        assertEquals(PickUpWatch.PICKED_UP, hold(watch, 3f, 3f, 8f, 1000, 8000, false))
        // Afterwards nothing is watched until the next start.
        assertEquals(PickUpWatch.SAME, watch.update(0f, 0f, 9.8f, 9000, false))
    }

    @Test
    fun aKnockThatPassesIsNeitherTurnedNorPickedUp() {
        val watch = PickUpWatch()
        watch.start(9.8f, 0f, 0f)
        assertEquals(PickUpWatch.MOVING, watch.update(5f, 3f, 3f, 1000, false))
        assertEquals(PickUpWatch.SAME, watch.update(9.7f, 0.2f, 0.1f, 1300, true))
        // The wait starts afresh the next time it moves.
        assertEquals(PickUpWatch.MOVING, watch.update(5f, 3f, 3f, 5000, false))
        assertEquals(PickUpWatch.MOVING, watch.update(5f, 3f, 3f, 8900, false))
        assertEquals(PickUpWatch.PICKED_UP, watch.update(5f, 3f, 3f, 9100, false))
    }

    @Test
    fun nothingIsWatchedBeforeTheStartOrAfterTheStop() {
        val watch = PickUpWatch()
        assertFalse(watch.watching)
        assertEquals(PickUpWatch.SAME, hold(watch, 3f, 3f, 8f, 0, 10_000, false))
        watch.start(9.8f, 0f, 0f)
        watch.stop()
        assertEquals(PickUpWatch.SAME, hold(watch, 3f, 3f, 8f, 20_000, 30_000, false))
    }
}
