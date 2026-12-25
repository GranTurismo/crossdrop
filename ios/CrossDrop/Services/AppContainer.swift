import Foundation
import Contacts
import UIKit
import Network
import Combine
@preconcurrency import CrossDropCore

/// Hand-rolled service locator, mirrors the Android/desktop `AppContainer`.
@MainActor
final class AppContainer: ObservableObject {
    let instanceId: String = {
        var bytes = [UInt8](repeating: 0, count: 8)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        return bytes.map { String(format: "%02x", $0) }.joined()
    }()

    @Published private(set) var deviceName: String
    @Published private(set) var peers: [Peer] = []
    @Published private(set) var listenerPort: Int = 0
    @Published var networkNotice: String?
    /// A Wi-Fi/Ethernet network (or this device's own Personal Hotspot) exists to find other devices on; drives the radar's help.
    @Published private(set) var hasNetwork = true
    /// Files opened from another app ("Open in CrossDrop"), waiting for the user to pick a device.
    @Published var pendingShare: [URL] = []
    private var pendingTemporary: [URL] = []
    @Published var discoveryEnabled: Bool
    /// "Shake to connect" (Settings): shaking two phones at once opens each one's send sheet for the other.
    @Published private(set) var shakeEnabled: Bool
    /// Has shaking ever found a device here? Until then the radar teaches it with an animated card.
    @Published private(set) var shakeLearned: Bool
    /// The radar's shake card has had its one showing this launch (here, not in the view: the tree is rebuilt when the
    /// language or text size changes).
    var shakeHintShown = false
    /// Wireless Drive host overlay open?
    @Published var driveOpen = false
    /// Bumped by the ⌘O "Send Files…" menu command; the radar reacts.
    @Published var sendRequest = 0
    /// Bumped by ⌘R "Rescan Network".
    func requestSend() { sendRequest += 1 }

    let identity = SessionIdentity()
    let inbox = InboxStore()
    let history = HistoryStore()
    let engine: TransferEngine
    let coordinator: TransferCoordinator
    /// "Send to anyone" — zero-install receiver path via QR + embedded HTTP.
    let qrShare: QrShareManager
    /// Client side of the Wireless Drive: a mounted peer vault.
    let vaultExplorer: VaultExplorerManager
    /// "Wireless Drive" — this device as a browsable LAN drive (host side).
    let vaultHost: VaultHostManager
    /// "Switch phones": this device's library out, or another device's library in.
    let switchSender: SwitchSender
    let switchImporter: SwitchImporter
    /// Contact cards sent on their own: straight into the address book.
    let contactInbox: ContactInbox
    /// Devices known by address: ones that announced themselves to us, and the phone whose code we scanned.
    let announced = AnnouncedPeers()
    /// "Scan a code": join another phone's private link (or any Wi-Fi code) and connect to it.
    let wifiJoin: WifiJoin
    /// "My devices": the pairings this device holds, which of them are here, and clipboard sharing with them.
    let pairings = PairingStore()
    /// Mac: a phone's photos land here (`keeper` is nil on iPhone and iPad).
    let backups: MacBackups
    let photoNotices = PhotoNotices()
    let presence: PairedPresence
    let clipboard: ClipboardSync
    let pasteboard: PasteboardShare
    /// A device asking to pair, waiting for the person here.
    @Published private(set) var pairPrompt: PairPrompt?
    private var devicesWatch: AnyCancellable?
    private var presenceWatch: AnyCancellable?
    /// Live camera open, sending to these devices.
    @Published var cameraTargets: [Peer]?
    /// "Switch phones" screen open for this device.
    @Published var switchTarget: Peer?

    private let listener = TCPListener()
    private var discovery: BonjourDiscovery!
    private var manual: [String: Peer] = [:]
    private var bonjour: [String: Peer] = [:]
    private var vaultBeacons: [String: Peer] = [:]
    private var vaultDiscovery: VaultDiscovery!
    private let liveness = PeerLiveness()
    private let shakeSensor = ShakeSensor()
    /// The radar is on screen with nothing over it and the app is in front (set by the radar); the only time a
    /// shake means "connect", so the only time the accelerometer runs.
    private(set) var radarUncovered = false
    private var started = false
    private let pathMonitor = NWPathMonitor()
    private var lastPathSignature = ""

