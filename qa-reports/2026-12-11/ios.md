# CrossDrop iOS QA report (iPhone/iPad app + Swift engine)

Build under test: origin/main e24827f (v0.14.0 / iOS 1.8.0), clean worktree `$Q/ios`, Debug build, iPhone simulator `qa-ios` (created and deleted by me), Mac-side peer `$Q/bin/crossdrop-cli` and the Kotlin desktop probe.
`Q=/private/tmp/claude-501/s/358394726243/scratchpad/qa`. Raw logs and 41 screenshots: `$Q/ios-work/` (`swift-test.log`, `gradle-interop.log`, `xcodebuild*.log`, `probe.log`, `hostile.log`, `recv-*.log`, `shots/*.png`).

## 1. Summary

**25 pass / 3 fail / 10 not tested** (plus 6 PARTIAL, counted in none of the three; 44 rows in all).

The three FAILs are low severity: the QR share server accepts forged Host headers (the brief expects them refused), a Vault MOVE/COPY with a foreign-host `Destination` is accepted, and 8 half-open LAN connections can block real senders for up to ~15 s. No data-integrity, crypto, path-traversal or wire-compatibility defect was found: every received file's SHA matched, and 17 hostile file names stayed inside the inbox.

## 2. Results

Result key: PASS / FAIL / PARTIAL / NOT TESTED. "Sim" = real run on the simulator, "Unit" = Swift or Kotlin test, "Interop" = Kotlin and Swift talking to each other.

