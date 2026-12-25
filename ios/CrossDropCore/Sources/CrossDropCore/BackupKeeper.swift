import Foundation

/// Reasons in `Decline.reason` the sender acts on (Kotlin `DeclineReason`); anything else is only for logs.
public enum DeclineReason {
    /// A paired computer can't write its backup folder (drive unplugged, disk full).
    public static let storage = "storage"
}

/// The computer's side of a phone backup, for the Mac App Store app: the twin of the Kotlin desktop's
/// `DesktopBackupReceiver` + `BackupIndex` (keep the rules in step). A batch is staged in `stateDir`, then each file goes to
/// `<root>/<phone>/<yyyy>/<MM>/<name>` with its original date.
///
/// The phone counts a batch as safe the moment it has arrived, before it is filed here, so an arrived photo is never dropped:
/// its staging folder only goes away once every file is in the backup folder. What couldn't be filed (drive unplugged, disk
/// full, a crash) is filed with the next batch or at the next launch (`recover`).
///
/// Thread-safe and blocking: called on engine and background threads.
public final class BackupKeeper: @unchecked Sendable {
    /// One backed-up item: where it went (relative to the phone's folder), its size, BLAKE3 root and when.
    public struct Item: Codable, Equatable {
        public var path: String
        public var size: Int64
        public var root: String
        public var at: Int64
    }

    /// New files added to the backup folder.
    public struct Filed: Equatable {
        public var files = 0
        public var bytes: Int64 = 0
        /// The one taken last.
        public var newest: URL?
        var newestAt: Int64 = 0
        public init() {}
        init(files: Int, bytes: Int64, newest: URL?, newestAt: Int64) {
            self.files = files; self.bytes = bytes; self.newest = newest; self.newestAt = newestAt
        }
        public static func + (a: Filed, b: Filed) -> Filed {
            let last = b.newest != nil && b.newestAt >= a.newestAt ? b : a
            return Filed(files: a.files + b.files, bytes: a.bytes + b.bytes, newest: last.newest, newestAt: last.newestAt)
        }
    }

    private let stateDir: URL
    private let root: () -> URL
    private let deviceName: (String) -> String?
    private let fm = FileManager.default
    /// Guards the small state below; `filing` keeps two batches from being filed at once.
    private let lock = NSLock()
    private let filing = NSLock()
    private var indexes: [String: [String: Item]] = [:]
    private var receiving: Set<String> = []
    private var broken = false

    /// Called (any thread) when `cannotSave` changes.
    public var onCannotSave: ((Bool) -> Void)?

    /// `root`: the backup folder; `deviceName`: a pairing's current name, for the folder of a phone seen for the first time.
    public init(stateDir: URL, root: @escaping () -> URL, deviceName: @escaping (String) -> String?) {
        self.stateDir = stateDir; self.root = root; self.deviceName = deviceName
    }

    /// The backup folder can't be written right now (its drive is gone or full).
    public var cannotSave: Bool { lock.lock(); defer { lock.unlock() }; return broken }

    // MARK: receiving

    /// Why this batch can't be taken right now (a `DeclineReason`), or nil when it can. Asked before a byte moves: what is
    /// accepted counts as safe on the phone.
    public func refusal(pairId: String, offer: Offer) -> String? {
        let folder = folderFor(pairId)
        try? fm.createDirectory(at: stateDir, withIntermediateDirectories: true)
        let need = offer.files.reduce(Int64(0)) { $0 &+ max(0, $1.size) } &+ Self.spareBytes
        let room = canWrite(folder) && [folder, stateDir].allSatisfy { d in
            // Unknown (some network drives): let it try.
            guard let free = (try? fm.attributesOfFileSystem(forPath: d.path))?[.systemFreeSize] as? NSNumber else { return true }
            return free.int64Value >= need
        }
        setBroken(!room)
        return room ? nil : DeclineReason.storage
    }

