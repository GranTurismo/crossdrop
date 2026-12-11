# Shipping the desktop apps (macOS DMG, Windows MSI/EXE, Linux deb/rpm/tar.gz)

Everything here is **opt-in**: with no credentials, `packageDmg` / `packageMsi` still produce the same
unsigned installers as before. Nothing is ever published automatically.

## macOS — Developer ID signing + notarization

Without this, Gatekeeper makes users right-click → Open on first launch, and Homebrew will not accept
the app. Signed + notarized, it opens with a double-click.

### One-time setup (needs your Apple Developer account)

1. **Certificate.** Xcode → Settings → Accounts → your team → *Manage Certificates* → **+** →
   **Developer ID Application** (normally only the Account Holder can create it). This is *not* the
   "Apple Development" / "Apple Distribution" certificate the iOS app uses.
   Check: `security find-identity -v -p codesigning` must list
   `Developer ID Application: <Name> (<TEAMID>)`.
2. **App-specific password** for notarization: appleid.apple.com → Sign-In and Security →
   App-Specific Passwords.
3. **Team ID** — the same value as `DEVELOPMENT_TEAM` in `ios/project.yml`.

### Build locally

```sh
export JAVA_HOME=<full JDK 21>            # e.g. ~/.gradle/jdks/eclipse_adoptium-21-*/jdk-*/Contents/Home
export MACOS_SIGN_IDENTITY="<Name> (<TEAMID>)"      # the part after "Developer ID Application: "
export MACOS_NOTARY_APPLE_ID="you@example.com"
read -s MACOS_NOTARY_PASSWORD; export MACOS_NOTARY_PASSWORD    # keeps it out of shell history
export MACOS_TEAM_ID="<TEAMID>"

./gradlew :desktop:packageDmg :desktop:notarizeDmg   # sign, submit to Apple, wait, staple
```

Verify the result:

```sh
DMG=desktop/build/compose/binaries/main/dmg/CrossDrop-*.dmg
xcrun stapler validate $DMG
hdiutil attach $DMG -nobrowse && spctl --assess --type execute -vv /Volumes/CrossDrop/CrossDrop.app
```

`spctl` must say `accepted` / `source=Notarized Developer ID`.

How it works: setting `MACOS_SIGN_IDENTITY` flips `signing.sign` on in `desktop/build.gradle.kts`;
jpackage then signs the launcher, the Java runtime and the native libraries inside the bundled JARs (JNA,
Skiko) with the hardened runtime. A JVM needs JIT / unsigned-memory / library-validation entitlements
to run under the hardened runtime — Compose's default entitlements already grant exactly those three,
so there is no custom entitlements file to maintain. (Verified: the ad-hoc, hardened-runtime build launches
and loads Skiko with them.)

**If Apple rejects the build**: `xcrun notarytool log <submission-id> --apple-id … --team-id … --password …`
names the offending file. Usual causes are a native library that ended up unsigned, or missing
hardened-runtime / timestamp on a binary inside a JAR.

### CI

`.github/workflows/desktop-macos.yml` (manual run, or push a `desktop-v*` tag) builds an Apple Silicon
and an Intel DMG — a JVM app bundles an arch-specific runtime, so one DMG cannot serve both. It signs and
notarizes when these repository secrets exist, and builds unsigned when they don't:

| Secret | What |
| --- | --- |
| `MACOS_CERTIFICATE` | the Developer ID Application cert **with its private key**, exported from Keychain Access as `.p12`, then `base64 -i cert.p12 \| pbcopy` |
| `MACOS_CERTIFICATE_PASSWORD` | the password you chose when exporting the `.p12` |
| `MACOS_SIGN_IDENTITY` | `<Name> (<TEAMID>)` |
| `MACOS_TEAM_ID` | the Team ID |
| `APPSTORE_KEY_ID` / `APPSTORE_ISSUER_ID` / `APPSTORE_KEY_P8` | App Store Connect API key (the `.p8` contents): CI notarizes with `notarytool --key` instead of an Apple ID password |

Never commit the `.p12`. macOS runner minutes bill at 10x on a private repository, which is why the
workflow does not run on pull requests.

## Windows — still unsigned

The MSI/EXE (`.github/workflows/desktop-windows.yml`) trigger SmartScreen until they are code-signed.
Signing needs a decision on a provider, and none is wired up yet. The realistic options: **Azure Artifact
Signing** (formerly Trusted Signing; cheap, but eligibility depends on country/organisation age),
**SignPath Foundation** (free, open-source projects only), or a CA-issued OV/EV certificate.
Whichever is chosen, signing is a post-build `signtool` step on the `.msi`/`.exe` in that workflow.

## Linux — apt repository, plus unsigned downloads

