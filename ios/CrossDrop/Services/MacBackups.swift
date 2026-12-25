import Foundation
import UIKit
import UserNotifications
#if targetEnvironment(macCatalyst)
import ServiceManagement
#endif
@preconcurrency import CrossDropCore

/// The Mac app as the computer a phone backs up to (the desktop app's "My devices → backups"), and "Start when you log in",
/// which such a computer needs: after a restart it has to be listening again. iPhone and iPad keep no backups (`keeper` nil).
@MainActor
final class MacBackups: ObservableObject {
    /// `~/Pictures/CrossDrop Backup` (sandbox entitlement `assets.pictures.read-write`); nil on iPhone and iPad.
    let folder: URL?
    let keeper: BackupKeeper?
    /// When a phone last backed up here, by pairing id (this launch, else the day it was filed is not known).
    @Published private(set) var last: [String: Date] = [:]
    /// The backup folder can't be written: its disk is full, or macOS refused.
    @Published private(set) var cannotSave = false
    @Published private(set) var startsAtLogin = false
    var onProblem: (() -> Void)?

    private let pairings: PairingStore
    private var activity: NSObjectProtocol?
    private static let lastKey = "backup_last"

    init(pairings: PairingStore) {
        self.pairings = pairings
        #if targetEnvironment(macCatalyst)
        let fm = FileManager.default
        let pictures = (try? fm.url(for: .picturesDirectory, in: .userDomainMask, appropriateFor: nil, create: true))
            ?? fm.urls(for: .downloadsDirectory, in: .userDomainMask)[0]
        let dir = pictures.appendingPathComponent("CrossDrop Backup", isDirectory: true)
        let state = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Backups", isDirectory: true)
        folder = dir
        keeper = BackupKeeper(stateDir: state, root: { dir }, deviceName: { pairings.get($0)?.name })
        startsAtLogin = SMAppService.mainApp.status == .enabled
        if let saved = UserDefaults.standard.dictionary(forKey: Self.lastKey) as? [String: Double] {
            last = saved.mapValues { Date(timeIntervalSince1970: $0) }
        }
        #else
        folder = nil
        keeper = nil
        #endif
        keeper?.onCannotSave = { [weak self] broken in
            DispatchQueue.main.async {
                self?.cannotSave = broken
                if broken { self?.onProblem?() }
            }
        }
    }

    /// At launch: file what arrived but couldn't be filed last time.
    func start() {
        guard let keeper else { return }
        let ids = pairings.devices.filter(\.backup).map(\.id)
        DispatchQueue.global(qos: .utility).async { keeper.recover(pairIds: ids) }
        pairingsChanged()
    }

    /// While a phone backs up here, macOS must not nap the app when its window is closed or covered (the Mac may still sleep).
    func pairingsChanged() {
        guard keeper != nil else { return }
        let needed = pairings.devices.contains(where: \.backup)
        if needed, activity == nil {
            activity = ProcessInfo.processInfo.beginActivity(options: .userInitiatedAllowingIdleSystemSleep, reason: "Keeping a phone's photos")
        } else if !needed, let a = activity {
            ProcessInfo.processInfo.endActivity(a); activity = nil
        }
    }

    func backedUp(_ pairId: String) {
        last[pairId] = Date()
        UserDefaults.standard.set(last.mapValues(\.timeIntervalSince1970), forKey: Self.lastKey)
    }

    func setStartsAtLogin(_ on: Bool) {
        #if targetEnvironment(macCatalyst)
        do { if on { try SMAppService.mainApp.register() } else { try SMAppService.mainApp.unregister() } }
        catch { NSLog("CrossDrop login item: %@", String(describing: error)) }
        // Switched off in System Settings before: only the person can allow it again, there.
        if on, SMAppService.mainApp.status == .requiresApproval { SMAppService.openSystemSettingsLoginItems() }
        refreshLoginItem()
        #endif
    }