    /// Where the engine puts a batch together. Named after its content, so the same batch sent again continues where it stopped
    /// and a different one never shares a folder with a batch that is still being filed.
    public func store(pairId: String, offer: Offer) -> FileDeltaStore {
        let dir = staging(pairId, offer)
        lock.lock(); receiving.insert(dir.path); lock.unlock()
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        // Enough to file the batch later without the phone, should we be stopped right after the last byte.
        try? JSONEncoder().encode(offer).write(to: dir.appendingPathComponent(Self.offerFile), options: .atomic)
        return FileDeltaStore(inboxDir: dir, stateDir: pairDir(pairId)) { Self.stagedName(offer, $0) }
    }

    /// The v1 (plain stream) path: the file a sender that doesn't speak v2 writes into.
    public func batchFile(pairId: String, offer: Offer, meta: FileMeta) throws -> OutputSink {
        let url = staging(pairId, offer).appendingPathComponent(Self.stagedName(offer, meta))
        try? fm.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        guard fm.createFile(atPath: url.path, contents: nil), let h = FileHandle(forWritingAtPath: url.path) else {
            throw ProtocolError("cannot create \(url.lastPathComponent)")
        }
        return KeeperSink(h)
    }

    /// A batch arrived in full: file it, and whatever earlier batches left waiting. Returns what that added.
    @discardableResult
    public func arrived(pairId: String, offer: Offer) -> Filed {
        let dir = staging(pairId, offer)
        // Out of the way of the next batch before the (possibly slow) filing starts.
        let done = pairDir(pairId).appendingPathComponent(
            Self.arrivedPrefix + dir.lastPathComponent.dropFirst(Self.receivingPrefix.count) + "-" + String(DispatchTime.now().uptimeNanoseconds, radix: 36))
        lock.lock()
        let moved = rename(dir.path, done.path) == 0
        if moved { receiving.remove(dir.path) }
        lock.unlock()
        filing.lock(); defer { filing.unlock() }
        return (file(pairId, moved ? done : dir) ?? Filed()) + fileWaiting(pairId)
    }

    /// At launch: file batches that had fully arrived when CrossDrop stopped or couldn't save, and drop unfinished ones the
    /// phone hasn't come back to in two weeks.
    public func recover(pairIds: [String]) {
        filing.lock(); defer { filing.unlock() }
        let old = Date().addingTimeInterval(-Self.keepFor)
        for id in pairIds {
            for dir in folders(id, Self.receivingPrefix) {
                let offer = savedOffer(dir)
                let complete = offer.map { o in o.files.allSatisfy { size(dir.appendingPathComponent(Self.stagedName(o, $0))) == $0.size } } ?? false
                lock.lock()
                if !receiving.contains(dir.path) {
                    if complete {
                        let to = Self.arrivedPrefix + dir.lastPathComponent.dropFirst(Self.receivingPrefix.count)
                        _ = rename(dir.path, dir.deletingLastPathComponent().appendingPathComponent(to).path)
                    } else if modified(dir) < old { try? fm.removeItem(at: dir) }
                }
                lock.unlock()
            }
            _ = fileWaiting(id)
        }
    }

    // MARK: what is here

    /// The keys among `asked` whose file is still where the index says, with the same size and BLAKE3 root, re-hashed now. The
    /// phone only frees up what is vouched for here.
    public func verify(pairId: String, items asked: [VerifyItem]) -> [String] {
        lock.lock(); let held = index(pairId); lock.unlock()
        let folder = folderFor(pairId)
        return asked.filter { a in
            guard let it = held[a.key], it.root == a.root, it.size == a.size, let f = resolve(it.path, in: folder),
                  size(f) == it.size else { return false }
            return Self.blake3(f) == it.root
        }.map(\.key)
    }

    public func count(_ pairId: String) -> Int { lock.lock(); defer { lock.unlock() }; return index(pairId).count }