`.github/workflows/desktop-linux.yml` builds on an Ubuntu runner (jpackage only builds a package for the OS it runs
on): `CrossDrop-<version>-linux-x64.deb` and `.rpm` (installed to `/opt/crossdrop`, with an application-menu entry)
and a portable `.tar.gz` of the app image (its own Java runtime, so it runs on any x86-64 distribution). The job
runs `:core:test` and `:desktop:test` under Xvfb, then installs the `.deb` and starts the installed app: it must open
its window, answer on its transfer port and turn a second launch away. Locally, on any Linux box with a full JDK 21:

```sh
sudo apt install fakeroot dpkg-dev rpm          # jpackage's tools
./gradlew :desktop:packageDeb :desktop:packageRpm :desktop:createDistributable
```

jpackage gives the `.rpm` no dependencies (the `.deb` gets them computed), so `desktop/build.gradle.kts` rebuilds the
rpm after `packageRpm` from the app image with `--linux-package-deps` (the X11 / GL / font libraries, as soname
capabilities that Fedora and openSUSE both resolve). The workflow proves it on a clean Fedora container.

The files on the GitHub release aren't signed. Ubuntu/Debian users get a **signed apt repository** instead, which
also delivers updates: https://granturismo.github.io/crossdrop/ (GitHub Pages; the page shows the install commands and
the key's fingerprint). `.github/workflows/apt-repo.yml` rebuilds it from scratch out of the `.deb` files of the newest
two GitHub releases (each checked against that release's `SHA256SUMS.txt`) with `tools/release/build_apt_repo.sh`
(`apt-ftparchive` + `gpg`: suite `stable`, component `main`, `amd64` only), deploys it, and finally installs the package
from the live URL in a clean Ubuntu 24.04 container (`tools/release/apt_verify.sh`). `release.yml`'s `publish-apt` job
starts it after a release is published, on `main`, because the `github-pages` environment refuses to deploy from a tag;
a failure shows up as a red "APT repository" run and leaves the release alone. Run it by hand to republish.

- **One-time setup** (done once; both steps are repo admin tasks):
  1. Pages with the Actions source: `gh api -X POST repos/GranTurismo/crossdrop/pages -f build_type=workflow`
     (or Settings → Pages → Source: GitHub Actions).
  2. The signing key. Make it in a throw-away keyring and pipe it into the secret so it is never printed or kept:
     ```sh
     export GNUPGHOME="$(mktemp -d)"
     gpg --batch --passphrase '' --quick-generate-key "CrossDrop apt repository" ed25519 sign never
     gpg --armor --export-secret-keys | gh secret set APT_GPG_PRIVATE_KEY
     gpg --fingerprint            # note the fingerprint: it is also shown on the site's page
     rm -rf "$GNUPGHOME"
     ```
- **The key must not change.** Every user's machine trusts this one key (they downloaded it into
  `/etc/apt/keyrings/crossdrop.gpg`); after a new key every `apt update` fails with `NO_PUBKEY` until each user
  downloads the new keyring again. It has no expiry for the same reason. If the secret is ever lost there is no copy:
  make a new key, run the workflow, and tell users to re-run the `curl` line from the site.
- **Which systems:** the `.deb` is built on Ubuntu 24.04 and declares `libasound2t64` and `libpng16-16t64`, which only
  exist on **Ubuntu 24.04+, Debian 13+, Mint 22+**. On Ubuntu 22.04 / Debian 12 apt itself works but refuses the install
  (`Depends: libasound2t64 but it is not installable`). The app does start there when those two libraries are present
  under their old names (`libasound2`, `libpng16-16`; checked on 22.04 in a container), so widening support means
  rewriting those two `Depends` entries as alternatives after `packageDeb` (the way `packageRpmWithDeps` post-processes
  the rpm), then trying the result on 22.04 and Debian 12.
- **Size:** the site holds two `.deb` files (~65 MB each); GitHub Pages allows 1 GB per site and ~100 GB/month of
  traffic. If that ever pinches, host the pool elsewhere (the repository is plain static files) or lower `KEEP` in the workflow.
- Pages' CDN caches for ~10 minutes: someone running `apt update` in the minutes after a deploy can see
  `Hash Sum mismatch` once; the next `apt update` fixes it.

An rpm/dnf repository, Flathub or a Snap would cover the other distributions; none is set up. An arm64 build would be a
second runner (`ubuntu-24.04-arm`), an `-arm64` name in `release.yml`'s `package` job and a `binary-arm64` index.

## Version numbers

`APP_VERSION` in `Main.kt` is the single source: the macOS bundle version, the Windows
ProductVersion and the Linux package version are all derived from it (`0.x.y` → `1.x.y`). Bump it for every release — Windows Installer
refuses to upgrade to an equal version.

## Other channels (status)

- **Mac App Store / iOS App Store** — `ios/RELEASE.md` (the Catalyst build; independent of this DMG).
- **Google Play** — `./gradlew :app:bundleRelease` (signed with `key.properties`, git-ignored).
- **Homebrew cask, winget, F-Droid** — all need a *public* download URL or public source; not possible
  while the repository is private and releases are not published anywhere.
