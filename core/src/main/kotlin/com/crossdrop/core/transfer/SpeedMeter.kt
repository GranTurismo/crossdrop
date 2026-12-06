package com.crossdrop.core.transfer

import com.crossdrop.core.i18n.tr
import kotlin.math.exp

/**
 * What a person reads while a transfer runs: a speed that doesn't jump and a time left they can believe.
 *
 * The engines report the speed of the last ~0.1 s, which swings wildly (one stall or burst moves it 3x).
 * [smooth] averages those samples over about [TAU_MS], weighting each by how long it covered.
 */
object SpeedMeter {
    /** How far back the average looks, roughly. Long enough to settle, short enough to follow a real change. */
    const val TAU_MS = 3_000.0

    /** No time-left until the average has run this long: the first moments say nothing. */
    const val MIN_SPAN_MS = 2_000L

    /** Past this many seconds (99 h) a "time left" is noise, so none is shown. */
    const val MAX_SECONDS = 99L * 3600

    /**
     * The average after a new [sample] (bytes/s over the time since [previousAtMs]) arrives at [nowMs].
     * With no earlier average ([previous] <= 0) the sample is the average.
     */
    fun smooth(previous: Long, previousAtMs: Long, sample: Long, nowMs: Long): Long {
        if (previous <= 0 || previousAtMs <= 0) return sample.coerceAtLeast(0)
        val dt = (nowMs - previousAtMs).coerceAtLeast(0)
        val alpha = 1.0 - exp(-dt / TAU_MS)
        return (previous + alpha * (sample - previous)).toLong().coerceAtLeast(0)
    }

    /** Whole seconds to move [bytesLeft] at [bytesPerSec], rounded up; null when unknown or absurdly long. */
    fun secondsLeft(bytesLeft: Long, bytesPerSec: Long): Long? {
        if (bytesLeft <= 0 || bytesPerSec <= 0) return null
        val s = bytesLeft / bytesPerSec + if (bytesLeft % bytesPerSec != 0L) 1 else 0
        return s.takeIf { it <= MAX_SECONDS }
    }

    /**
     * A length of time people can read at a glance: "7 s", "40 s", "3 min", "2 h 5 min". Coarse on purpose:
     * under 10 s exact, under a minute to 5 s steps, then whole minutes, then hours and minutes.
     */
    fun duration(seconds: Long): String {
        val s = seconds.coerceAtLeast(1)
        if (s < 10) return tr("{0} s", s)
        if (s < 58) return tr("{0} s", (s + 4) / 5 * 5)
        val minutes = ((s + 30) / 60).coerceAtLeast(1)
        if (minutes < 60) return tr("{0} min", minutes)
        val h = minutes / 60
        val m = minutes % 60
        return if (m == 0L) tr("{0} h", h) else tr("{0} h {1} min", h, m)
    }

    /** "40 s left". */
    fun left(seconds: Long): String = tr("{0} left", duration(seconds))
}