| # | Scenario | How | Result | Evidence |
|---|---|---|---|---|
| 1 | `swift test` in `CrossDropCore` | Unit | PASS | `swift-test.log`: "Executed 184 tests, with 0 failures" |
| 2 | Kotlin⇄Swift wire compatibility (`SwiftInteropTest`) | Interop | PASS | `core/build/test-results/test/TEST-com.crossdrop.core.SwiftInteropTest.xml`: tests=10 skipped=0 failures=0 (delta resend both ways, Kotlin sender to Swift receiver across protocol versions, ...) |
| 3 | iOS Simulator build | Build | PASS | `xcodebuild.log`: BUILD SUCCEEDED (31 warnings) |
| 4 | Mac Catalyst build | Build only | PASS | `xcodebuild-cat.log`: BUILD SUCCEEDED (33 warnings). Running it is row 35 |
| 5 | Install, launch, radar, listener port logged | Sim | PASS | `shots/00-radar.png`; log "CrossDrop listening on :PORT" |
| 6 | Phone sends 4 MiB to a Mac peer (`-dev_send`) | Sim | PASS | `recv-a.log`, `recv-b.log`: OFFER self-test.bin 4194304, `completed`; `shots/d-sent.png` |
| 7 | Mac sends 20 MiB random file to the phone | Sim | PASS | `progress 20971520/20971520`, `completed 288ms`; received SHA equals source |
| 8 | Protocol versions 1, 2 and 3 into the Swift receiver (6 MB each) | Sim | PASS | `SHA MATCH` for `--version 1`, `2`, `3` |
| 9 | Delta sync: identical resend, then a modified file | Sim | PASS | identical resend `skipped=20971520` (0 bytes sent); modified copy `skipped=20897757` (about 73 KB sent); received SHA equals the modified file |
| 10 | 250 MB receive | Sim | PASS | `262144000/262144000`, `completed 1160ms` (about 226 MB/s on loopback), SHA prefix equal both sides |
| 11 | Resume after a cut connection | Sim | PASS | relay cut at 60 MB; `.staging` held 59 MB; no partial file visible in `Received`; retry `skipped=59920781`, completed 1616 ms, SHA equal |
| 12 | 3,000 small files in one offer | Sim | PASS | inbox 30 → 3030 files, 3000 of 3000 SHA OK, 2.63 s |
| 13 | Hostile file names from a custom sender (17 cases: `../evil.txt`, `/etc/evil3.txt`, `..`, `.`, `.staging`, `.idx`, `sub/../../x`, backslashes, NUL, `CON`, trailing space, 200+ byte Georgian and ASCII names, ...) | Sim | PASS | `hostile.log`: all 17 `completed`. 14 of the 17 payloads checked by SHA (`MATCH payload0.bin -> evil.txt` ...); `.` became `file`, `.staging`/`.idx` became `staging`/`idx`. Not SHA-checked: `..` and the two 200+ byte names (they completed, I did not locate their landed files). Nothing written outside `Documents/Received`; the check was a search of the app container for `evil*`, because an unbounded `find /` timed out |
| 14 | Unicode names kept, name clashes numbered (`a:b` vs `a_b`, `..evil.txt`, `😀 résumé.pdf`, `ფოტო.jpg`) | Sim | PASS | inbox listing: `a_b (1)`, `😀 résumé (1).pdf`, `ფოტო.jpg` kept intact; `shots/k-multi.png` |
| 15 | Text offer prompt | Sim | PARTIAL | `shots/c1-text-offer.png` shows the prompt; the `-dev_autoaccept` path works. Copy / Open buttons NOT tapped (no tap tool) |
| 16 | Contact offer lands in the address book | Sim | PASS | `shots/c2-contact-offer.png`; with auto-accept `QA Testcard` appears in `AddressBook.sqlitedb` (`ABPerson` row 7); a second send shows "QA Testcard is already in your contacts" (`shots/o-contact-2.png`) |
| 17 | Decline | Sim | PARTIAL | `c-decline-cli.log` ends `EVENT declined`, so the sender sees the decline. The Decline button itself was not tapped |
| 18 | Live camera offer, trust grant, viewer | Sim | PASS | prompt `shots/m-camera-offer.png`; with auto-accept the sender gets `EVENT trust camera`, 3 shots appear in the live viewer (`shots/m-camera-live.png`) |
| 19 | Switch phones: receive a photo batch | Sim | PASS | with Photos permission granted through `simctl privacy`: "Photos 3 / 3" (`shots/n-switch3.png`). See observation O3 for the denied-permission screen |
| 20 | "Send to anyone" QR share: page, manifest, `f/<i>`, `all.zip`, `v/<i>` preview | Sim | PASS | page 200 `text/html`; manifest lists 3 files; every `f/<i>` and zip entry `cmp` identical (including a 412 MB file); `v/` serves only the image (others 404) |
| 21 | QR share refuses a forged Host header | Sim | **FAIL** | see F1 |
| 22 | Wireless Drive: rw, ro and PIN modes, WebDAV verbs | Sim | PASS | `OPTIONS` gives `DAV: 1,2`; `PROPFIND` depth 0 and 1 give 207; ro mode: PUT, MKCOL, DELETE, MOVE, COPY and POST upload all 403, GET 200; pin mode logs `auth=pin` and gates the API; forged Host/Origin refused by the vault |
| 23 | Vault MOVE/COPY with a foreign-host `Destination` is refused | Sim | **FAIL** | see F2 |
| 24 | Pair with the Kotlin desktop and share the clipboard both ways | Interop + Sim | PASS | `probe.log`: both screens show code 088078, "paired with qa-ios: sharing on"; Mac to phone status `SENT`; phone to Mac text `ტექსტი ✓ from the phone 📱` arrived (status `RECEIVED`). The phone text came from the `-dev_paste_text` hook, not the real Paste button (row 41) |
| 25 | ANNOUNCE puts a device on the radar and liveness removes it | Sim | PASS | `shots/c-announce.png` shows it; `shots/c-announce-gone.png` after the Mac listener stopped |
| 26 | SHAKE | Sim | PARTIAL | the phone answers (`SHOOK qa-ios` from `crossdrop-cli shake`); the radar/sheet effect on iOS was not checked |
| 27 | Arabic (RTL) radar, settings, inbox, welcome | Sim | PASS | `shots/g-ar-*.png`: layout mirrored, nothing clipped |
| 28 | Georgian radar, settings, inbox | Sim | PARTIAL | `shots/g-ka-*.png`: see F4 (cosmetic) |
| 29 | Time left on the transfer ring | Sim | PARTIAL | only via `-dev_fake_session sending\|receiving` (`shots/h-fake-*.png`); the real transfers finished too fast to catch the label |
| 30 | Inbox with about 3,000 files | Sim | PASS | `shots/j-inbox-big-*.png`, tab badge shows "99+" |
| 31 | Failure message: device unreachable | Sim | PASS | `shots/l-fail-unreachable.png` "Couldn't reach ..." |
| 32 | Failure message: connection lost mid-transfer | Sim | PASS | `shots/l-fail-lost2.png`: "Lost the connection to Mac-L ... what already arrived is kept" at 6% (256 KB of 4.0 MB), through a multi-connection relay |
| 33 | LAN client cannot block real senders (receive slots) | Sim | **FAIL** | see F3 |
| 34 | Every visible string goes through `tr()` | Code + Sim | PARTIAL | one literal, debug-build only (O1) |
| 35 | Mac Catalyst app run | - | NOT TESTED | built only (row 4) |
| 36 | Button taps: Accept / Decline / Dismiss / Copy / Open / Add to contacts / Watch | - | NOT TESTED | no tap tool; auto-accept and countdown paths only |
| 37 | Camera QR scan, `-dev_join`, NEHotspotConfiguration | - | NOT TESTED | simulator has no camera and cannot join networks |
| 38 | Switch phones as the sender (PhotoKit export) | - | NOT TESTED | needs a populated library and Contacts export; only the receive side ran |
| 39 | Background suspension, Local Network prompt, Wi-Fi switching, real iPhone | - | NOT TESTED | simulator only |
| 40 | Protocol-level hostile sender (an OFFER with a lying size or count) | - | NOT TESTED | my sender only varied names; `Limits` constants were read, not exercised |
| 41 | The system Paste button (clipboard card) | - | NOT TESTED | simulators cannot tap it; the `-dev_paste_text` hook stands in |
| 42 | Full-disk receive and the remaining failure kinds (disk full, version mismatch, damaged file) | - | NOT TESTED | no way to fill the simulator disk safely |
| 43 | iOS share extension (`CrossDropShare`) | - | NOT TESTED | not launched |
| 44 | Spanish, Hindi, Indonesian, Persian, Portuguese, Russian, Turkish screens | - | NOT TESTED | only Arabic and Georgian were looked at |

