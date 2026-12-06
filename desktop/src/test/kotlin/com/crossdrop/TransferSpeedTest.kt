package com.crossdrop

import com.crossdrop.core.protocol.FileMeta
import com.crossdrop.core.transfer.TransferEvent
import com.crossdrop.net.Direction
import com.crossdrop.net.SessionState
import com.crossdrop.net.SessionStatus
import com.crossdrop.net.TransferGroup
import com.crossdrop.net.withProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the transfer screens show while a send or receive runs: a calm speed and a time left (see SpeedMeter). */
class TransferSpeedTest {
    private val mb = 1_000_000L
    private val file = FileMeta("movie.mp4", 600 * mb)

    private fun progress(done: Long, perSec: Long, total: Long = 600 * mb) =
        TransferEvent.Progress(done, total, perSec, file)

    /** One report every 100 ms for [ms], the engine's raw speed being [perSec] each time. */
    private fun SessionState.run(startMs: Long, ms: Long, perSec: Long, from: Long): Pair<SessionState, Long> {
        var s = this
        var done = from
        var t = startMs
        while (t < startMs + ms) {
            t += 100
            done += perSec / 10
            s = s.withProgress(progress(done, perSec), t)
        }
        return s to done
    }

    private val start = SessionState(Direction.SENDING, "Mac")

    @Test fun oneBadTenthOfASecondDoesNotMoveTheReadout() {
        val (steady, done) = start.run(1_000, 5_000, 15 * mb, 0)
        val dipped = steady.withProgress(progress(done + 100_000, 1 * mb), steady.speedAt + 100)
        assertTrue("was ${steady.bytesPerSec}, then ${dipped.bytesPerSec}", dipped.bytesPerSec > 14 * mb)
    }

    @Test fun noTimeLeftInTheFirstSecondsThenAnHonestOne() {
        val (early, done) = start.run(1_000, 1_000, 10 * mb, 0)
        assertNull("too early to promise a time", early.secondsLeft)
        val (later, _) = early.run(early.speedAt, 3_000, 10 * mb, done)
        // 4 s at 10 MB/s = 40 MB done of 600 MB: 560 MB left at 10 MB/s = 56 s.
        val left = later.secondsLeft
        assertNotNull(left)
        assertTrue("about 56 s, was $left", left!! in 54..58)
    }

    @Test fun theLastReportClearsTheSpeed() {
        val (running, _) = start.run(1_000, 3_000, 10 * mb, 0)
        val end = running.withProgress(progress(600 * mb, 0), running.speedAt + 100)
        assertEquals(0L, end.bytesPerSec)
        assertNull(end.secondsLeft)
    }

    @Test fun aStalledSendCountsTheStallAfterwards() {
        val (running, done) = start.run(1_000, 4_000, 10 * mb, 0)
        // Nothing reported for 5 s, then a window that covered those 5 s and moved only 5 MB: 1 MB/s.
        val after = running.withProgress(progress(done + 5 * mb, 1 * mb), running.speedAt + 5_000)
        assertTrue("fell towards 1, was ${after.bytesPerSec}", after.bytesPerSec < 4 * mb)
    }

    @Test fun aSessionNotTransferringHasNoTimeLeft() {
        assertNull(start.secondsLeft)
        assertNull(start.copy(status = SessionStatus.COMPLETED, bytesPerSec = 10 * mb, speedSince = 1, speedAt = 99_999).secondsLeft)
    }

    @Test fun aGroupIsDoneWhenItsSlowestDeviceIs() {
        val (fast, _) = start.copy(id = "a").run(1_000, 4_000, 20 * mb, 0)
        val (slow, _) = start.copy(id = "b").run(1_000, 4_000, 5 * mb, 0)
        val group = TransferGroup("g", listOf(fast, slow))
        assertEquals(slow.secondsLeft, group.secondsLeft)
        assertTrue(slow.secondsLeft!! > fast.secondsLeft!!)
    }
}
