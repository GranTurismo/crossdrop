# CrossDrop: idea and functionality

This document describes what CrossDrop is and what it does: the idea behind it, every feature and
how it behaves, and the privacy and security guarantees it makes. It leaves out visual design and
implementation details.

*State as of 2026-11-17: Android 0.4.0, desktop 0.4.0, iOS 1.1.0, plus the unreleased features in
sections 3.15–3.20 (see [IDEAS.md](IDEAS.md) for their status).*

Related docs: [README.md](README.md) (short pitch), [AGENTS.md](AGENTS.md) (architecture, wire
protocol, build and test notes), [PRIVACY.md](PRIVACY.md), [desktop/RELEASE.md](desktop/RELEASE.md),
[ios/RELEASE.md](ios/RELEASE.md). [OVERVIEW.md](OVERVIEW.md) is an older, Android-only snapshot
from October 2025.

---

## 1. The idea

CrossDrop is an ad-free, privacy-first way to move files between your phone and your computer, in
either direction, without a cable. Devices on the same Wi-Fi find each other automatically. You
pick a device, pick files, and they go straight from one device to the other with end-to-end
encryption. There are no accounts, no servers, no internet, no analytics and no ads.

Besides device-to-device sending, it can also:

- **Send to anyone**: share files with a device that doesn't have CrossDrop. A computer types a short
  address and a 6-digit code into its browser, a phone scans a QR code, and the files download there.
- **Wireless Drive**: turn a phone or computer into a network drive that Finder, Windows
  Explorer, any browser, or another CrossDrop device can browse, stream from and upload to.

### Principles

| Principle | What it means in practice |
| --- | --- |
| Ad-free / privacy-first | Nothing leaves the local network. No accounts, analytics, crash reporting or cloud. A device's identity is a random token that changes on every launch. Received files are kept out of cloud backups. |
| Full local speed | Files travel directly between the two devices at Wi-Fi speed, never through a server. Re-sending a file ships only the parts that changed, and an interrupted transfer picks up where it stopped. |
| Small install | The Android app stays under 15 MB (measured Nov 2026: 8.4 MB APK, 6.9 MB AAB). Desktop bundles its own runtime, so the target doesn't apply there. |
| Every platform talks to every other | Android, macOS, Windows, iPhone, iPad and Mac (Catalyst) all interoperate. Any device can send to, receive from, or open a drive on any other. |

---

## 2. Platforms

| Platform | Requires | Version | Distribution |
| --- | --- | --- | --- |
| **Android** | Android 10+ | 0.3.1 | Google Play |
| **macOS** | — | 0.3.0 | DMG. Unsigned by default; Developer ID signing and notarization are opt-in |
| **Windows** | — | 0.3.0 | MSI + EXE, per-user install (no admin prompt), unsigned |
| **iPhone / iPad / Mac (Catalyst)** | iOS 16+ | 1.0.0 | App Store |

---

## 3. Features

The app has four areas: **Radar** (find devices and send), **Transfers** (the live transfer and
history), **Inbox** (received files) and **Settings**.

### 3.1 Discovering nearby devices

- Devices running CrossDrop on the same Wi-Fi appear on the Radar automatically. There is
  nothing to pair or sign into.
- Your own device is shown with the name others see. Tap it to rename.
- On Android, Bluetooth LE is used as well, to estimate how close each nearby device is. Devices
  seen only over Wi-Fi have no distance estimate. A device seen over both Wi-Fi and Bluetooth
  appears once.
- **Wireless Drives** on the network appear too, marked "PIN protected" when they need a
  passcode.
- A device appears only after it answers a reachability check and disappears after two missed
  checks (4 s apart). A crashed app, a sleeping laptop or a phone that left the Wi-Fi therefore
  doesn't linger.
- A device whose name hasn't arrived yet shows as "Nearby device", never as a raw identifier.
  Your own device is never listed as a peer.
- If Bluetooth or notification permission is missing, a notice ("nearby devices may be hidden")
  stays until it is granted.
- First launch on macOS and iOS asks for Local Network access; Windows Firewall asks once (allow
  private networks). **Rescan network** in Settings picks up devices after approving.

### 3.2 Sending files

Tap a device to open **Send to <name>**:

- **Photos & videos**: the Android photo picker (gallery, albums, Google Photos where supported).
- **Files**: the system document picker, any type, multi-select.

On desktop, a native file dialog opens. On iOS/iPadOS, files other apps open in CrossDrop (and,
on iPad and Mac, files dragged onto the window: "Drop to send") wait on the Radar until you tap a
device.

### 3.3 Receiving files

An incoming offer shows the sender's name and the file list, with **Accept** and **Decline**.
Unanswered offers auto-decline after 45 seconds, and a newer offer replaces an older pending one.
Accepted files go to the **Inbox**. On desktop, an offer brings the window forward and posts a
notification, even while the app is hidden in the menu bar or tray.

### 3.4 Verification code

Both devices show the same **6-digit verification code** during a transfer. Comparing the codes
rules out a man-in-the-middle.

### 3.5 During a transfer

The transfer screen shows the peer, the current file, percentage done, speed, the verification
code, and a "Δ … already local" line when bytes were skipped because the receiver already had
them. It has **Cancel transfer** and **Done**.

States: *Establishing secure channel → Waiting for <peer> to accept → Transferring → Transfer
complete / Failed / Cancelled*.

### 3.6 Smart re-sends and resume

- **First-time sends start immediately.** There is no up-front scanning delay before bytes flow.
- **Re-sends ship only what changed.** If the receiver already has the file, or an older version
  of it, only the changed parts cross the network. Sending an identical file again transfers
  **0 bytes**.
- **Interrupted transfers resume.** Whatever arrived before a disconnect is kept, and the retry
  continues from there.
- **Every file is verified.** Each piece is checked on arrival and each file is checked as a
  whole. Corrupt data is detected and fetched again, never saved.
- **Older versions still work.** When one side runs an older CrossDrop, both fall back
  automatically to the features they share.

### 3.7 Transfers and history

The Transfers area shows the live session plus a persisted **history**: direction, peer, first
file name or "N files", total size, outcome (completed / failed / declined / cancelled) and time.
Each session is recorded once, when it ends. On Android, history keeps the last 100 entries.
**Clear** wipes it.

### 3.8 Inbox

Received files are listed with an **Open** action (Android: opens in another app; iOS:
QuickLook; desktop: reveal in Finder or File Explorer) and **Wipe all**. On Android, files stay
inside the app, not in shared Downloads, until you open or export them. On iOS they are visible
in the Files app under CrossDrop → Received. Wiping overwrites each file with zeros before
deleting it, and also clears the data kept for smart re-sends.

### 3.9 Send to anyone (no app needed)

Tap **"to anyone"** on the Radar and pick files. A QR code appears ("Scan with any camera — no app
needed"), or you can copy the link instead. The receiver opens a web page in any browser and can
download each file or everything as one zip.

- The link contains a random secret. Anyone without it gets "not found", so the share is
  invisible to people who didn't scan the code.
- Live status: *Waiting for a scan → Receiver connected → Delivered — all files downloaded*.
- The link stops working as soon as you tap **Stop sharing** or close the screen.
- Both devices must be on the same Wi-Fi.
- A finished share is recorded in history as "browser share".

### 3.10 Wireless Drive: hosting

Open it from **Settings → Turn into drive** ("Turn this phone/Mac/PC into a drive"):

1. **Choose what to share**: the app's own drive folder, or **any folder** (Android: a system
   folder picker such as Documents or DCIM; desktop: any folder except system and profile roots;
   iOS: a folder from the Files picker).
2. **Set two options**: **Let guests add & edit files** (off by default, meaning view and download
   only) and **4-digit passcode** (recommended on shared Wi-Fi).
3. **While the drive is on**, the device shows "● Drive is on", what is shared, a QR code, a
   copyable address (it prefers `http://<ip>:8080/`) plus the passcode, live upload/download
   counters, and **Stop Sharing Drive**.
4. **Connect guide** with step-by-step instructions:
   - **Mac**: Finder → ⌘K → paste the address. The drive mounts like a disk.
   - **Windows**: "Add a network location".
   - **Browser**: works on iPhone and iPad too.
   - **Troubleshooting**: guest vs. main Wi-Fi, client isolation on hotel or school networks
     (fix: use a personal hotspot), VPNs, slow previews.

