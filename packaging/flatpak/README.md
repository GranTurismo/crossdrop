# CrossDrop on Flathub

The Flatpak of the CrossDrop desktop app for Linux, app ID **`dev.gtgroup.CrossDrop`**, command `crossdrop`, x86_64 only.

| File | What it is | Goes to Flathub |
|---|---|---|
| `dev.gtgroup.CrossDrop.yml` | flatpak-builder manifest | yes |
| `dev.gtgroup.CrossDrop.desktop` | menu entry (`Network;FileTransfer;`, `StartupWMClass=com-crossdrop-MainKt`) | yes |
| `dev.gtgroup.CrossDrop.metainfo.xml` | AppStream: store listing, releases, screenshot, branding | yes |
| `icons/{128,256,512}.png` | hicolor icons, rendered by `render_icons.py` from `tools/icons/render_icons.py` (same art as the desktop window icon) | yes |
| `flathub.json` | `only-arches: x86_64` (no automerge yet: step 6) | yes |
| `screenshots/radar.png` | the listing's screenshot; the metainfo links it on `main` (raw.githubusercontent.com) | no, linked |
| `build_bundle.sh`, `smoke.sh` | build + lint + bundle, then install + start; used by `.github/workflows/flatpak.yml` | no |
| `render_icons.py` | re-renders `icons/` (needs numpy + pillow) | no |

## How it is built

The manifest repackages the official Linux build instead of compiling: the GitHub release asset
`CrossDrop-<version>-linux-x64.tar.gz` is the jpackage app image (`CrossDrop/bin/CrossDrop` launcher, a bundled Java 21
runtime, Skia's native library) that `desktop-linux.yml` builds from the tagged Apache-2.0 source, the same bits as the
`.deb` and `.rpm`. It is unpacked to `/app/crossdrop`, `/app/bin/crossdrop` execs the launcher, and the desktop entry,
metainfo and icons are installed under `/app/share`. Nothing is compiled, so the build takes seconds; the binaries are
left exactly as built (`no-debuginfo`). Runtime: `org.freedesktop.Platform` 26.08 (X11, GL, fontconfig; the app needs
nothing else from it).

Updates are automatic. The archive source carries `x-checker-data`: Flathub's External Data Checker reads
`https://api.github.com/repos/GranTurismo/crossdrop/releases/latest` every couple of hours, takes the version from
`tag_name` (minus the `v`) and the asset `CrossDrop-<version>-linux-x64.tar.gz`, and opens a pull request on
`flathub/dev.gtgroup.CrossDrop` with the new URL and sha256. Because it is `is-main-source`, it also adds the
`<release>` to the metainfo there. Flathub's CI test-builds that PR; a maintainer merges it (one click, or by itself once automerge is allowed: step 6), and the
update reaches users a few hours later. So **a GitHub release with the Linux tarball is all a Flatpak update needs.**
(The bot only sees the release marked *latest*, and only if it has that asset.)

`.github/workflows/flatpak.yml` builds the same manifest from a tarball on disk (the release run's own artifact, or a
published release when run by hand), lints it as Flathub does, installs the bundle and starts the app. It publishes
nothing: the `.flatpak` bundle is a run artifact (`CrossDrop-flatpak`), which the release can attach for people who
want to install it without Flathub (`flatpak install --user CrossDrop-<version>-linux-x64.flatpak`).

## Submitting to Flathub (once)

1. **Merge this folder to `main` first.** The metainfo's screenshot is
   `https://raw.githubusercontent.com/GranTurismo/crossdrop/main/packaging/flatpak/screenshots/radar.png`; Flathub's
   build downloads it (to mirror it on dl.flathub.org) and fails if it isn't there. Check it opens in a browser.
2. **Fork https://github.com/flathub/flathub** (the GitHub account that will maintain the app; it must have two-factor
   authentication on, Flathub requires it for the app repository). Clone the fork's `new-pr` branch and branch off it:
   ```sh
   git clone --branch=new-pr git@github.com:<you>/flathub.git && cd flathub
   git checkout -b add-crossdrop
   ```
3. **Copy the files** that go to Flathub (table above) into the root of that checkout, keeping `icons/`:
   ```sh
   cp <crossdrop>/packaging/flatpak/{dev.gtgroup.CrossDrop.yml,dev.gtgroup.CrossDrop.desktop,dev.gtgroup.CrossDrop.metainfo.xml,flathub.json} .
   cp -r <crossdrop>/packaging/flatpak/icons .
   git add . && git commit -m "Add dev.gtgroup.CrossDrop" && git push origin add-crossdrop
   ```
   Make sure the manifest's archive `url`/`sha256` are those of the latest release (the release's `SHA256SUMS.txt`).
