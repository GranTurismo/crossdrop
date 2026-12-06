import XCTest
@testable import CrossDropCore

/// Mirrors Kotlin `SpeedMeterTest` and the session-level cases of `TransferSpeedTest`.
final class SpeedMeterTests: XCTestCase {
    private let mb: Int64 = 1_000_000

    func testTheFirstSampleIsTheAverage() {
        XCTAssertEqual(SpeedMeter.smooth(previous: 0, previousAtMs: 0, sample: 5 * mb, nowMs: 1_000), 5 * mb)
    }

    func testOneSlowTenthOfASecondBarelyMovesTheAverage() {
        let after = SpeedMeter.smooth(previous: 15 * mb, previousAtMs: 10_000, sample: 1 * mb, nowMs: 10_100)
        XCTAssertGreaterThan(after, 14 * mb)
    }

    func testARealChangeIsFollowedInSeconds() {
        var avg = 15 * mb
        var t: Int64 = 10_000
        func run(_ seconds: Int) {
            for _ in 0..<(seconds * 10) {
                t += 100
                avg = SpeedMeter.smooth(previous: avg, previousAtMs: t - 100, sample: 4 * mb, nowMs: t)
            }
        }
        run(3)
        XCTAssertLessThan(avg, 10 * mb, "more than halfway to 4 after 3 s")
        run(7)
        XCTAssertTrue((4 * mb)...(4_600_000) ~= avg, "settled near 4 after 10 s, was \(avg)")
    }

    func testALongWindowCountsForMoreThanAShortOne() {
        let short = SpeedMeter.smooth(previous: 10 * mb, previousAtMs: 1_000, sample: 2 * mb, nowMs: 1_100)
        let long = SpeedMeter.smooth(previous: 10 * mb, previousAtMs: 1_000, sample: 2 * mb, nowMs: 6_000)
        XCTAssertLessThan(long, short)
    }

    func testNeverNegative() {
        XCTAssertEqual(SpeedMeter.smooth(previous: 0, previousAtMs: 0, sample: -5, nowMs: 100), 0)
    }

    func testSecondsLeftRoundsUpAndSaysNothingWhenUnknown() {
        XCTAssertEqual(SpeedMeter.secondsLeft(bytesLeft: 10 * mb, bytesPerSec: 4 * mb), 3)
        XCTAssertEqual(SpeedMeter.secondsLeft(bytesLeft: 1, bytesPerSec: 1_000_000), 1)
        XCTAssertNil(SpeedMeter.secondsLeft(bytesLeft: 0, bytesPerSec: 4 * mb))
        XCTAssertNil(SpeedMeter.secondsLeft(bytesLeft: 10 * mb, bytesPerSec: 0))
        XCTAssertNil(SpeedMeter.secondsLeft(bytesLeft: 1_000_000_000_000, bytesPerSec: 1_000))   // ~31 years
    }

    func testSpansReadAtAGlance() {
        XCTAssertEqual(SpeedMeter.span(0), .seconds(1))
        XCTAssertEqual(SpeedMeter.span(7), .seconds(7))
        XCTAssertEqual(SpeedMeter.span(10), .seconds(10))
        XCTAssertEqual(SpeedMeter.span(11), .seconds(15))
        XCTAssertEqual(SpeedMeter.span(53), .seconds(55))
        XCTAssertEqual(SpeedMeter.span(58), .minutes(1))
        XCTAssertEqual(SpeedMeter.span(89), .minutes(1))
        XCTAssertEqual(SpeedMeter.span(90), .minutes(2))
        XCTAssertEqual(SpeedMeter.span(59 * 60), .minutes(59))
        XCTAssertEqual(SpeedMeter.span(3_600), .hours(1))
        XCTAssertEqual(SpeedMeter.span(65 * 60), .hoursMinutes(1, 5))
        XCTAssertEqual(SpeedMeter.span(150 * 60), .hoursMinutes(2, 30))
    }

    // MARK: a session's reading

    /// One report every 100 ms for `ms`, the engine's raw speed being `perSec` each time.
    private func run(_ r: SpeedMeter.Reading, from startMs: Int64, ms: Int64, perSec: Int64, done: Int64,
                     total: Int64 = 600_000_000) -> (SpeedMeter.Reading, Int64) {
        var r = r, done = done, t = startMs
        while t < startMs + ms {
            t += 100
            done += perSec / 10
            r = SpeedMeter.advance(r, raw: perSec, done: done, total: total, nowMs: t)
        }
        return (r, done)
    }

    func testNoTimeLeftInTheFirstSecondsThenAnHonestOne() {
        let (early, done) = run(.init(), from: 1_000, ms: 1_000, perSec: 10 * mb, done: 0)
        XCTAssertNil(SpeedMeter.secondsLeft(early, transferring: true, bytesLeft: 600 * mb - done), "too early to promise a time")
        let (later, done2) = run(early, from: early.at, ms: 3_000, perSec: 10 * mb, done: done)
        let left = SpeedMeter.secondsLeft(later, transferring: true, bytesLeft: 600 * mb - done2)
        // 4 s at 10 MB/s = 40 MB of 600 MB done: 560 MB left at 10 MB/s = 56 s.
        XCTAssertNotNil(left)
        XCTAssertTrue((54...58) ~= (left ?? 0), "about 56 s, was \(String(describing: left))")
    }

    func testTheLastReportClearsTheSpeed() {
        let (running, _) = run(.init(), from: 1_000, ms: 3_000, perSec: 10 * mb, done: 0)
        let end = SpeedMeter.advance(running, raw: 0, done: 600 * mb, total: 600 * mb, nowMs: running.at + 100)
        XCTAssertEqual(end.bytesPerSec, 0)
        XCTAssertNil(SpeedMeter.secondsLeft(end, transferring: true, bytesLeft: 0))
    }

    func testAStalledSendCountsTheStallAfterwards() {
        let (running, done) = run(.init(), from: 1_000, ms: 4_000, perSec: 10 * mb, done: 0)
        // Nothing reported for 5 s, then a window that covered those 5 s and moved only 5 MB: 1 MB/s.
        let after = SpeedMeter.advance(running, raw: 1 * mb, done: done + 5 * mb, total: 600 * mb, nowMs: running.at + 5_000)
        XCTAssertLessThan(after.bytesPerSec, 4 * mb)
    }

    func testNotTransferringHasNoTimeLeft() {
        let r = SpeedMeter.Reading(bytesPerSec: 10 * mb, at: 99_999, since: 1)
        XCTAssertNil(SpeedMeter.secondsLeft(r, transferring: false, bytesLeft: 100 * mb))
        XCTAssertNil(SpeedMeter.secondsLeft(.init(), transferring: true, bytesLeft: 100 * mb))
    }
}