    /// The person may have changed it in System Settings meanwhile.
    func refreshLoginItem() {
        #if targetEnvironment(macCatalyst)
        startsAtLogin = SMAppService.mainApp.status == .enabled
        #endif
    }

    func showFolder() {
        guard let folder else { return }
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        UIApplication.shared.open(folder)
    }

    /// Bring the app's window back when something needs the person (a phone asks to pair) and it is closed.
    static func surface() {
        #if targetEnvironment(macCatalyst)
        let app = UIApplication.shared
        guard !app.connectedScenes.contains(where: { $0.activationState == .foregroundActive }) else { return }
        // No session left = the window was closed: nil asks for a new one.
        app.requestSceneSessionActivation(app.openSessions.first, userActivity: nil, options: nil, errorHandler: nil)
        #endif
    }
}

/// "New screenshot from Pixel": said at once for the first photo, then at most every 30 s with everything that came meanwhile (twin of
/// the desktop's `ArrivalNotices`). A click on the message shows the photo's folder.
@MainActor
final class PhotoNotices: NSObject, UNUserNotificationCenterDelegate {
    static let onKey = "tell_photos"
    static let category = "photos"
    var isOn: Bool { UserDefaults.standard.object(forKey: Self.onKey) as? Bool ?? true }

    private var waiting: [String: BackupKeeper.Filed] = [:]
    private var quiet: Set<String> = []
    private static let gap: UInt64 = 30_000_000_000

    func start() { UNUserNotificationCenter.current().delegate = self }

    /// `more`: the same backup goes on with another batch, so it is said at the end.
    func arrived(pairId: String, phone: String, new: BackupKeeper.Filed, more: Bool) {
        waiting[pairId] = (waiting[pairId] ?? BackupKeeper.Filed()) + new
        guard !more, !quiet.contains(pairId), waiting[pairId]!.files > 0 else { return }
        quiet.insert(pairId)
        say(pairId, phone)
        Task { [weak self] in
            while true {
                try? await Task.sleep(nanoseconds: Self.gap)
                guard let self else { return }
                if (self.waiting[pairId]?.files ?? 0) == 0 { self.quiet.remove(pairId); return }
                self.say(pairId, phone)
            }
        }
    }

    private func say(_ pairId: String, _ phone: String) {
        guard let new = waiting.removeValue(forKey: pairId), let newest = new.newest, isOn else { return }
        let c = UNMutableNotificationContent()
        c.title = new.files == 1 && newest.lastPathComponent.lowercased().hasPrefix("screenshot")
            ? tr("New screenshot from {0}", phone)
            : trPlural(new.files, one: "New photo from {0}", other: "{n} new photos and videos from {0}", phone)
        c.body = newest.lastPathComponent
        c.categoryIdentifier = Self.category
        c.userInfo = ["folder": newest.deletingLastPathComponent().path]
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: UUID().uuidString, content: c, trigger: nil))
    }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        // Everything else is on the screen already when the app is.
        notification.request.content.categoryIdentifier == Self.category ? [.banner, .list] : []
    }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        guard let folder = response.notification.request.content.userInfo["folder"] as? String else { return }
        await MainActor.run { UIApplication.shared.open(URL(fileURLWithPath: folder, isDirectory: true)) }
    }
}

extension Fmt {
    /// "just now", "5 min ago", "2 hours ago" (the desktop's `relativeTime`).
    static func ago(_ date: Date) -> String {
        let mins = max(0, Int(Date().timeIntervalSince(date) / 60)), hours = mins / 60
        if mins < 1 { return tr("just now") }
        if mins < 60 { return trPlural(mins, one: "1 min ago", other: "{n} min ago") }
        if hours < 24 { return trPlural(hours, one: "1 hour ago", other: "{n} hours ago") }
        return trPlural(hours / 24, one: "1 day ago", other: "{n} days ago")
    }
}