4. **Open the pull request against `flathub/flathub`, base branch `new-pr`** (not `master`), titled
   **`Add dev.gtgroup.CrossDrop`**, and fill in the checklist of the PR template. Paste the "Permissions" section below
   into the description, plus one line on the build: "repackages upstream's own release build (made by upstream CI from
   the tagged source); a from-source build is possible, see below".
5. **Review.** A reviewer comments; `bot, build` in a comment starts a test build (it runs the same linter as our CI).
   Expect questions about `--filesystem=home` and the prebuilt binary. Answer in the PR and push fixes to the same branch.
6. **Automerge later.** The submission leaves `"automerge-flathubbot-prs": true` out of `flathub.json`: the linter reports
   it as `flathub-json-automerge-enabled`, an error Flathub waives "only if the volume of updates is not excessive and/or
   the application is verified". Once the app is published and the domain verified (step 8), open a linter exception
   request at https://github.com/flathub-infra/flatpak-builder-lint, then add the key in `flathub/dev.gtgroup.CrossDrop`
   (and to `KNOWN_EXCEPTIONS` in `build_bundle.sh`). Until then, merge the bot's update PRs by hand (one click each).
7. **After acceptance** Flathub creates **`flathub/dev.gtgroup.CrossDrop`** and invites you as a maintainer. That repo is
   now the source of truth for the manifest: permission or runtime changes are pull requests there (Flathub builds every
   PR as a test build you can install). The app appears on https://flathub.org/apps/dev.gtgroup.CrossDrop a few hours
   after the first build.
8. **Verify the domain** (the blue check mark, and the usual condition for automerge). Log in at https://flathub.org with
   the maintainer's GitHub account, open the Developer portal, pick the app and choose website verification for
   `gtgroup.dev`. Flathub shows a token; serve it as plain text at
   **`https://gtgroup.dev/.well-known/org.flathub.VerifiedApps.txt`** (one token per line, so more apps can be added
   later), then press Verify. It must be `gtgroup.dev` itself, not `crossdrop.gtgroup.dev`.

When the app is live: keep this folder in step with the Flathub repo (copy changes back), keep the 26.08 runtime until
Flathub marks it end-of-life (about two years), then bump `runtime-version` here, in the Flathub repo and the container
tag in `flatpak.yml` together.

## Permissions

For Flathub's reviewers; every one is what the app does today with the same code as the `.deb`/`.rpm`.

