## Downloads

| Platform | Recommended | Direct download (below) |
| --- | --- | --- |
| Android 10+ | [Google Play](https://play.google.com/store/apps/details?id=com.crossdrop) | `CrossDrop-{{VERSION}}-android.apk` |
| Windows 10/11 (x64) | [Microsoft Store](https://apps.microsoft.com/detail/9PBRFPV9GD7P) | `CrossDrop-{{VERSION}}-windows-x64.msi` or `.exe` |
| iPhone and iPad (iOS 16+) | [App Store](https://apps.apple.com/app/crossdrop/id6824914660) | — |
| macOS, Apple Silicon | [Mac App Store](https://apps.apple.com/app/crossdrop/id6824914660) or Homebrew | `CrossDrop-{{VERSION}}-macos-apple-silicon.dmg` |
| macOS, Intel | [Mac App Store](https://apps.apple.com/app/crossdrop/id6824914660) or Homebrew | `CrossDrop-{{VERSION}}-macos-intel.dmg` |
| Linux x86-64 (Ubuntu, Debian, Mint, Fedora…) | [apt repository](https://granturismo.github.io/crossdrop/) | `CrossDrop-{{VERSION}}-linux-x64.deb`, `.rpm`, `.flatpak` or `.tar.gz` |

The store versions update automatically; the {{VERSION}} store updates are in review and roll out once approved.

### Install notes

- **Android APK:** the open-source build, without Google's in-app review library. If CrossDrop is already installed from Google Play, update it there — the APK is signed with a different key, so Android won't install it over the Play version.
- **Windows MSI/EXE:** per-user install, no admin prompt. The installers aren't code-signed yet, so SmartScreen may warn: choose **More info → Run anyway**. The Microsoft Store version has no warning. Allow CrossDrop on *private* networks when Windows Firewall asks.
- **macOS:** open the DMG and drag CrossDrop to Applications. Both builds are signed with a Developer ID and notarized by Apple, so it opens like any other app. Allow it on the Local Network prompt. With [Homebrew](https://brew.sh): `brew install --cask granturismo/tap/crossdrop`, and `brew upgrade` keeps it current.

- **Linux:** on Ubuntu 22.04+, Debian 12+ and Mint 21+ the easiest way is the [apt repository](https://granturismo.github.io/crossdrop/): add it once (the page has the commands) and `sudo apt install crossdrop` installs it and later updates it with the rest of your system. Or download the file: `sudo apt install ./CrossDrop-{{VERSION}}-linux-x64.deb`; on Fedora/openSUSE `sudo dnf install ./CrossDrop-{{VERSION}}-linux-x64.rpm`. Any distribution with Flatpak: `flatpak install --user ./CrossDrop-{{VERSION}}-linux-x64.flatpak` (it fetches its runtime from Flathub). The `.tar.gz` runs anywhere: unpack it and start `CrossDrop/bin/CrossDrop`. The downloadable files aren't signed (the apt repository is). If you run a firewall that blocks incoming connections, allow them on your home network so other devices can reach CrossDrop. Closing the window keeps CrossDrop running in the system tray; on GNOME that needs the AppIndicator extension (Ubuntu has it), otherwise closing the window quits.

Checksums are in `SHA256SUMS.txt`.
