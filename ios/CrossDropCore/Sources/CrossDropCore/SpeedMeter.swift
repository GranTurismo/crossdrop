import Foundation

/// What a person reads while a transfer runs: a speed that doesn't jump and a time left they can believe.
/// Swift twin of Kotlin `core/transfer/SpeedMeter` — keep the numbers and the rounding in step.
///
/// The engine reports the speed of the last ~0.1 s, which swings wildly (one stall or burst moves it 3x).
/// `advance` averages those samples over about `tauMs`, weighting each by how long it covered.
public enum SpeedMeter {
    /// How far back the average looks, roughly.
    public static let tauMs = 3_000.0
    /// No time-left until the average has run this long: the first moments say nothing.
    public static let minSpanMs: Int64 = 2_000
    /// Past this many seconds (99 h) a "time left" is noise, so none is shown.
    public static let maxSeconds: Int64 = 99 * 3600

    /// The running average of one session: bytes/s, when it was last updated and when it started (epoch ms; 0 = not yet).
    public struct Reading: Equatable {
        public var bytesPerSec: Int64
        public var at: Int64
        public var since: Int64
        public init(bytesPerSec: Int64 = 0, at: Int64 = 0, since: Int64 = 0) {
            self.bytesPerSec = bytesPerSec; self.at = at; self.since = since
        }
    }

    /// The average after a new `sample` (bytes/s over the time since `previousAtMs`) arrives at `nowMs`.
    /// With no earlier average (`previous` <= 0) the sample is the average.
    public static func smooth(previous: Int64, previousAtMs: Int64, sample: Int64, nowMs: Int64) -> Int64 {
        if previous <= 0 || previousAtMs <= 0 { return max(sample, 0) }
        let dt = Double(max(nowMs - previousAtMs, 0))
        let alpha = 1.0 - exp(-dt / tauMs)
        return max(Int64(Double(previous) + alpha * Double(sample - previous)), 0)
    }

    /// The reading after a progress report. The final report (everything done, speed 0) clears the speed.
    public static func advance(_ r: Reading, raw: Int64, done: Int64, total: Int64, nowMs: Int64) -> Reading {
        let finishing = raw <= 0 && done >= total
        let fresh = r.bytesPerSec <= 0
        return Reading(
            bytesPerSec: finishing ? 0 : smooth(previous: r.bytesPerSec, previousAtMs: r.at, sample: raw, nowMs: nowMs),
            at: nowMs, since: fresh ? nowMs : r.since)
    }

    /// Whole seconds to move `bytesLeft` at `bytesPerSec`, rounded up; nil when unknown or absurdly long.
    public static func secondsLeft(bytesLeft: Int64, bytesPerSec: Int64) -> Int64? {
        if bytesLeft <= 0 || bytesPerSec <= 0 { return nil }
        let s = bytesLeft / bytesPerSec + (bytesLeft % bytesPerSec != 0 ? 1 : 0)
        return s <= maxSeconds ? s : nil
    }

    /// Time left for a running transfer: nil until the average has run a couple of seconds, or when unknown.
    public static func secondsLeft(_ r: Reading, transferring: Bool, bytesLeft: Int64) -> Int64? {
        guard transferring, r.since > 0, r.at - r.since >= minSpanMs else { return nil }
        return secondsLeft(bytesLeft: bytesLeft, bytesPerSec: r.bytesPerSec)
    }

    /// A length of time people can read at a glance. Coarse on purpose: under 10 s exact, under a minute in
    /// 5 s steps, then whole minutes, then hours and minutes. The app turns it into translated text.
    public enum Span: Equatable {
        case seconds(Int64), minutes(Int64), hours(Int64), hoursMinutes(Int64, Int64)
    }

    public static func span(_ seconds: Int64) -> Span {
        let s = max(seconds, 1)
        if s < 10 { return .seconds(s) }
        if s < 58 { return .seconds((s + 4) / 5 * 5) }
        let minutes = max((s + 30) / 60, 1)
        if minutes < 60 { return .minutes(minutes) }
        let h = minutes / 60, m = minutes % 60
        return m == 0 ? .hours(h) : .hoursMinutes(h, m)
    }
}
