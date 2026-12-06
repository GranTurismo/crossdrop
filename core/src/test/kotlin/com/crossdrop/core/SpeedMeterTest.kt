package com.crossdrop.core

import com.crossdrop.core.transfer.SpeedMeter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedMeterTest {
    private val mb = 1_000_000L

    @Test fun theFirstSampleIsTheAverage() {
        assertEquals(5 * mb, SpeedMeter.smooth(0, 0, 5 * mb, 1_000))
    }

    @Test fun oneSlowTenthOfASecondBarelyMovesTheAverage() {
        // 15 MB/s for a while, then a 0.1 s window that only saw 1 MB/s: the readout must not fall to 1.
        val after = SpeedMeter.smooth(15 * mb, 10_000, 1 * mb, 10_100)
        assertTrue("stayed near 15, was $after", after > 14 * mb)
    }

    @Test fun aRealChangeIsFollowedInSeconds() {
        var avg = 15 * mb
        var t = 10_000L
        fun run(seconds: Int) = repeat(seconds * 10) { t += 100; avg = SpeedMeter.smooth(avg, t - 100, 4 * mb, t) }
        run(3)
        assertTrue("more than halfway to 4 after 3 s, was $avg", avg < 10 * mb)
        run(7)
        assertTrue("settled near 4 after 10 s, was $avg", avg in 4 * mb..(4_600_000L))
    }

    @Test fun aLongWindowCountsForMoreThanAShortOne() {
        val short = SpeedMeter.smooth(10 * mb, 1_000, 2 * mb, 1_100)
        val long = SpeedMeter.smooth(10 * mb, 1_000, 2 * mb, 6_000)
        assertTrue(long < short)
    }

    @Test fun neverNegative() {
        assertEquals(0L, SpeedMeter.smooth(0, 0, -5, 100))
    }

    @Test fun secondsLeftRoundsUpAndSaysNothingWhenUnknown() {
        assertEquals(3L, SpeedMeter.secondsLeft(10 * mb, 4 * mb))
        assertEquals(1L, SpeedMeter.secondsLeft(1, 1_000_000))
        assertNull(SpeedMeter.secondsLeft(0, 4 * mb))
        assertNull(SpeedMeter.secondsLeft(10 * mb, 0))
        assertNull(SpeedMeter.secondsLeft(1_000_000_000_000, 1_000))   // ~31 years
    }

    @Test fun durationsReadAtAGlance() {
        assertEquals("1 s", SpeedMeter.duration(0))
        assertEquals("7 s", SpeedMeter.duration(7))
        assertEquals("10 s", SpeedMeter.duration(10))
        assertEquals("15 s", SpeedMeter.duration(11))
        assertEquals("55 s", SpeedMeter.duration(53))
        assertEquals("1 min", SpeedMeter.duration(58))
        assertEquals("1 min", SpeedMeter.duration(89))
        assertEquals("2 min", SpeedMeter.duration(90))
        assertEquals("59 min", SpeedMeter.duration(59 * 60))
        assertEquals("1 h", SpeedMeter.duration(3_600))
        assertEquals("1 h 5 min", SpeedMeter.duration(65 * 60))
        assertEquals("2 h 30 min", SpeedMeter.duration(150 * 60))
        assertEquals("40 s left", SpeedMeter.left(40))
    }
}