    /// The folder of a phone's backup, fixed the first time it is used (renaming the phone doesn't start a new one).
    public func folderFor(_ pairId: String) -> URL {
        lock.lock(); defer { lock.unlock() }
        let base = root()
        let noteUrl = stateDir.appendingPathComponent("backup-folder-\(Self.safeId(pairId)).txt")
        if let name = try? String(contentsOf: noteUrl, encoding: .utf8), !name.isEmpty { return base.appendingPathComponent(name, isDirectory: true) }
        let first = FileDeltaStore.sanitizedFileName(deviceName(pairId) ?? "Phone")
        var name = first
        var i = 2
        while fm.fileExists(atPath: base.appendingPathComponent(name).path) { name = "\(first) (\(i))"; i += 1 }
        try? fm.createDirectory(at: stateDir, withIntermediateDirectories: true)
        try? name.write(to: noteUrl, atomically: true, encoding: .utf8)
        return base.appendingPathComponent(name, isDirectory: true)
    }

    // MARK: internals

    /// Move a complete batch into the backup folder. Returns the new files that made, or nil when some of it still waits.
    private func file(_ pairId: String, _ dir: URL) -> Filed? {
        guard let offer = savedOffer(dir) else { return nil }
        let folder = folderFor(pairId)
        lock.lock(); let held = index(pairId); lock.unlock()
        var added: [String: Item] = [:]
        var made = Filed()
        var waiting = false
        for meta in offer.files {
            let staged = dir.appendingPathComponent(Self.stagedName(offer, meta))
            guard let key = meta.key, size(staged) != nil else { continue }
            guard let hash = Self.blake3(staged) else { waiting = true; continue }
            let now = Int64(Date().timeIntervalSince1970 * 1000)
            func here(_ it: Item) -> Bool { resolve(it.path, in: folder).flatMap(size) == it.size }
            // Already here under this key, or the same bytes under another (a reinstall, a renamed file): keep one copy.
            let known = held[key].flatMap { $0.root == hash && here($0) ? $0 : nil }
                ?? held.values.first { $0.root == hash && $0.size == meta.size && here($0) }
                ?? added.values.first { $0.root == hash && $0.size == meta.size }
            // The staging index (`.idx/<name>.idx`) belongs to a file that is about to leave.
            try? fm.removeItem(at: pairDir(pairId).appendingPathComponent(".idx/\(staged.lastPathComponent).idx"))
            if var known {
                known.at = now
                added[key] = known
                try? fm.removeItem(at: staged)
                continue
            }
            guard let target = place(staged, in: folder.appendingPathComponent(Self.monthFolder(meta.mtime), isDirectory: true),
                                     name: FileDeltaStore.sanitizedFileName(meta.name)) else { waiting = true; continue }
            if let t = meta.mtime, t > 0 {
                try? fm.setAttributes([.modificationDate: Date(timeIntervalSince1970: Double(t) / 1000)], ofItemAtPath: target.path)
            }
            added[key] = Item(path: "\(Self.monthFolder(meta.mtime))/\(target.lastPathComponent)", size: meta.size, root: hash, at: now)
            made = made + Filed(files: 1, bytes: meta.size, newest: target, newestAt: meta.mtime ?? 0)
        }
        if !added.isEmpty {
            lock.lock()
            let all = index(pairId).merging(added) { $1 }
            indexes[pairId] = all
            // Without a saved index the files would be sent and kept twice after a restart: keep the batch for another go.
            if (try? JSONEncoder().encode(all).write(to: indexFile(pairId), options: .atomic)) == nil { waiting = true }
            lock.unlock()
        }
        setBroken(waiting)
        if waiting { return nil }
        try? fm.removeItem(at: dir)
        return made
    }

    private func fileWaiting(_ pairId: String) -> Filed {
        folders(pairId, Self.arrivedPrefix).sorted { modified($0) < modified($1) }.reduce(Filed()) { $0 + (file(pairId, $1) ?? Filed()) }
    }