    init() {
        let defaults = UserDefaults.standard
        let name = defaults.string(forKey: "device_name") ?? Self.defaultDeviceName()
        deviceName = name
        discoveryEnabled = defaults.object(forKey: "nsd_enabled") as? Bool ?? true
        shakeEnabled = defaults.object(forKey: "shake_enabled") as? Bool ?? true
        shakeLearned = defaults.bool(forKey: "shake_learned")
        let id = instanceId
        // The engine reads the live name through a box so renames apply to later sessions.
        let box = NameBox(name)
        nameBox = box
        engine = TransferEngine(identity: identity, deviceName: { box.value }, instanceId: id, os: AppPlatform.wireName)
        coordinator = TransferCoordinator(engine: engine, inbox: inbox, history: history)
        // "My devices": copies from them go onto this clipboard through `pasteboard` (made right after, hence the box).
        let pasteBox = PasteboardBox()
        presence = PairedPresence(engine: engine, pairings: pairings)
        clipboard = ClipboardSync(engine: engine, pairings: pairings) { text in pasteBox.target?.write(text) }
        pasteboard = PasteboardShare(sync: clipboard, pairings: pairings)
        pasteBox.target = pasteboard
        coordinator.pairings = pairings
        backups = MacBackups(pairings: pairings)
        coordinator.backups = backups.keeper
        switchImporter = SwitchImporter(inbox: inbox, history: history)
        switchSender = SwitchSender(coordinator: coordinator, history: history)
        coordinator.switchReceiver = switchImporter
        switchImporter.attach(coordinator)
        contactInbox = ContactInbox(inbox: inbox)
        coordinator.contactReceiver = contactInbox
        qrShare = QrShareManager(deviceName: { box.value }, history: history)
        vaultExplorer = VaultExplorerManager(identity: identity, deviceName: { box.value }, instanceId: id, inbox: inbox, history: history)
        vaultHost = VaultHostManager(identity: identity, deviceName: { box.value })
        wifiJoin = WifiJoin(engine: engine, known: announced)
        discovery = BonjourDiscovery(instanceId: id, deviceName: { box.value })
        discovery.onPeersChanged = { [weak self] map in
            self?.bonjour = map
            self?.mergePeers()
        }
        discovery.onError = { [weak self] msg in self?.networkNotice = msg }
        vaultDiscovery = VaultDiscovery()
        vaultDiscovery.selfVaultId = { [weak self] in self?.vaultHost.vaultId }
        vaultDiscovery.onPeersChanged = { [weak self] map in
            self?.vaultBeacons = map
            self?.mergePeers()
        }
        // A device that announced itself (e.g. one that scanned this network's code) shows like any sighting.
        let announced = self.announced
        announced.onChange = { [weak self] in self?.mergePeers() }
        let coord = coordinator
        let relay = AnnounceRelay({ name, instanceId, host, port in
            DispatchQueue.main.async { announced.add(instanceId: instanceId, name: name, host: host, port: port) }
        }, onShake: { [weak coord] name, instanceId, host, port in
            // Make sure we can reach it back, even if Bonjour never showed it here (queued before the match, so the
            // radar learns of the device first).
            if port > 0 { DispatchQueue.main.async { announced.add(instanceId: instanceId, name: name, host: host, port: port) } }
            coord?.shaken(instanceId: instanceId, name: name)
        })
        let backups = self.backups
        let photoNotices = self.photoNotices
        coordinator.onBackup = { id, phone, new, more in
            backups.backedUp(id)
            photoNotices.arrived(pairId: id, phone: phone, new: new, more: more)
        }
        coordinator.control = DevicesControl(relay: relay, pairings: pairings, clipboard: clipboard, backups: backups.keeper) { [weak self] name, sas, purpose in
            // Engine thread: show the request, wait for the answer (a little less than the asking side waits).
            let prompt = PairPrompt(peerName: name, sas: sas, purpose: purpose)
            DispatchQueue.main.async { self?.showPairPrompt(prompt) }
            let answer = prompt.await(timeout: ControlChannel.pairWait - 5)
            DispatchQueue.main.async { if self?.pairPrompt?.id == prompt.id { self?.pairPrompt = nil } }
            return answer
        }
        shakeSensor.onShake = { [weak self] in self?.shakeNow() }
        let presence = self.presence, clipboard = self.clipboard, pasteboard = self.pasteboard
        presenceWatch = presence.$present.sink { map in clipboard.presentChanged(map) }
        let store = pairings
        devicesWatch = pairings.objectWillChange.sink { _ in
            DispatchQueue.main.async {
                #if DEBUG
                if UserDefaults.standard.bool(forKey: "dev_clip_on") {
                    for d in store.devices where !d.clipboard { store.setClipboard(d.id, true) }
                }
                NSLog("CrossDrop pairings %@", store.devices.map { "\($0.name) accept=\($0.accept) clip=\($0.clipboard)" }.joined(separator: "; "))
                #endif
                presence.pairingsChanged()
                clipboard.pairingsChanged()
                pasteboard.refresh()
                backups.pairingsChanged()
            }
        }
        wifiJoin.listenPort = { [weak self] in self?.listenerPort ?? 0 }
        // Radar only shows peers whose listener still answers (mDNS alone keeps a vanished device for an hour).
        liveness.onChange = { [weak self] in self?.mergePeers() }
        liveness.start { [weak self] in self?.sightedPeers() ?? [] }
    }

