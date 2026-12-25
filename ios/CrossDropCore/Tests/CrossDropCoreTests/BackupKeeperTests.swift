import XCTest
@testable import CrossDropCore

/// The Mac App Store app as a phone's backup computer: the rules of the Kotlin `BackupReadinessTest`.
final class BackupKeeperTests: XCTestCase {
    private var home: URL!
    private var root: URL!
    private let pair = String(repeating: "ab", count: 16)
    private let fm = FileManager.default

    override func setUpWithError() throws {
        home = fm.temporaryDirectory.appendingPathComponent("keeper-\(UUID().uuidString)", isDirectory: true)
        try fm.createDirectory(at: home, withIntermediateDirectories: true)
        root = home.appendingPathComponent("Backups", isDirectory: true)
    }
    override func tearDown() { try? fm.removeItem(at: home) }

    private func keeper() -> BackupKeeper {
        BackupKeeper(stateDir: home.appendingPathComponent("state"), root: { self.root }, deviceName: { _ in "Pixel/9" })
    }

    private let taken: Int64 = {
        var c = DateComponents(); c.year = 2026; c.month = 12; c.day = 24; c.hour = 10
        return Int64(Calendar(identifier: .gregorian).date(from: c)!.timeIntervalSince1970 * 1000)
    }()
    private func bytes(_ n: Int) -> [UInt8] { (0..<50_000).map { UInt8(truncatingIfNeeded: ($0 &* 31 &+ n &* 97) ^ ($0 >> 7)) } }
    private func offer(_ ns: Int...) -> Offer {
        Offer(transferId: UUID().uuidString, files: ns.map {
            FileMeta(name: "PXL_\($0).jpg", size: 50_000, cat: ItemCategory.photo, mtime: taken, key: "p:\($0):1")
        }, kind: OfferKind.backup)
    }
    /// What the engine does with an accepted batch: put every file where the store says.
    private func deliver(_ k: BackupKeeper, _ o: Offer, _ ns: Int...) throws {
        let store = k.store(pairId: pair, offer: o)
        for (m, n) in zip(o.files, ns) { try Data(bytes(n)).write(to: store.targetFor(m)) }
    }
    private func item(_ n: Int) -> VerifyItem { VerifyItem(key: "p:\(n):1", root: Blake3.hex(Blake3.hash(bytes(n))), size: 50_000) }
    private var staged: [String] {
        ((try? fm.contentsOfDirectory(atPath: home.appendingPathComponent("state/backup-in/\(pair)").path)) ?? []).filter { !$0.hasPrefix(".") }
    }

    func testTheNextBatchWaitsForTheLastOneToLetGo() {
        let turns = BackupTurns(patience: 2)
        let first = turns.take(pair) { XCTFail("it was finishing by itself") }
        let ended = expectation(description: "ended")
        DispatchQueue.global().asyncAfter(deadline: .now() + 0.3) { first.end(); first.end(); ended.fulfill() }
        let t = Date()
        let second = turns.take(pair) {}
        XCTAssertGreaterThan(Date().timeIntervalSince(t), 0.25)
        XCTAssertLessThan(Date().timeIntervalSince(t), 1.5)
        wait(for: [ended], timeout: 1)
        second.end()
        let u = Date()
        _ = turns.take(pair) {}                       // the last one is over: no wait
        _ = turns.take("another phone") {}            // phones don't wait for each other
        XCTAssertLessThan(Date().timeIntervalSince(u), 0.2)
    }

    func testABatchOnADeadConnectionIsHungUpOn() {
        let turns = BackupTurns(patience: 0.3)
        var first: BackupTurns.Turn!
        var hungUp = 0
        first = turns.take(pair) { hungUp += 1; first.end() }
        let t = Date()
        _ = turns.take(pair) {}
        XCTAssertEqual(hungUp, 1)
        XCTAssertLessThan(Date().timeIntervalSince(t), 1)
    }

    func testPhotosLandInMonthFoldersWithTheirDateOnceEach() throws {
        let k = keeper()
        let a = offer(1, 2)
        XCTAssertNil(k.refusal(pairId: pair, offer: a))
        try deliver(k, a, 1, 2)
        let new = k.arrived(pairId: pair, offer: a)
        XCTAssertEqual([Int64(new.files), new.bytes], [2, 100_000])
        XCTAssertEqual(new.newest?.lastPathComponent, "PXL_2.jpg", "the message on the Mac shows this one")
        let f = k.folderFor(pair).appendingPathComponent("2026/12/PXL_1.jpg")
        XCTAssertEqual(k.folderFor(pair).deletingLastPathComponent().path, root.path, "the phone's name can't leave the backup folder")
        XCTAssertEqual([UInt8](try Data(contentsOf: f)), bytes(1))
        XCTAssertEqual((try fm.attributesOfItem(atPath: f.path)[.modificationDate] as? Date)?.timeIntervalSince1970 ?? 0, Double(taken) / 1000, accuracy: 1)
        // The same photo again (a reinstalled phone app gives it a new key): one copy.
        var again = offer(1); again.files[0].key = "p:77:1"
        try deliver(k, again, 1)
        XCTAssertEqual(k.arrived(pairId: pair, offer: again).files, 0)
        XCTAssertEqual(try fm.contentsOfDirectory(atPath: f.deletingLastPathComponent().path).count, 2)
        XCTAssertEqual(staged, [])
        // A different photo with the same name gets its own.
        var other = offer(3); other.files[0].name = "PXL_1.jpg"
        try deliver(k, other, 3)
        XCTAssertEqual(k.arrived(pairId: pair, offer: other).files, 1)
        XCTAssertEqual([UInt8](try Data(contentsOf: f.deletingLastPathComponent().appendingPathComponent("PXL_1 (1).jpg"))), bytes(3))
        XCTAssertEqual([UInt8](try Data(contentsOf: f)), bytes(1))
    }