## 3. Failures in detail

### F1. QR share server accepts a forged Host header (row 21)

- **Repro:** `-dev_share YES` prints `http://<ip>:<port>/<token>/`. Then for each of `evil.example.com`, `evil.example.com:56585`, `localhost`, `127.0.0.1`, `10.253.184.120:1`, `[::1]:56585`, `10.253.184.120:56585.evil.com`: `curl -H "Host: <value>" http://<ip>:<port>/<token>/manifest.json`. An HTTP/1.0 request with no Host header also works.
- **Expected (brief):** a Host that is not the device's own address is refused (DNS-rebinding guard, as the Wireless Drive does).
- **Actual:** HTTP 200 for every value above.
- **Suspected cause:** `ios/CrossDropCore/Sources/CrossDropCore/Share/HttpShareServer.swift` has no Host or Origin check. The guard only exists in the Vault server, `Vault/VaultHttp.swift:163-200` (`guardBrowserOrigin`, `hostAllowed`).
- **Severity:** low. The 16-byte capability token in the path is still required, so a rebinding page cannot guess the URL. It is a gap against the stated expectation, not an exploit I could demonstrate.

### F2. Vault MOVE/COPY accepts a `Destination` on another host (row 23)

- **Repro:** with the drive on (`-dev_vault rw`), `curl -X MOVE -H "Destination: http://other.example/docs/" http://<ip>:8080/x/`.
- **Expected:** 502, as RFC 4918 requires for a destination on another server.
- **Actual:** 201 and the move happened inside the jail (I moved a folder back with a second MOVE, 201).
- **Suspected cause:** `Vault/VaultHttp.swift:138-145` takes only the path part of the header (helper near line 465, "take the path part") and ignores the host.
- **Severity:** low. The result stays inside the shared folder.

### F3. Eight half-open LAN connections block real senders (row 33)

- **Repro:** from the Mac, open 150 TCP connections to the phone's listener and send nothing; while they are open, run `crossdrop-cli send 127.0.0.1 <port> rand20.bin`.
- **Expected:** the real send still gets through.
- **Actual:** `EVENT failed connection closed by peer`. All 150 sockets were closed by the app within 25 s ("still open after 25 s: 0 of 150"); after that the same send completed (222 ms, delta `skipped=20897757`).
- **Suspected cause:** `TransferEngine.swift` `Limits.maxConcurrentReceives = 8` (about line 159, `ReceiveGate` just below) combined with `controlTimeout = 15` s (about line 223): any host on the LAN can hold all 8 slots for 15 s at a time and keep doing it. A shorter pre-HELLO timeout, or a per-address cap, would close the gap.
- **Severity:** low (LAN-only denial of service, no data exposure).

