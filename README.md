<p align="center">
  <img src="store-assets/crossdrop_icon.png" width="96" alt="CrossDrop icon">
</p>

<h1 align="center">CrossDrop</h1>

<p align="center">
  <b>Send photos and files between your phone and computer in seconds, over your own Wi‑Fi.</b><br>
  No cable, no cloud, no account, no ads. Free and open source.
</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=com.crossdrop">Google Play</a> ·
  <a href="https://apps.apple.com/app/crossdrop/id6824914660">App Store</a> ·
  <a href="https://apps.microsoft.com/detail/9PBRFPV9GD7P">Microsoft Store</a> ·
  <a href="https://github.com/GranTurismo/crossdrop/releases/latest">Mac, Windows &amp; Linux downloads</a>
</p>

<p align="center">
  <img src="docs/readme/demo.gif" width="300" alt="Four photos fly from an Android phone to a Mac and land in the CrossDrop app">
  <br><sub>The real apps on both screens; the desk around them is a 3D render.</sub>
</p>

## Get it

| Device | Where |
| --- | --- |
| Android 10 or later | [Google Play](https://play.google.com/store/apps/details?id=com.crossdrop) (or the `.apk` from [Releases](https://github.com/GranTurismo/crossdrop/releases/latest)) |
| iPhone and iPad (iOS 16 or later) | [App Store](https://apps.apple.com/app/crossdrop/id6824914660) |
| Mac | [Mac App Store](https://apps.apple.com/app/crossdrop/id6824914660), or the `.dmg` for Apple Silicon or Intel from [Releases](https://github.com/GranTurismo/crossdrop/releases/latest) (signed and notarized) |
| Windows 10 and 11 | [Microsoft Store](https://apps.microsoft.com/detail/9PBRFPV9GD7P), or the `.msi` / `.exe` from [Releases](https://github.com/GranTurismo/crossdrop/releases/latest) |
| Linux (x86‑64) | `.deb` (Ubuntu, Debian), `.rpm` (Fedora, openSUSE) or `.tar.gz` from [Releases](https://github.com/GranTurismo/crossdrop/releases/latest) |

Every version can send to every other one.

## How it works

1. Open CrossDrop on both devices, on the same Wi‑Fi. They find each other on the radar.
2. Tap the other device and pick photos, videos, files, a folder or some text.
3. The other side taps Accept. Both screens show the same 6‑digit code, so you can check you're sending to the right device.

<p align="center">
  <img src="docs/readme/phone.jpg" width="100%" alt="CrossDrop on Android: the radar, the send sheet, picking four photos, and Delivered">
</p>
<p align="center">
  <img src="docs/readme/desktop.jpg" width="70%" alt="CrossDrop on a Mac: the radar with a phone nearby and the send options">
</p>

## What it can do

- **Finishes by itself.** If the connection drops, the transfer carries on where it stopped. Send a file again and only the changed parts travel.
- **Back up your phone's photos to your computer**, then free up space on the phone (Android).
- **Send to a computer without the app.** Tap *Send to anyone*, then type the short address and 6‑digit code CrossDrop shows into any browser, and download. On a phone, scan the QR code instead.
- **Not on the same Wi‑Fi?** An Android phone can make a CrossDrop Wi‑Fi; other phones, iPhones and computers join it in one tap.
- **Your own devices, without asking.** Add your phone and computer in *My devices* and they accept each other's files straight away, and can share the clipboard: copy on one, paste on the other.
- **Turn a phone or computer into a drive.** Open its files from Finder, File Explorer or any web browser on the network, with an optional passcode.
- **And:** send whole folders, shake two phones to connect, move to a new phone with *Switch phones*, send installed apps between Android phones.
- **In your language:** English, Arabic, Georgian, Hindi, Indonesian, Persian, Portuguese (Brazil), Russian, Spanish and Turkish.

## Private by design

- Files go straight from one device to the other. They never pass through a server, and CrossDrop works without internet.
- Every transfer is end‑to‑end encrypted (X25519 key exchange, ChaCha20‑Poly1305).
- No account, no sign‑in, no analytics, no tracking, no ads.
- The code is all here, under the Apache 2.0 licence. See the [privacy policy](PRIVACY.md).

## Help out

- **Found a bug or missing a feature?** [Open an issue](https://github.com/GranTurismo/crossdrop/issues).
- **Speak one of the languages above?** The translations are machine‑made. Corrections to the files in [`l10n/`](l10n) are very welcome.
- **Like it?** A star here or a rating in your app store helps other people find it.

## For developers

CrossDrop is one wire protocol with three native apps around it:

| Path | What it is |
| --- | --- |
| `core/` | Pure Kotlin: the protocol, encryption, transfers, delta sync, QR share and Wireless Drive servers |
| `app/` | Android app (Jetpack Compose) |
| `desktop/` | macOS, Windows and Linux app (Compose Multiplatform), sharing the UI code with Android |
| `ios/` | iPhone, iPad and Mac App Store app (SwiftUI) with a Swift port of the core, tested against the Kotlin one |
| `l10n/` | Translations shared by all platforms |

```sh
./gradlew :core:test            # protocol, crypto and transfer tests
./gradlew :app:assembleDebug    # Android debug build
./gradlew :desktop:run          # run the desktop app
cd ios && xcodegen generate     # then build the CrossDrop scheme in Xcode
```

[AGENTS.md](AGENTS.md) has the full architecture notes, test hooks and platform details; [RELEASING.md](RELEASING.md) covers releases.

## License

CrossDrop is released under the [Apache License 2.0](LICENSE).