    func testVouchesOnlyForWhatIsStillThereAndUnchangedAlsoAfterARestart() throws {
        let a = offer(1, 2, 3)
        do { let k = keeper(); try deliver(k, a, 1, 2, 3); k.arrived(pairId: pair, offer: a) }
        let k = keeper()
        XCTAssertEqual(k.count(pair), 3)
        XCTAssertEqual(k.verify(pairId: pair, items: [item(1), item(2), item(3), item(4)]), ["p:1:1", "p:2:1", "p:3:1"])
        let dir = k.folderFor(pair).appendingPathComponent("2026/12")
        try fm.removeItem(at: dir.appendingPathComponent("PXL_1.jpg"))
        try Data(bytes(9)).write(to: dir.appendingPathComponent("PXL_2.jpg"))      // edited: same size, other bytes
        XCTAssertEqual(k.verify(pairId: pair, items: [item(1), item(2), item(3)]), ["p:3:1"])
        XCTAssertEqual(k.verify(pairId: String(repeating: "cd", count: 16), items: [item(3)]), [], "another phone's backup")
    }

    func testAMissingDriveRefusesUpFrontAndSaysSoOnce() throws {
        let k = keeper()
        var said: [Bool] = []
        k.onCannotSave = { said.append($0) }
        try Data("not a folder".utf8).write(to: root)
        XCTAssertEqual(k.refusal(pairId: pair, offer: offer(1)), DeclineReason.storage)
        XCTAssertEqual(k.refusal(pairId: pair, offer: offer(1)), DeclineReason.storage)
        XCTAssertTrue(k.cannotSave)
        try fm.removeItem(at: root)
        XCTAssertNil(k.refusal(pairId: pair, offer: offer(1)))
        XCTAssertEqual(said, [true, false])
        var huge = offer(1); huge.files[0].size = Int64.max / 4
        XCTAssertEqual(k.refusal(pairId: pair, offer: huge), DeclineReason.storage)
    }

    func testWhatArrivedButCouldNotBeFiledIsFiledLater() throws {
        for restart in [false, true] {
            try? fm.removeItem(at: home); try setUpWithError()
            var k = keeper()
            let a = offer(1)
            XCTAssertNil(k.refusal(pairId: pair, offer: a))
            try deliver(k, a, 1)
            try? fm.removeItem(at: root); try Data("gone".utf8).write(to: root)     // unplugged between the last byte and the filing
            XCTAssertEqual(k.arrived(pairId: pair, offer: a).files, 0)
            XCTAssertTrue(k.cannotSave)
            XCTAssertEqual(staged.count, 1, "kept")
            try fm.removeItem(at: root)
            if restart { k = keeper(); k.recover(pairIds: [pair]) }
            else {
                let b = offer(2); try deliver(k, b, 2)
                XCTAssertEqual(k.arrived(pairId: pair, offer: b).files, 2, "with the next batch")
            }
            XCTAssertEqual(k.verify(pairId: pair, items: [item(1)]), ["p:1:1"], "restart=\(restart)")
            XCTAssertEqual(staged, [])
            XCTAssertFalse(k.cannotSave)
        }
    }

    func testABatchCompleteAtACrashIsFiledAndAnUnfinishedOneWaitsForThePhone() throws {
        let whole = offer(1), half = offer(2, 3)
        try deliver(keeper(), whole, 1)
        do { let k = keeper(); let s = k.store(pairId: pair, offer: half); try Data(bytes(2)).write(to: s.targetFor(half.files[0])) }
        let k = keeper()
        k.recover(pairIds: [pair])
        XCTAssertEqual(k.verify(pairId: pair, items: [item(1), item(2)]), ["p:1:1"])
        XCTAssertEqual(staged.count, 1, "the unfinished batch is kept for the phone to continue")
        // …but not for ever.
        try fm.setAttributes([.modificationDate: Date().addingTimeInterval(-15 * 86_400)],
                             ofItemAtPath: home.appendingPathComponent("state/backup-in/\(pair)/\(staged[0])").path)
        keeper().recover(pairIds: [pair])
        XCTAssertEqual(staged, [])
    }

    func testABatchDoesNotShareItsFolderWithOneStillBeingFiled() throws {
        let k = keeper()
        let offers = (1...12).map { offer($0) }
        let filed = DispatchGroup()
        for (i, o) in offers.enumerated() {
            try deliver(k, o, i + 1)
            DispatchQueue.global().async(group: filed) { k.arrived(pairId: self.pair, offer: o) }
        }
        filed.wait()
        XCTAssertEqual(k.verify(pairId: pair, items: (1...12).map(item)).count, 12)
        XCTAssertEqual(staged, [])
    }
}