## 4. Observations, not counted as failures

- **O1. Debug-only strings.** `ios/CrossDrop/UI/Settings/SettingsScreen.swift:157` returns `"port :\(container.listenerPort) · new every launch"` without `tr()` (line 159 uses `tr("new every launch")`). Both this and the port in the radar status pill (`UI/Radar/RadarScreen.swift` `chipText`) sit inside `#if DEBUG`, so a release build does not show them.
- **O2. Truncation in a Debug build.** Because of O1, the radar pill reads "Wi-Fi · local only · :5..." (cut off) in every language. A release build was not run, so whether the shorter pill fits is unchecked. Still visible in Georgian: the "Send to anyone" subtitle is truncated and the "პარამეტრები" nav label touches the capsule edge (`shots/g-ka-radar.png`, `shots/g-ka-settings.png`). These last two are not debug-only.
- **O3. Switch phones with Photos refused.** When the Photos permission is not granted the screen still shows the green check and "Welcome to your new iPhone" with "Photos 0 / 3" and "Files 3 in inbox" (`shots/n-switch2.png`). The files are not lost, but nothing tells the person to allow Photos. The first run with an undetermined permission raised the system prompt behind the progress screen (`shots/n-switch.png`).
- **O4. Sizes.** Labels that say "MB" are MiB.
- **O5. Bookkeeping location.** iOS keeps `.idx` and `.staging` inside `Documents/Received`, which the Files app lists.
- **O6. No up-front free-space check** before accepting an offer.
- **O7. QR share has no Range support**, so interrupted downloads restart.
- **O8. Vault PIN throttle** also locks out the correct PIN while a lockout is active.
- **O9. `probe.log` shows `BUILD FAILED` (exit 143).** That is me ending the clipboard probe's Gradle test worker after both directions had been proven; it is not a test failure.

## 5. What could not be tested on a simulator, and why

- Real iPhone behaviour: Wi-Fi switching, iOS suspending the app (a background task buys about 30 s), the Local Network permission prompt flow (I passed the skip and notification flags), thermal and battery effects, real radio throughput. The 226 MB/s figure is loopback on the Mac.
- Camera-based features: QR scan for "Connect directly", AVFoundation scanner, and `NEHotspotConfiguration` joins (`-dev_join`). The simulator has no camera and cannot join Wi-Fi.
- Anything that needs a tap: system Paste button, Accept/Decline/Dismiss/Copy/Open/Add-to-contacts/Watch. I had no tap tool, so I used `-dev_autoaccept`, the auto-decline countdown and the `-dev_paste_text` hook instead.
- PhotoKit export (Switch phones as sender) and a real photo library with locations and Live Photos.
- The Mac Catalyst app (built, not run) including its clipboard watcher, Downloads entitlement and sandbox behaviour.
- The iOS share extension.
- A full disk, a version mismatch against an older build and a damaged-file failure.
- A protocol-level malicious sender (lying OFFER sizes or counts); only names were attacked.
- A Release build (Debug only, so the O1/O2 strings and `-O` behaviour of a Release configuration were not compared).
- Seven of nine languages (Spanish, Hindi, Indonesian, Persian, Portuguese, Russian, Turkish) were not looked at; only Arabic (RTL) and Georgian.
- Other machines on the LAN: everything ran on the Mac that hosts the simulator (simulator shares the Mac's network).

## 6. Cleanup

Done: app terminated; simulator `qa-ios` (82892345-C94C-4767-8813-20E9B0A37641) shut down and deleted (0 left in `simctl list`); no `crossdrop-cli`, relay, hostile-sender or probe processes of mine running; lock `$Q/locks/p47000` is not held (released when my probe script finished); the Gradle probe left no temp directories; worktree `$Q/ios` has no tracked changes. Scratch files remain only under `$Q/ios-work`.