    /// `f` as a new file in `dir`, or nil with `f` untouched. A half-made copy never carries a photo's name.
    private func place(_ f: URL, in dir: URL, name: String) -> URL? {
        guard (try? fm.createDirectory(at: dir, withIntermediateDirectories: true)) != nil else { return nil }
        let ext = (name as NSString).pathExtension, stem = (name as NSString).deletingPathExtension
        func free() -> URL {
            var target = dir.appendingPathComponent(name)
            var i = 1
            while fm.fileExists(atPath: target.path) {
                target = dir.appendingPathComponent(ext.isEmpty ? "\(stem) (\(i))" : "\(stem) (\(i)).\(ext)")
                i += 1
            }
            return target
        }
        let target = free()
        // RENAME_EXCL: never over a file that appeared meanwhile.
        if renamex_np(f.path, target.path, UInt32(RENAME_EXCL)) == 0 { return target }
        // Another drive: copy beside the target, then swap in.
        let part = dir.appendingPathComponent(".crossdrop-\(DispatchTime.now().uptimeNanoseconds).part")
        defer { try? fm.removeItem(at: part) }
        guard (try? fm.copyItem(at: f, to: part)) != nil, size(part) == size(f) else { return nil }
        let end = free()
        guard rename(part.path, end.path) == 0 else { return nil }
        try? fm.removeItem(at: f)
        return end
    }

    /// Call with `lock` held.
    private func index(_ pairId: String) -> [String: Item] {
        if let i = indexes[pairId] { return i }
        let loaded = (try? JSONDecoder().decode([String: Item].self, from: Data(contentsOf: indexFile(pairId)))) ?? [:]
        indexes[pairId] = loaded
        return loaded
    }

    /// The file an index path points to, refusing anything that would leave `folder`.
    private func resolve(_ path: String, in folder: URL) -> URL? {
        let base = folder.resolvingSymlinksInPath().path
        let f = folder.appendingPathComponent(path).resolvingSymlinksInPath()
        return f.path.hasPrefix(base + "/") ? f : nil
    }

    private func indexFile(_ pairId: String) -> URL { stateDir.appendingPathComponent("backup-\(Self.safeId(pairId)).json") }
    private func pairDir(_ pairId: String) -> URL { stateDir.appendingPathComponent("backup-in/\(Self.safeId(pairId))", isDirectory: true) }

    private func staging(_ pairId: String, _ offer: Offer) -> URL {
        let h = Blake3()
        for f in offer.files { h.update(Array("\(f.key ?? f.name)\n\(f.size)\n".utf8)) }
        return pairDir(pairId).appendingPathComponent(Self.receivingPrefix + String(h.hexDigest().prefix(32)), isDirectory: true)
    }

    private func folders(_ pairId: String, _ prefix: String) -> [URL] {
        ((try? fm.contentsOfDirectory(atPath: pairDir(pairId).path)) ?? []).filter { $0.hasPrefix(prefix) }
            .map { pairDir(pairId).appendingPathComponent($0, isDirectory: true) }
    }

    private func savedOffer(_ dir: URL) -> Offer? {
        (try? Data(contentsOf: dir.appendingPathComponent(Self.offerFile))).flatMap { try? JSONDecoder().decode(Offer.self, from: $0) }
    }

    private func canWrite(_ folder: URL) -> Bool {
        guard (try? fm.createDirectory(at: folder, withIntermediateDirectories: true)) != nil else { return false }
        let probe = folder.appendingPathComponent(".crossdrop-\(UUID().uuidString).tmp")
        guard (try? Data([1]).write(to: probe)) != nil else { return false }
        try? fm.removeItem(at: probe)
        return true
    }

    private func setBroken(_ now: Bool) {
        lock.lock(); let changed = broken != now; broken = now; lock.unlock()
        if changed { onCannotSave?(now) }
    }

    private func size(_ f: URL) -> Int64? {
        guard let a = try? fm.attributesOfItem(atPath: f.path), a[.type] as? FileAttributeType == .typeRegular else { return nil }
        return (a[.size] as? NSNumber)?.int64Value
    }