    /// The name other devices see until the user picks one. iOS hides the user-given device name from apps
    /// (it reports just "iPhone"), so a short stable suffix keeps two iPhones apart; on Mac it's the computer name.
    static func defaultDeviceName() -> String {
        #if targetEnvironment(macCatalyst)
        var host = ProcessInfo.processInfo.hostName
        if host.hasSuffix(".local") { host.removeLast(".local".count) }
        // The BSD host name is lower-case and dashed ("gogitas-macbook-air") — make it read like a name.
        host = host.replacingOccurrences(of: "-", with: " ").trimmingCharacters(in: .whitespaces).capitalized
        return host.isEmpty || host.lowercased() == "localhost" ? "Mac" : host
        #else
        let device = UIDevice.current
        let raw = device.name.trimmingCharacters(in: .whitespaces)
        if !raw.isEmpty, raw != device.model { return raw }
        let defaults = UserDefaults.standard
        var suffix = defaults.string(forKey: "name_suffix") ?? ""
        if suffix.isEmpty {
            var b = [UInt8](repeating: 0, count: 2)
            _ = SecRandomCopyBytes(kSecRandomDefault, b.count, &b)
            suffix = b.map { String(format: "%02X", $0) }.joined()
            defaults.set(suffix, forKey: "name_suffix")
        }
        return "\(device.model) \(suffix)"
        #endif
    }

    private var notificationWatch: AnyCancellable?
    private let nameBox: NameBox
    /// Read from engine/discovery threads, written from the UI — hence the lock.
    private final class NameBox: @unchecked Sendable {
        private let lock = NSLock()
        private var name: String
        init(_ v: String) { name = v }
        var value: String {
            get { lock.lock(); defer { lock.unlock() }; return name }
            set { lock.lock(); name = newValue; lock.unlock() }
        }
    }

    func setDeviceName(_ new: String) {
        // 40 characters is plenty for a label, and the Bonjour TXT entry is limited to 255 bytes.
        let clean = String(new.trimmingCharacters(in: .whitespacesAndNewlines).prefix(40))
        guard !clean.isEmpty else { return }
        UserDefaults.standard.set(clean, forKey: "device_name")
        deviceName = clean
        nameBox.value = clean
        discovery.updateAdvertisedName()
    }

    /// Called for files other apps hand us (Open in…, drag & drop). `temporary` paths are our own copies
    /// and are deleted once the files are sent, shared or discarded.
    func queueShare(_ urls: [URL], temporary: [URL] = []) {
        let files = urls.filter { $0.isFileURL }
        guard !files.isEmpty else { temporary.forEach { try? FileManager.default.removeItem(at: $0) }; return }
        clearPendingShare()
        pendingShare = files
        pendingTemporary = temporary
    }

    /// Hands the waiting files to a send/share; the receiver takes over cleanup of the temp copies.
    func takePendingShare() -> (urls: [URL], temporary: [URL]) {
        let out = (pendingShare, pendingTemporary)
        pendingShare = []; pendingTemporary = []
        return out
    }

    func clearPendingShare() {
        pendingTemporary.forEach { try? FileManager.default.removeItem(at: $0) }
        pendingShare = []; pendingTemporary = []
    }