Rules for what can be shared:

- Desktop refuses drive roots, the home folder and its parents, system folders
  (`Windows`, `Program Files`, `~/Library`, `AppData`…), other users' profiles and CrossDrop's own
  data.
- Android itself blocks sharing the `Download` root and `Android/*`.

While the drive is on, Android keeps serving with the screen off. Desktop keeps the machine
awake. iOS serves only while CrossDrop is on screen and pauses the drive when you switch apps.

### 3.11 Wireless Drive: what guests can do

One address serves three kinds of visitors:

| Visitor | What it can do |
| --- | --- |
| **Browser** (any device) | Browse folders, open files, stream media with seeking, download. With editing allowed: upload (up to 256 files at once). |
| **Finder / Windows Explorer** | Mount the drive like a disk. With editing allowed: save files, create folders, copy, move, rename and delete. |
| **Another CrossDrop device** | Open it in-app over an encrypted connection (see §3.12). |

Protection:

- **Read-only is the default.** Every write is refused unless guests may edit.
- **Passcode**: when set, Finder and Windows ask for **name `drive` / the 4-digit passcode**, and
  the browser page shows a PIN prompt. Five wrong attempts from one device lock it out for 60 s.
- Uploads appear only after they have fully arrived and been verified. A half-finished upload
  never shows up as a broken file.
- Moving or copying something onto the drive root, or onto a folder that contains it, is refused
  (either would wipe data).
- Writes stop before the host's disk is full (32 MiB is always kept free).
- A drive hosted on Windows rejects file names Windows can't store, with an error naming the
  problem, rather than silently renaming them. Changing only the case of a name
  (`photo.jpg` → `Photo.jpg`) works.

Not supported: SMB. Unrooted Android can't serve it, so iOS Files' "Connect to Server" isn't
offered. Browsers on iPhone and iPad work instead.

### 3.12 Opening someone else's drive

Tap a drive on the Radar to get two choices:

- **Mount vault**: the in-app explorer over an **encrypted** connection. Browse folders,
  multi-select and download, upload, enter a PIN if needed ("wrong PIN — try again"), and stream
  media. Videos and music play straight from the remote drive, with seeking, without downloading
  them first.
- **Open in browser**: the same drive in the browser.

### 3.13 Running in the background

| Platform | Behavior |
| --- | --- |
| Android | While a transfer or drive is active, it keeps running in the background with a progress notification. When idle, nothing runs in the background. |
| macOS / Windows | Closing the window hides the app to the menu bar or tray; it keeps receiving. Incoming offers bring it back. ⌘Q or tray → Quit exits. The computer is kept awake while transferring or serving a drive. Launching the app again shows the existing window instead of starting a second copy (Windows). If Windows has no tray, closing the window quits. |
| iOS / iPadOS | Transfers get about 30 s after you leave the app, then pause. The screen stays on while a session is live. A hosted drive only answers while the app is on screen. |

### 3.14 Settings

| Section | Contents |
| --- | --- |
| Identity | Device name (the name others see), device id |
| Discovery | **Wi-Fi** toggle; **Bluetooth LE** toggle (Android only); **Rescan network** (desktop and iOS, for after the OS local-network or firewall prompt) |
| Wireless drive | **Turn into drive** |
| Storage | Inbox file count and size, **Wipe inbox**, **Clear transfer history** |
| About | Version, encryption summary ("X25519 · HKDF-SHA256 · ChaCha20-Poly1305"), "No cloud. No accounts. No tracking." |
| Developer (debug builds only) | Listening port, **Loopback self-test** (send 4 MB to yourself), **Add peer by address** |

### 3.15 Send to several devices at once