    private func modified(_ f: URL) -> Date { (try? fm.attributesOfItem(atPath: f.path))?[.modificationDate] as? Date ?? .distantPast }

    /// The staged name carries the file's place in the batch: two photos may share a name.
    static func stagedName(_ offer: Offer, _ meta: FileMeta) -> String {
        let i = offer.files.firstIndex { $0.key == meta.key && $0 == meta } ?? offer.files.firstIndex { $0.key == meta.key } ?? 0
        return FileDeltaStore.clampName(String(format: "%05d_", i) + FileDeltaStore.sanitizedFileName(meta.name))
    }

    /// `2026/12`, in the Mac's own time zone; never translated and always 0-9 (a folder name must not follow the language).
    static func monthFolder(_ mtime: Int64?) -> String {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = .current
        let d = cal.dateComponents([.year, .month], from: mtime.flatMap { $0 > 0 ? Date(timeIntervalSince1970: Double($0) / 1000) : nil } ?? Date())
        return String(format: "%04d/%02d", d.year ?? 1970, d.month ?? 1)
    }

    /// Pair ids are 32 hex characters by protocol; anything else must not become a path.
    private static func safeId(_ s: String) -> String { String(s.filter { $0.isASCII && ($0.isLetter || $0.isNumber) }.prefix(64)) }

    static func blake3(_ f: URL) -> String? {
        guard let h = try? FileHandle(forReadingFrom: f) else { return nil }
        defer { try? h.close() }
        let hasher = Blake3()
        while true {
            // nil data = end of file; a read error must not pass for a short file.
            guard let chunk = try? autoreleasepool(invoking: { try h.read(upToCount: 1 << 20) ?? Data() }) else { return nil }
            if chunk.isEmpty { return hasher.hexDigest() }
            hasher.update(chunk)
        }
    }

    private static let receivingPrefix = "in-"
    private static let arrivedPrefix = "done-"
    private static let offerFile = "offer.json"
    private static let spareBytes: Int64 = 100 * 1024 * 1024
    private static let keepFor: TimeInterval = 14 * 86_400
}

/// A phone sends one backup batch at a time, so when the next one is offered the last is over for the phone. Here it may still be
/// putting a photo together, or hang on a connection that died without a word. Both use the same received pieces, so the next one
/// waits for the last to finish, then hangs up on it. It is never cancelled: a batch that did arrive whole must still be filed.
/// (Kotlin twin: `TransferHub.waitFor`.)
public final class BackupTurns: @unchecked Sendable {
    public final class Turn: @unchecked Sendable {
        fileprivate let hangUp: () -> Void
        private let over = DispatchGroup()
        private let lock = NSLock()
        private var ended = false
        fileprivate init(hangUp: @escaping () -> Void) { self.hangUp = hangUp; over.enter() }
        /// The connection is over and nothing of it touches files any more. Safe to call twice.
        public func end() {
            lock.lock(); let first = !ended; ended = true; lock.unlock()
            if first { over.leave() }
        }
        fileprivate func wait(_ seconds: TimeInterval) -> Bool { over.wait(timeout: .now() + seconds) == .success }
    }

    private let lock = NSLock()
    private var latest: [String: Turn] = [:]
    private let patience: TimeInterval
    public init(patience: TimeInterval = 2) { self.patience = patience }

    /// Blocks until the last batch of `pairId` has let go. `hangUp` closes this one's connection, should the next have to wait for it.
    public func take(_ pairId: String, hangUp: @escaping () -> Void) -> Turn {
        let turn = Turn(hangUp: hangUp)
        lock.lock(); let last = latest.updateValue(turn, forKey: pairId); lock.unlock()
        if let last, !last.wait(patience) {
            last.hangUp()
            _ = last.wait(patience * 5)
        }
        return turn
    }
}

private final class KeeperSink: OutputSink {
    private let h: FileHandle
    init(_ h: FileHandle) { self.h = h }
    func write(_ bytes: [UInt8]) throws { try h.write(contentsOf: Data(bytes)) }
    func close() { try? h.close() }
}