    /// True when an interface that other devices can share is up with a usable address: Wi-Fi or Ethernet (`en*`),
    /// or the bridge Personal Hotspot creates. Public and IPv6-only networks count (see `LocalAddress`); cellular
    /// alone doesn't, because phones on it can't see each other. If the interfaces can't be read we say yes,
    /// so the app never nags on a guess.
    nonisolated static func localNetworkUp() -> Bool {
        var list: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&list) == 0, let first = list else { return true }
        defer { freeifaddrs(list) }
        var cursor: UnsafeMutablePointer<ifaddrs>? = first
        while let p = cursor {
            let ifa = p.pointee
            cursor = ifa.ifa_next
            let name = String(cString: ifa.ifa_name)
            let up = Int32(ifa.ifa_flags) & IFF_UP != 0 && Int32(ifa.ifa_flags) & IFF_LOOPBACK == 0
            guard up, name.hasPrefix("en") || name.hasPrefix("bridge"), let addr = ifa.ifa_addr else { continue }
            switch Int32(addr.pointee.sa_family) {
            case AF_INET:
                let host = addr.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { UInt32(bigEndian: $0.pointee.sin_addr.s_addr) }
                if LocalAddress.isShareableIPv4(host) { return true }
            case AF_INET6:
                let bytes = addr.withMemoryRebound(to: sockaddr_in6.self, capacity: 1) { ptr in
                    withUnsafeBytes(of: ptr.pointee.sin6_addr) { Array($0) }
                }
                if LocalAddress.isShareableIPv6(bytes) { return true }
            default: break
            }
        }
        return false
    }

    /// The first-run welcome is shown once; anyone who has already transferred something has seen enough.
    /// Discovery (and with it the Local Network prompt) waits until it is done, so the tour explains first.
    static var welcomeSeen: Bool {
        get {
            #if DEBUG
            if UserDefaults.standard.bool(forKey: "dev_skip_welcome") { return true }
            if UserDefaults.standard.bool(forKey: "dev_welcome") { return false }
            #endif
            return UserDefaults.standard.bool(forKey: "welcome_seen") || HistoryStore.hasEntries
        }
        set { UserDefaults.standard.set(newValue, forKey: "welcome_seen") }
    }

    func setDiscoveryEnabled(_ on: Bool) {
        discoveryEnabled = on
        UserDefaults.standard.set(on, forKey: "nsd_enabled")
        if on { discovery.start(port: listener.port); vaultDiscovery.start() } else { discovery.stop(); vaultDiscovery.stop() }
    }

    // MARK: shake to connect

    func setShakeEnabled(_ on: Bool) {
        shakeEnabled = on
        UserDefaults.standard.set(on, forKey: "shake_enabled")
        updateShakeSensor()
    }

    /// A shake found a device: no more teaching card.
    func markShakeLearned() {
        guard !shakeLearned else { return }
        UserDefaults.standard.set(true, forKey: "shake_learned")
        shakeLearned = true
    }

    /// The radar reports whether it is what the person is looking at (app in front, radar tab, nothing over it).
    func setRadarUncovered(_ uncovered: Bool) {
        guard uncovered != radarUncovered else { return }
        radarUncovered = uncovered
        updateShakeSensor()
    }

    private func updateShakeSensor() {
        if radarUncovered && shakeEnabled && ShakeSensor.supported { shakeSensor.start() } else { shakeSensor.stop() }
    }

    /// This device was shaken: tell the radar's devices, and match one that shook at the same time.
    func shakeNow() {
        coordinator.shake(peers.filter { $0.isReachable && $0.vault == nil }, listenPort: listenerPort)
    }

    func start() {
        guard !started else { return }
        started = true
        Self.sweepTemporaryFiles()
        backups.onProblem = { [weak self] in
            self?.notify(title: tr("Phone backup"), body: tr("The computer can't save to its backup folder. Check its drive and free space."))
        }
        backups.start()
        #if targetEnvironment(macCatalyst)
        photoNotices.start()
        #endif
        let delta = inbox.delta
        DispatchQueue.global(qos: .utility).async { delta.prunePool() }     // drop stale resume chunks from failed transfers
        do {
            let coordinator = self.coordinator
            try listener.start { socket, _ in
                DispatchQueue.main.async { coordinator.handleInbound(socket) }
            }
            listenerPort = listener.port
        } catch {
            networkNotice = tr("could not start listener: {0}", String(describing: error))
        }
        if discoveryEnabled && Self.welcomeSeen { discovery.start(port: listener.port); vaultDiscovery.start() }
        pathMonitor.pathUpdateHandler = { [weak self] path in
            // Wi-Fi changed (new network / IP): rebind mDNS so we advertise and browse on the right interface.
            let sig = path.availableInterfaces.map(\.name).joined(separator: ",") + "|\(path.status)"
            DispatchQueue.main.async {
                self?.hasNetwork = Self.localNetworkUp()
                guard let self, sig != self.lastPathSignature else { return }
                let first = self.lastPathSignature.isEmpty
                self.lastPathSignature = sig
                if !first { self.restartDiscovery() }
            }
        }
        hasNetwork = Self.localNetworkUp()
        pathMonitor.start(queue: .global(qos: .utility))
        announced.start()
        pasteboard.refresh()
        coordinator.onOfferArrived = { [weak self] offer in self?.notifyOffer(offer) }
        // Ask for notifications in context — after the first finished transfer, not at launch.
        if !UserDefaults.standard.bool(forKey: "asked_notifications") {
            notificationWatch = coordinator.$sessions.sink { [weak self] list in
                guard list.contains(where: { $0.status.isTerminal }) else { return }
                UserDefaults.standard.set(true, forKey: "asked_notifications")
                self?.requestNotificationPermission()
                self?.notificationWatch = nil
            }
        }
        #if DEBUG
        NSLog("CrossDrop listening on :%d id=%@", listener.port, instanceId)
        applyDebugArguments()
        #endif
    }

    /// Photo-picker exports and vault previews are normally deleted when their session ends; this catches
    /// the ones a crash or kill left behind.
    private static func sweepTemporaryFiles() {
        let tmp = FileManager.default.temporaryDirectory
        for name in (try? FileManager.default.contentsOfDirectory(atPath: tmp.path)) ?? []
        where name.hasPrefix("picked-") || name.hasPrefix("vault-preview-") {
            try? FileManager.default.removeItem(at: tmp.appendingPathComponent(name))
        }
    }

    #if DEBUG
    /// Launch args (`xcrun simctl launch … -dev_peer host:port`, `-dev_send host:port`) for simulator testing.
    private func applyDebugArguments() {
        let args = UserDefaults.standard
        func hostPort(_ s: String) -> (String, Int)? {
            let p = s.split(separator: ":", maxSplits: 1).map(String.init)
            guard p.count == 2, let port = Int(p[1]) else { return nil }
            return (p[0], port)
        }
        // `-dev_peer h:p` or several, `-dev_peer h:p,h:p` (like Android's `-e dev_peer`).
        if let v = args.string(forKey: "dev_peer") {
            let list = v.split(separator: ",").compactMap { hostPort(String($0)) }
            for (h, p) in list { addManualPeer(name: list.count > 1 ? "dev \(h):\(p)" : "dev \(h)", host: h, port: p) }
        }
        if let v = args.string(forKey: "dev_send"), let (h, p) = hostPort(v) {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { self.debugSend(host: h, port: p) }
        }
        // `-dev_send_multi h:p,h:p` sends the self-test file to several devices at once;
        // `-dev_text h:p` sends a link; `-dev_switch h:p` starts Switch phones (photos + contacts).
        func peers(_ list: String) -> [Peer] {
            list.split(separator: ",").compactMap { hostPort(String($0)) }.map {
                Peer(instanceId: "dev-\($0.0):\($0.1)", name: "dev \($0.0):\($0.1)", host: $0.0, port: $0.1, sources: [.manual])
            }
        }
        if let v = args.string(forKey: "dev_send_multi") {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) {
                let url = FileManager.default.temporaryDirectory.appendingPathComponent("self-test.bin")
                if !FileManager.default.fileExists(atPath: url.path) {
                    try? Data((0..<(4 * 1024 * 1024)).map { UInt8($0 % 251) }).write(to: url)
                }
                self.coordinator.sendTo(peers(v), urls: [url])
            }
        }
        if let v = args.string(forKey: "dev_text") {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { self.coordinator.sendText(peers(v), text: "https://example.com/from-iphone") }
        }
        // `-dev_send_contact h:p` sends a made-up contact card (never the address book).
        if let v = args.string(forKey: "dev_send_contact") {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) {
                let c = CNMutableContact()
                c.givenName = "Test"; c.familyName = "Card"; c.organizationName = "CrossDrop QA"
                c.phoneNumbers = [CNLabeledValue(label: CNLabelPhoneNumberMobile, value: CNPhoneNumber(stringValue: "+1 555 0199"))]
                c.emailAddresses = [CNLabeledValue(label: nil, value: "test.card@example.com")]
                self.coordinator.sendContacts(peers(v), vcf: ContactsBridge.vcard(c), names: ["Test Card"])
            }
        }
        if let v = args.string(forKey: "dev_switch"), let p = peers(v).first {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) {
                self.switchTarget = p
                self.switchSender.start(p, photos: true, videos: true, contacts: true)
            }
        }
        if args.bool(forKey: "dev_share") { DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) { self.qrShare.startDebug() } }
        // `-dev_shake YES`: this device "is shaken" 3 s after launch (the simulator has no accelerometer, and
        // Device → Shake is a UIKit motion event, not sensor data).
        if args.bool(forKey: "dev_shake") { DispatchQueue.main.asyncAfter(deadline: .now() + 3.0) { self.shakeNow() } }
        if args.bool(forKey: "dev_autoaccept") { coordinator.autoAcceptAll = true }
        // Screenshot drivers.
        if args.bool(forKey: "dev_seed_inbox") { inbox.seedDebug() }
        #if targetEnvironment(macCatalyst)
        // `-dev_close_window <seconds>`: close the Mac window, as its red button does (does receiving go on? does it come back?).
        if args.double(forKey: "dev_close_window") > 0 {
            DispatchQueue.main.asyncAfter(deadline: .now() + args.double(forKey: "dev_close_window")) {
                let app = (NSClassFromString("NSApplication") as? NSObject.Type)?.value(forKey: "sharedApplication") as? NSObject
                for w in app?.value(forKey: "windows") as? [NSObject] ?? [] { w.perform(NSSelectorFromString("performClose:"), with: nil) }
            }
        }
        #endif
        // "My devices": `-dev_pair h:p` asks that device to pair (as "Add a device" does) 2 s after launch;
        // `-dev_autopair YES` agrees to a pairing request 4 s after it shows (time for a screenshot);
        // `-dev_clip_on YES` turns "Share clipboard" on for every pairing as it is made;
        // `-dev_paste_text T` answers the radar's "You copied something" card as if Paste had handed over T.
        if let v = args.string(forKey: "dev_pair"), let (h, p) = hostPort(v) {
            DispatchQueue.main.asyncAfter(deadline: .now() + 2.0) {
                _ = self.pair(with: Peer(instanceId: "manual-\(h):\(p)", name: "\(h):\(p)", host: h, port: p, sources: [.manual]),
                              onCode: { NSLog("CrossDrop pair code %@", $0) }, done: { NSLog("CrossDrop pair result %@", "\($0)") })
            }
        }
        if let kind = args.string(forKey: "dev_fake_session") {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) { self.coordinator.debugFakeSession(kind) }
        }
        if args.bool(forKey: "dev_fake_offer") {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) { self.coordinator.debugFakeOffer() }
        }
        // Vault client: `-dev_vault_peer host:port` puts a beacon on the radar; `-dev_vault_mount host:port`
        // mounts straight away (`-dev_vault_pin 1234` supplies the PIN).
        if let v = args.string(forKey: "dev_vault_peer"), let (h, p) = hostPort(v) {
            let id = "debug-vault-\(h):\(p)"
            vaultBeacons[id] = Peer(instanceId: id, name: "Vault @\(h):\(p)", host: h, port: p, sources: [.manual],
                                    vault: VaultDescriptor(vaultName: "Vault @\(h):\(p)", writable: true, needsPin: args.string(forKey: "dev_vault_pin") != nil))
            mergePeers()
        }
        if let v = args.string(forKey: "dev_vault_mount"), let (h, p) = hostPort(v) {
            let pin = args.string(forKey: "dev_vault_pin")
            let peer = Peer(instanceId: "debug-vault", name: "vault@\(h):\(p)", host: h, port: p, sources: [.manual],
                            vault: VaultDescriptor(vaultName: "vault@\(h):\(p)", writable: true, needsPin: pin != nil))
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { self.vaultExplorer.mount(peer, pin: pin) }
            if let script = args.string(forKey: "dev_vault_script") { DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { self.vaultExplorer.runDebugScript(script) } }
        }
        if let screen = args.string(forKey: "dev_open"), screen.hasPrefix("drive") {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { self.driveOpen = true }
        }
        if let mode = args.string(forKey: "dev_vault") {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) { self.vaultHost.startDebug(mode: mode) }
        }
        // "Scan a code" without a camera: `-dev_join '<WIFI:… code>'` joins for real (system prompt; device only);
        // `-dev_join_skip_wifi '<code>'` skips the Wi-Fi step (the simulator shares the Mac's network) and goes
        // straight to connect + announce.
        if let v = args.string(forKey: "dev_join"), let code = WifiQr.parse(v) {
            DispatchQueue.main.asyncAfter(deadline: .now() + 2.0) { self.wifiJoin.join(code) }
        }
        if let v = args.string(forKey: "dev_join_skip_wifi"), let code = WifiQr.parse(v) {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) { self.wifiJoin.connectForDebug(code) }
        }
    }

    /// Sends a generated 4 MiB file to `host:port` (`-dev_send`, Settings → Developer).
    func debugSend(host: String, port: Int) {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("self-test.bin")
        if !FileManager.default.fileExists(atPath: url.path) {
            try? Data((0..<(4 * 1024 * 1024)).map { UInt8($0 % 251) }).write(to: url)
        }
        let peer = Peer(instanceId: "dev-send", name: "dev \(host)", host: host, port: port, sources: [.manual])
        coordinator.sendTo(peer, urls: [url])
    }
    #endif

    /// Foregrounded again: sockets/mDNS may have been torn down while suspended.
    func resume() {
        vaultExplorer.livePaused = false
        backups.refreshLoginItem()
        guard started else { return }
        pasteboard.refresh()
        wifiJoin.resumed()
        inbox.refresh()
        KeepAwake.shared.refresh()
        qrShare.resume()
        vaultHost.resume()
        var rebound = false
        // iOS may have revoked the listening socket while we were suspended. Only if nobody answers on it
        // any more do we rebind (a new port) — in-flight sessions use their own accepted sockets.
        if listener.port == 0 || (wasBackgrounded && !NetProbe.isListening(port: listener.port)) {
            listener.stop()
            try? listener.start { [weak self] socket, _ in
                DispatchQueue.main.async { self?.coordinator.handleInbound(socket) }
            }
            listenerPort = listener.port
            rebound = true
        }
        // mDNS registrations don't survive suspension either; also retry after a Local Network denial
        // (the user may have just flipped the switch in Settings).
        if rebound || wasBackgrounded || networkNotice != nil { restartDiscovery() }
        wasBackgrounded = false
    }

    private var wasBackgrounded = false
    func didEnterBackground() { wasBackgrounded = true; vaultExplorer.livePaused = true; wifiJoin.enteredBackground() }

    func restartDiscovery() {
        guard discoveryEnabled, Self.welcomeSeen, listener.port > 0 else { return }
        discovery.start(port: listener.port)
        vaultDiscovery.start()
    }

    // MARK: My devices

    private func showPairPrompt(_ p: PairPrompt) {
        pairPrompt?.resolve(false)        // a newer request replaces one nobody answered
        pairPrompt = p
        MacBackups.surface()
        #if DEBUG
        NSLog("CrossDrop pair request from %@ code %@", p.peerName, p.sas)
        if UserDefaults.standard.bool(forKey: "dev_autopair") {
            DispatchQueue.main.asyncAfter(deadline: .now() + 4) { self.answerPairPrompt(p, true) }
        }
        #endif
    }

    /// The person answered the pairing request on screen.
    func answerPairPrompt(_ p: PairPrompt, _ yes: Bool) {
        if pairPrompt?.id == p.id { pairPrompt = nil }
        p.resolve(yes)
    }

    /// Ask `peer` to become one of "My devices": both screens show the code `onCode` gets, the other person agrees. `done`
    /// says how it ended (main thread). Cancel the returned token to stop waiting.
    func pair(with peer: Peer, onCode: @escaping (String) -> Void, done: @escaping (AddDeviceResult) -> Void) -> CancelToken {
        let token = CancelToken()
        guard let host = peer.host else { done(.failed); return token }
        let engine = self.engine, store = pairings, port = peer.port, id = ControlChannel.newPairId()
        Thread.detachNewThread {
            let result: AddDeviceResult
            do {
                let got = try engine.control(host: host, port: port, readTimeout: ControlChannel.pairWait, cancel: token) { ch -> ([UInt8], String)? in
                    let code = ch.sas
                    DispatchQueue.main.async { onCode(code) }
                    return try ch.pair(pairId: id).map { ($0, ch.peerName) }
                }
                if let (key, name) = got {
                    store.add(id: id, name: name, key: key, accept: true)
                    result = .paired
                } else {
                    result = .declined
                }
            } catch {
                result = .failed
            }
            DispatchQueue.main.async { if !token.isCancelled { done(result) } }
        }
        return token
    }

    func unpair(_ id: String) {
        pairings.remove(id)
        clipboard.forget(id)
    }

    func setAccept(_ id: String, _ on: Bool) { pairings.setAccept(id, on) }
    func setClipboard(_ id: String, _ on: Bool) { pairings.setClipboard(id, on) }

    // MARK: manual peers (debug / "add by address")

    func addManualPeer(name: String?, host: String, port: Int) {
        let id = "manual-\(host):\(port)"
        manual[id] = Peer(instanceId: id, name: name ?? "\(host):\(port)", host: host, port: port, sources: [.manual])
        mergePeers()
    }

    private func sightedPeers() -> [Peer] {
        var merged = bonjour
        // After Bonjour: for a device seen both ways, its own advert speaks for it. Except for where it is while we are on its
        // CrossDrop Wi-Fi: the advert may still carry its address on the router's network, which we left.
        for (k, v) in announced.peers {
            if merged[k] == nil { merged[k] = v }
            else if DirectWifi.isLinkAddress(v.host), !DirectWifi.isLinkAddress(merged[k]?.host) { merged[k]?.host = v.host; merged[k]?.port = v.port }
        }
        for (k, v) in vaultBeacons { merged[k] = v }
        for (k, v) in manual { merged[k] = v }
        return Array(merged.values)
    }

    private func mergePeers() {
        let sighted = sightedPeers()
        peers = sighted.filter(liveness.admits)
            .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
        presence.update(radar: peers)
        if !peers.isEmpty { networkNotice = nil }       // discovery clearly works now
        if sighted.contains(where: { $0.probeable && !liveness.admits($0) }) { liveness.poke() }   // verify newcomers now
    }

    // MARK: notifications

    private func requestNotificationPermission() {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
    }

    private func notify(title: String, body: String) {
        let c = UNMutableNotificationContent()
        c.title = title; c.body = body; c.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: title, content: c, trigger: nil))
    }

    private func notifyOffer(_ offer: IncomingOffer) {
        guard UIApplication.shared.applicationState != .active else { return }
        let c = UNMutableNotificationContent()
        let n = offer.offer.files.count
        switch offer.kind {
        case .some(OfferKind.text) where offer.text != nil:
            c.title = isLinkText(offer.text!) ? tr("{0} sent you a link", offer.peerName) : tr("{0} sent you some text", offer.peerName)
            c.body = String(offer.text!.prefix(120))
        case .some(OfferKind.contact):
            let cards = max(1, offer.contacts.count)
            c.title = trPlural(cards, one: "{0} sent you a contact", other: "{0} sent you {n} contacts", offer.peerName)
            c.body = offer.contacts.isEmpty ? tr("Open CrossDrop to add it") : ContactCards.title(names: offer.contacts.map(\.name))
        case .some(OfferKind.camera):
            c.title = tr("{0} wants to share their camera", offer.peerName)
            c.body = tr("Open CrossDrop to watch their photos arrive live")
        case .some(OfferKind.switchPhones):
            c.title = tr("{0} wants to move to this {1}", offer.peerName, Platform.deviceNoun)
            c.body = tr("Open CrossDrop to start")
        default:
            c.title = tr("{0} wants to send you files", offer.peerName)
            c.body = n == 1 ? offer.offer.files[0].name : trPlural(n, one: "1 file", other: "{n} files")
        }
        c.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: offer.id.uuidString, content: c, trigger: nil))
    }
}

import UserNotifications

/// Lets the clipboard sync reach the pasteboard glue, which is made after it.
private final class PasteboardBox: @unchecked Sendable {
    weak var target: PasteboardShare?
}