- `--share=network`: the whole app is local networking. It finds devices with mDNS (UDP 5353) and sends and receives
  over TCP, serves "Send to anyone" (an HTTP page for a phone's browser) and the Wireless Drive (HTTP + WebDAV).
  Nothing goes to the internet.
- `--socket=x11` + `--share=ipc`: the UI is Compose for Desktop on AWT/Skia, which only draws through X11 (Wayland
  sessions run it through XWayland). IPC is for X11 shared memory. There is no Wayland backend to prefer, so no
  `fallback-x11`.
- `--device=dri`: OpenGL for Skia's renderer (it falls back to software rendering without it, much slower).
- `--filesystem=home`: the app's core is sending any file or folder the person picks and **sharing any folder they pick
  as a drive on their network** (browsable and, if they allow it, writable by other devices). Its pickers are zenity's
  GTK 3 file dialog (in the runtime) or a Swing `JFileChooser`; neither goes through the FileChooser portal, so they show
  the sandbox's own view of the disk, and a shared drive must keep reading and writing the folder long after it was
  picked. Received files go to `~/Downloads/CrossDrop` (or a folder the person picks), phone backups to
  `~/Pictures/CrossDrop Backup`. Without home access the pickers would show an empty sandbox. (Removable drives under
  `/media`, `/run/media` or `/mnt` are *not* reachable with `home`. Adding `--filesystem=/run/media` and
  `--filesystem=/media` would let people send from, and share, USB drives; not done yet.)
- `--talk-name=org.freedesktop.FileManager1`: "Show in Files" on a received file calls the file manager's
  `org.freedesktop.FileManager1.ShowItems` over the session bus (with `dbus-send`), which opens the folder with the file
  selected. When no file manager answers, it opens the folder instead (`xdg-open`, through the OpenURI portal).

The app keeps its own state (settings, pairings, history, resume pool) in `$XDG_DATA_HOME/CrossDrop`, which inside
the sandbox is `~/.var/app/dev.gtgroup.CrossDrop/data/CrossDrop`, not the host's `~/.local/share/CrossDrop`. So the
Flatpak and a `.deb` install on the same machine don't share settings or pairings. Flatpak shows the host's
`~/.config/user-dirs.dirs` inside the sandbox, so a translated or moved Downloads folder is still found (tested:
`XDG_DOWNLOAD_DIR="$HOME/Téléchargements"` put the inbox in `~/Téléchargements/CrossDrop`).

### What the app's Linux helpers find inside the sandbox

The desktop app shells out on Linux (`desktop/.../platform/LinuxDesktop.kt`, `WifiJoiner.kt`). Looked up inside the
installed Flatpak (runtime 26.08):

- `xdg-open` (open a received file, a folder, a link): present; it is flatpak-xdg-utils' version, which hands the file or
  URL to the host through the OpenURI portal. The portal may ask which app to use.
- `dbus-send` (FileManager1 `ShowItems`): present; allowed by the talk-name above.
- `zenity` (native pickers): **present** (GTK 3), so the app uses it, not its Swing fallback. `kdialog` is absent (fine,
  zenity is tried next on KDE too). If zenity ever fails (any exit code other than 0 = picked, 1 = cancelled), the app
  falls back to the Swing chooser by itself.
- `systemd-inhibit` (keep the computer awake during a transfer): absent, so a long transfer doesn't stop the computer
  from sleeping. A future fix in the app: ask `org.freedesktop.portal.Inhibit` over D-Bus (allowed without permissions).
- `nmcli` ("Join a CrossDrop Wi-Fi" on Linux): absent, and NetworkManager's system bus isn't allowed, so joining a phone's
  CrossDrop Wi-Fi from the Flatpak fails with the app's "tool missing" message. Joining that network by hand in the
  system's Wi-Fi menu still works, and the radar finds the phone there.
- Tray and notifications: AWT's `SystemTray` (XEmbed over X11) and its own balloon windows, no D-Bus needed; same as
  the native package (no tray on GNOME without the AppIndicator extension, then closing the window quits).
- Shared clipboard: the X11 clipboard through AWT, same as native.

## Building from source instead (if reviewers ask)

Flathub prefers source builds. Doing it means building only `:desktop` (with its `:core` dependency) inside the
flatpak-builder sandbox, which has no network:

- JDK 21 from `org.freedesktop.Sdk.Extension.openjdk21`; ship its runtime in `/app/jre` (`/usr/lib/sdk/openjdk21/install.sh`).
- Every Gradle dependency as a `file` source with sha256: the Kotlin and Compose compiler plugins, Compose
  Multiplatform + Skiko (with the `skiko-awt-runtime-linux-x64` native jar), JmDNS, BouncyCastle, JNA, kotlinx…
  Generate the list with flatpak-builder-tools' Gradle generator and point Gradle at the local Maven repository it makes.
  Expect several hundred entries, regenerated whenever dependencies change (so the update bot alone no longer suffices).
- Build with `./gradlew --offline --configure-on-demand :desktop:createDistributable` (configure-on-demand keeps the
  Android module and SDK out of it; `syncSharedUi` only copies sources from `app/`), or skip jpackage and run
  `java -cp` from a wrapper against the Flatpak's JRE.

That is a few days of work and real upkeep; the repackaged build ships the same bytes our CI already tests.

## Testing it yourself

On any x86_64 Linux with Docker (this is what CI runs):

```sh
gh release download v0.14.1 --repo GranTurismo/crossdrop --pattern 'CrossDrop-0.14.1-linux-x64.tar.gz' --dir /tmp/cd
docker run --rm --privileged -v "$PWD:/src" -v /tmp/cd:/dl -w /src \
  ghcr.io/flathub-infra/flatpak-github-actions:freedesktop-26.08 bash -c \
  'packaging/flatpak/build_bundle.sh /dl/CrossDrop-0.14.1-linux-x64.tar.gz 0.14.1 /tmp/out &&
   packaging/flatpak/smoke.sh /tmp/out/CrossDrop-0.14.1-linux-x64.flatpak'
```

Until `packaging/flatpak/` is on `main`, set `-e FLATPAK_SCREENSHOT_URL=<any reachable PNG URL>` so the screenshot
mirroring step has something to fetch (in CI the commit's own copy is used). On an Apple Silicon Mac the amd64 container
runs under Rosetta, where bubblewrap can't install seccomp filters (`prctl(PR_SET_SECCOMP)` gives EINVAL) and glycin's
image loaders can't start under their memory limit: icon validation, zenity and `flatpak run` fail there for that reason
only. Under Xvfb, Skia logs "Cannot create Linux GL context" and draws in software, inside the sandbox or not.

The screenshot was taken from the release build under Xvfb in a container, with a throw-away home and three more
CrossDrop instances on the same Docker network named "Pixel 9 Pro", "iPhone 16" and "MacBook Air", window resized to
1280×720. Retake it the same way when the radar screen changes, and keep it free of real names and addresses.
