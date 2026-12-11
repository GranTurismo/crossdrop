import Foundation
@preconcurrency import CrossDropCore

/// Which of "My devices" are on the radar right now — the Swift twin of the Kotlin `PairedPresence`. A device's name and
/// address are not proof of who it is (its id changes on every launch and anyone can use any name), so every device that
/// appears on the radar is asked once, over a short connection, whether it holds one of our pairings (`pairCheck`: proven
/// both ways, nothing linkable to strangers). The answer is kept for as long as that radar entry lives at that address.
/// Costs nothing while this device holds no pairing.
@MainActor
final class PairedPresence: ObservableObject {
    /// Pairing id → the radar entry that proved it holds that pairing.
    @Published private(set) var present: [String: Peer] = [:]

    private let engine: TransferEngine
    private let pairings: PairingStore
    private struct Verdict { let pairId: String?; let endpoint: String; let at: Date }   // pairId nil = answered "not one of mine"
    private var verdict: [String: Verdict] = [:]          // radar id → what that device proved, and where from
    private var retryAt: [String: Date] = [:]             // radar id → not before this time (no answer, or an early "no")
    private var pairsChangedAt = Date.distantPast
    private var inFlight = Set<String>()
    private var radar: [Peer] = []
    private var pairIds = Set<String>()
    private var timer: Timer?
    nonisolated private let gate = DispatchSemaphore(value: 4)
    static let retry: TimeInterval = 20
    static let checkTimeout: TimeInterval = 3
    /// Right after a pairing is made each side checks the other at once, and the other side may not have saved its half yet
    /// (it saves once its pairing connection ends): a "no" within `settle` of a pairing change is retried after `settleRetry`.
    static let settle: TimeInterval = 30
    static let settleRetry: TimeInterval = 2
    /// A "not one of mine" answer is asked again after this long.
    static let negativeTTL: TimeInterval = 120

    init(engine: TransferEngine, pairings: PairingStore) {
        self.engine = engine; self.pairings = pairings
        // A check that got no answer (or an early "no") is tried again, and an old "no" expires; nothing else needs a timer.
        timer = Timer.scheduledTimer(withTimeInterval: Self.settleRetry, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.evaluate() }
        }
    }

    /// The radar changed.
    func update(radar peers: [Peer]) { radar = peers; evaluate() }

    /// The pairings changed (paired, unpaired).
    func pairingsChanged() { evaluate() }

    private static func endpoint(_ p: Peer) -> String { "\(p.host ?? ""):\(p.port)" }

    private func evaluate() {
        let ids = Set(pairings.devices.map(\.id))
        // Pairings changed: a device that said "not mine" may be mine now, and one that proved a pairing that is gone must
        // prove itself again.
        let now = Date()
        if ids != pairIds {
            verdict = verdict.filter { $0.value.pairId.map(ids.contains) ?? false }
            pairsChangedAt = now
        }
        // A "no" is not forever either: a device can be paired with us from its side later on.
        verdict = verdict.filter { $0.value.pairId != nil || now.timeIntervalSince($0.value.at) < Self.negativeTTL }
        pairIds = ids
        let candidates = radar.filter { $0.isReachable && $0.vault == nil }
        let here = Set(candidates.map(\.instanceId))
        verdict = verdict.filter { here.contains($0.key) }
        retryAt = retryAt.filter { here.contains($0.key) }
        // A proof was given from one address; the same radar id showing up somewhere else is not covered by it.
        for p in candidates where verdict[p.instanceId].map({ $0.endpoint != Self.endpoint(p) }) == true { verdict[p.instanceId] = nil }
        publish(candidates)
        guard !ids.isEmpty else { return }
        for p in candidates where verdict[p.instanceId] == nil && !inFlight.contains(p.instanceId) {
            if let r = retryAt[p.instanceId], now < r { continue }
            inFlight.insert(p.instanceId)
            check(p)
        }
    }

    private func check(_ p: Peer) {
        let secrets = pairings.secrets()
        let engine = self.engine, gate = self.gate
        guard let host = p.host, !secrets.isEmpty else { inFlight.remove(p.instanceId); return }
        let port = p.port, endpoint = Self.endpoint(p), id = p.instanceId, timeout = Self.checkTimeout
        Thread.detachNewThread { [weak self] in
            gate.wait()
            let answer = Result { try engine.control(host: host, port: port, connectTimeout: 2, readTimeout: timeout) { try $0.pairCheck(secrets) } }
            gate.signal()
            DispatchQueue.main.async {
                guard let self else { return }
                self.inFlight.remove(id)
                switch answer {
                case .success(let found):
                    let now = Date()
                    if found == nil && now.timeIntervalSince(self.pairsChangedAt) < Self.settle {
                        // Too soon after a pairing change to believe a "no": the other side may still be saving its half.
                        self.retryAt[id] = now.addingTimeInterval(Self.settleRetry)
                    } else {
                        self.verdict[id] = Verdict(pairId: found?.id, endpoint: endpoint, at: now)
                        self.retryAt[id] = nil
                    }
                    if let found { self.pairings.seen(found.id) }
                case .failure:
                    self.retryAt[id] = Date().addingTimeInterval(Self.retry)
                }
                self.publish(self.radar.filter { $0.isReachable && $0.vault == nil })
            }
        }
    }

    private func publish(_ candidates: [Peer]) {
        var next: [String: Peer] = [:]
        for p in candidates {
            guard let v = verdict[p.instanceId], v.endpoint == Self.endpoint(p), let pid = v.pairId, pairIds.contains(pid) else { continue }
            next[pid] = p
        }
        // A radar entry's last-seen time changes all the time; only who is here (and where) matters.
        func key(_ m: [String: Peer]) -> [String: String] { m.mapValues { "\($0.instanceId)@\(Self.endpoint($0))" } }
        if key(next) != key(present) { present = next }
    }
}