The send sheet lists the other nearby devices under **Also send to**; tick any of them and the same
photos, files, text or camera shots go to all of them at once, each over its own encrypted
connection. A send to several devices shows one screen with a row per device (progress, outcome and
that device's 6-digit code); **Retry** resends only to the devices that failed or declined. On
desktop, files dropped on the window or opened with CrossDrop wait on the Radar until you pick one
or more devices.

### 3.16 Share from any app

| Platform | How |
| --- | --- |
| Android | **Share → CrossDrop** in any app opens a device picker over that app, already scanning. Tap a device to send straight away, or tick several. Devices you've sent to before appear directly in the system share menu (Direct Share). Progress stays in the sheet and the notification; the sheet closes itself when everything is delivered. |
| iPhone / iPad / Mac | A share extension: **Share → CrossDrop** finds devices and sends from inside the share sheet (keep it open until it says Sent). |
| macOS | Drag files onto the window, use **Open With → CrossDrop** in Finder, or drop them on the Dock icon. |
| Windows | Drag files onto the window, or right-click → **Send to → CrossDrop** in Explorer (MSI/EXE install). |

### 3.17 Text and links

Text and links can be sent like files (send sheet → **Text**, shared from another app, or **Send
text or a link** on desktop, which starts with the clipboard). The receiver sees the text itself
with **Copy**, plus **Open** for a link; nothing is saved to the inbox. Older versions receive it as
a `.txt` file.

### 3.18 Live camera

Send sheet → **Camera** opens CrossDrop's own camera (Android and iPhone/iPad). Every photo or video
taken there is saved to your gallery and sent at once to the chosen devices. The first shot asks the
other device ("wants to share their camera"); once accepted, the rest arrive without asking and fill
a live viewer, newest shot large with a strip of earlier ones (also on Mac and Windows). Closing the
viewer ends it; the next shot would ask again.

### 3.19 Switch phones

Send sheet → **Switch** moves the whole photo and video library and the address book to the chosen
device, Android ↔ iPhone in either direction. The receiving phone accepts once; the move then runs
in batches without further prompts. Photos and videos go to the gallery with their original dates,
contacts to the address book (people already there are skipped), anything else to the inbox. If the
connection drops, starting again continues with what hasn't arrived yet. A computer can be the
target too: it keeps a dated backup folder under Pictures with the media and a `Contacts.vcf`.
Messages, apps and app data can't be moved.

### 3.20 Send a contact

Send sheet → **Contact** sends one or a few contacts on their own. Android shows CrossDrop's own
searchable list (tick several); iPhone, iPad and Mac use the system contact picker. A contact shared
from the Contacts app, or any `.vcf` sent as a file, goes the same way. The receiving phone shows who
it is (name and number) and adds it with **Add to contacts** — people already there are skipped — then
offers **View** to open the new contact. Without contacts access the card waits in the inbox and
**Allow** adds it later. Computers save the card as a `.vcf` in the inbox. Older versions receive the
`.vcf` file.

### 3.21 Connect with no shared Wi-Fi (show a code, scan a code)

Two phones with no Wi-Fi in common link directly: **Connect directly** asks which side you are.
**Show a code** (Android) makes a private, internet-free Wi-Fi link and shows one code. **Scan a code**
(Android, iPhone) reads it inside CrossDrop: the phone asks once to join, connects straight to the
phone that showed the code, and both appear on each other's radar, so either can send. A phone without
CrossDrop can still scan the same code with its camera and receive through "Send to anyone". Any
ordinary Wi-Fi code (a router's sticker) can be scanned too. Tapping a phone the radar only hears over
Bluetooth (nearby, not on your Wi-Fi) offers the same two choices. **Leave** (radar row "Linked with …")
ends the link and the phone returns to its usual Wi-Fi.

### 3.23 Shake to connect

With the radar on screen, shake your phone while the other person shakes theirs: each phone opens the
other's send sheet ("You shook phones with …"), so there's no guessing which of several devices is
theirs. Works between Android and iPhone; both need to be on each other's radar (same Wi-Fi, or linked
with a code). After a shake with no partner yet, the radar says to shake the other phone too. Settings →
**Shake to connect** turns it off. The motion sensor is only read while the radar is showing.

### 3.22 Back up to a computer, and free up space

Settings → **Back up to a computer** → pick the computer on the radar. Both screens show the same
6-digit code and the computer asks **Pair with …?** (Settings → My devices lists and unpairs paired
phones). From then on, whenever CrossDrop is open and the computer is on the same Wi-Fi, new photos and
videos copy to it at full quality with their dates and places, filed as
`Pictures/CrossDrop Backup/<phone>/<year>/<month>/` (the folder can be changed). Nothing already there
is sent twice. **Free up space** (Android 11+) offers to delete phone copies older than 30 days that are
safely on the computer: the computer first re-reads every file, then Android asks for confirmation.
A device that is not paired can't back up to a computer, and backups never go anywhere else, even to a
device using the computer's name. Phone → computer only (iPhone as a sender comes later).

### 3.24 Share the clipboard with your own devices

Copy on one of your devices, paste on another. Settings → **My devices** → **Share clipboard**, per paired device,
turned on on both (until the other side has it on, its row says "Off on …: turn it on there too"; the side that
is refused says the other one is sharing). Text only, up to 256 KB. It goes only to paired devices that prove the
pairing on that very connection; a device using the same name gets nothing.

- **Computers** (macOS, Windows, Linux): every copy goes out by itself, and what arrives is pasted onto the
  clipboard. Copies that password managers mark as secret (1Password, Bitwarden, KeePassXC…) stay on the computer.
- **Android** only lets an app read the clipboard while it is on screen, so a copy goes out when you **open
  CrossDrop** (if it was made in the last 10 minutes), or at once with the **Share clipboard** tile in Quick
  Settings (it then says who got it). Android shows its own "CrossDrop pasted from your clipboard" notice when
  that happens. What arrives is put on the clipboard straight away, even with CrossDrop in the background.
- A copy that arrived is never sent back or passed on to a third device. A copy waits up to a minute for a
  device that isn't found yet, no longer.
- **iPhone and iPad** (1.6.0): iOS asks every time an app reads the clipboard, so CrossDrop doesn't read it by itself.
  When you open CrossDrop after copying something, the radar says "You copied something" with Apple's **Paste**
  button; one tap sends it, without any prompt. Copies from your other devices land on the clipboard while CrossDrop
  is open (iOS pauses it otherwise; a copy waits a minute for it). The **Mac App Store** version works like the
  desktop app: automatic both ways.

---

## 4. Platform differences

| Feature | Android | macOS / Windows | iOS / iPadOS / Catalyst |
| --- | --- | --- | --- |
| Wi-Fi discovery | ✅ | ✅ | ✅ |
| Bluetooth proximity (distance estimate) | ✅ | ❌ | ❌ |
| Send / receive | ✅ | ✅ | ✅ |
| Smart re-sends + resume | ✅ | ✅ | ✅ |
| Send to anyone (QR) | ✅ | ✅ | ✅ |
| Host a Wireless Drive | ✅ (app folder or any picked folder) | ✅ (any safe folder) | ✅ (only while on screen) |
| Open another drive in-app | ✅ | ✅ | ✅ |
| Drag-and-drop to send | ❌ | ✅ | ✅ (iPad / Mac) |
| Send to several devices at once | ✅ | ✅ | ✅ |
| In the system share menu | ✅ (+ Direct Share) | Open With / Dock (Mac), Send to (Windows) | ✅ (share extension) |
| Text and links | ✅ | ✅ | ✅ |
| Live camera: take and send | ✅ | ❌ | ✅ (iPhone / iPad) |
| Live camera: viewer | ✅ | ✅ | ✅ |
| Switch phones: from this device | ✅ | ❌ | ✅ |
| Switch phones: to this device | ✅ (gallery + contacts) | ✅ (backup folder) | ✅ (Photos + Contacts) |
| Send a contact | ✅ (in-app picker, share menu) | Send a `.vcf` | ✅ (system picker, share menu) |
| Receive a contact | ✅ (added to contacts) | ✅ (saved as `.vcf`) | ✅ (added to contacts) |
| Background operation | Full, with notification | Menu bar / tray, keeps awake | ~30 s, then pauses |
| Share the clipboard (My devices) | ✅ (on opening CrossDrop or the Quick Settings tile; receives any time) | ✅ (automatic both ways) | ✅ (Paste button on the radar; receives while open) |

---

## 5. Privacy and security

**What is stored, and where**

| Data | Android | Desktop | iOS |
| --- | --- | --- | --- |
| Received files | Inside the app (not shared storage) | CrossDrop's app-data folder (`~/Library/Application Support/CrossDrop` or `%LOCALAPPDATA%\CrossDrop`) | Files app → CrossDrop → Received |
| Transfer history | Last 100 sessions, on device | On device | On device |
| Device name, settings | On device | On device | On device |
| Hosted drive | The app's drive folder or a picked folder | The app's drive folder or a chosen folder | The app's Drive folder or a picked folder |
| Paired devices ("My devices") | The paired computer's name and a shared key, in app storage | Paired phones' names and keys, in app storage | — |
| Backups | Which photos the computer confirmed (a ledger), in app storage | The photos and videos in the backup folder, plus an index in app storage | — |

**Privacy properties**

- The device identity is regenerated on **every launch**, and a drive's id every time the drive
  starts. Nothing long-lived goes on the wire. A pairing ("My devices") is the one long-lived link,
  made only when both people agree and compare the code; it is never advertised, and devices
  recognise each other with proofs that are different every time.
- No network traffic leaves the local network. There are no third-party SDKs, analytics, crash
  reporting or ads.
- On Android, Wi-Fi and Bluetooth scanning are declared as not used for location. Location
  permission is requested only on Android 11 and older, where Bluetooth scanning requires it.
  Received files are excluded from cloud backups.

**Android permissions**

| Permission | Why |
| --- | --- |
| Internet, network state, Wi-Fi state, Wi-Fi multicast | Local network connections and device discovery |
| Nearby Wi-Fi devices (Android 13+) | Wi-Fi discovery |
| Bluetooth scan / advertise / connect (Android 12+), or location (Android 11 and older) | Bluetooth proximity |
| Notifications, foreground service, wake lock | Background transfers and drive hosting |
| Vibrate | Haptic tick when tapping a device |
| Change network state | Joining another phone's private link after scanning its code |
| Camera | CrossDrop's camera, and scanning another phone's code |
| Photos and videos, media location | Switch phones and backups (photos keep where they were taken) |

**Security guarantees**

- **Eavesdroppers on the Wi-Fi** can't read transfers or in-app drive sessions: they are
  end-to-end encrypted with fresh keys every launch (forward secrecy). Reordered, replayed,
  dropped or tampered data is rejected.
- **Active man-in-the-middle**: detectable by comparing the 6-digit verification code. There is
  no out-of-band pairing yet.
- **Hostile senders**: incoming file names are sanitized (including names that are dangerous on
  Windows), files can't be written outside their folder, and drive paths can't escape the shared
  folder.
- **Drive passcode**: the in-app drive connection proves the passcode without ever sending it.
- **Browser features** (Send to anyone, the drive's browser and Finder/Windows access) use
  **plain HTTP on the local network**. They are protected by an unguessable link (share) or an
  optional passcode (drive), not by TLS. The iOS versions also block DNS-rebinding and
  cross-site attacks and limit slow connections; Android and desktop don't yet (see §7).

---

## 6. Timings and limits

| What | Value |
| --- | --- |
| Incoming offer auto-declines after | 45 s |
| Device reachability check | every 4 s; hidden after 2 misses |
| Drive passcode lockout | 5 wrong attempts → 60 s |
| Browser upload to a drive | up to 256 files at once |
| Free space kept on a drive host | 32 MiB |
| In-app drive connections | up to 16 at once; idle ones close after 45 s |
| Transfer history (Android) | last 100 sessions |
| Shared clipboard | text up to 256 KB; a copy waits 1 min for a device; Android shares on open only copies from the last 10 min |

---

## 7. Not built yet / known gaps

- **Android and desktop browser servers lack DNS-rebinding and cross-site protection.** The iOS
  share and drive servers have it. Without it, a malicious web page opened on the same Wi-Fi could
  reach an open (no-passcode), writable drive.
- **No Bluetooth proximity on desktop or iOS**, so those platforms show no distance estimate.
- **iOS transfers pause** when the app is suspended (about 30 s of background time), and an
  iOS-hosted drive only answers while the app is on screen.
- **Desktop**: the macOS download is about 80 MB (bundled runtime).
  Windows installers are unsigned, so SmartScreen warns. A Microsoft Store release would need
  signing.
- **Planned, not started**: playing media while it is still being transferred (only drives
  stream today), acoustic pairing to replace comparing codes, using several network paths at
  once, and Wi-Fi Direct.
