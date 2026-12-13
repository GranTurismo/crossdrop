# Releasing CrossDrop

One tag releases everywhere the pipeline is connected. No browser needed.

```sh
tools/release/release.sh v0.6.0      # checks, tags, pushes, then waits for the result
# or just: git tag v0.6.0 && git push origin v0.6.0
```

`.github/workflows/release.yml` builds and publishes:

| What | Where | Status |
| --- | --- | --- |
| Android bundle + APK | The bundle goes to **Google Play** (production, 100%, sent for review). The APK on the GitHub release is the FOSS build (`-Pcrossdrop.foss`: no Google in-app review library) | live |
| Android on F-Droid | F-Droid builds every `v*` tag itself from `packaging/fdroid/com.crossdrop.yml` (once accepted into fdroiddata); changelog = `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` | prepared, not submitted (`packaging/fdroid/README.md`) |
| Windows MSI, EXE | GitHub release | live |
| Windows via winget | `publish-winget` opens the winget-pkgs pull request with Komac (needs `WINGET_TOKEN`) | first version prepared, not submitted (`packaging/winget/README.md`) |
| Windows MSIX | **Microsoft Store** (submitted for certification, publishes when it passes) | live |
| macOS DMGs (Apple Silicon, Intel) | GitHub release, signed with your Developer ID and **notarized** by Apple | live |
| macOS via Homebrew | `publish-homebrew` pushes `Casks/crossdrop.rb` to github.com/GranTurismo/homebrew-tap (`brew install --cask granturismo/tap/crossdrop`) | live from 0.14.1 |
| Linux `.deb`, `.rpm`, `.tar.gz` (x86-64) | GitHub release (built by `desktop-linux.yml`); the `.deb` also goes into the signed **apt repository** on GitHub Pages (`apt-repo.yml`, started by `publish-apt` once the release exists) | live from 0.8.0 (apt: see `desktop/RELEASE.md`) |
| Linux Flatpak | `flatpak.yml` builds `CrossDrop-<v>-linux-x64.flatpak` from the `.tar.gz` and attaches it to the release; Flathub (once accepted) updates itself from GitHub releases | prepared, not submitted (`packaging/flatpak/README.md`) |
| iPhone / iPad / Mac App Store builds | **App Store Connect**: uploaded and sent to **App Review**; each releases by itself after Apple approves it | live |

Each store still runs its own review, so they don't go live at the same moment.

## Before you tag

1. Bump the versions: `versionCode` and `versionName` in `app/build.gradle.kts`, `APP_VERSION` in
   `desktop/src/main/kotlin/com/crossdrop/Main.kt` (the Windows package version follows it), and
   `MARKETING_VERSION` / `CURRENT_PROJECT_VERSION` in `ios/project.yml`. Play refuses a `versionCode` it has seen.
2. Write the notes in `release/<version>/`:
   - `whats-new.md`: the GitHub release text (the shared download/install notes come from `release/footer.md`),
   - `play.txt`: Google Play "What's new", at most 500 characters,
   - `msstore.txt`: Microsoft Store "What's new", at most 1500 characters,
   - `appstore.txt`: App Store "What's New" (English, at most 4000 characters; every existing App Store language gets this text),
   - `title.txt` (optional): a subtitle for the GitHub release title.

   And copy `play.txt` to `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`: F-Droid and IzzyOnDroid take
   each version's notes from there (`tools/release/release.sh` refuses to tag without it; see `packaging/fdroid/README.md`).
3. Commit and push to `main`, then tag.

The first job of the workflow stops the release if the tag doesn't match the app version, if Android and
desktop versions differ, or if a notes file is missing.

## Dry run

A full dry run on 2026-11-17 passed every job (Android, Windows, both macOS builds, Play credentials check) and
produced the five downloads plus `SHA256SUMS.txt`.

Actions → Release → Run workflow. It builds everything, checks the signing key and the Play
credentials (it creates and discards a Play edit), and publishes nothing.

If one job fails (a flaky test, a runner that never started), fix the cause or use **Re-run failed jobs**.
The GitHub step is safe to repeat: it replaces files on an existing release.

## Secrets (repo Settings → Secrets and variables → Actions)

| Secret | What it is |
| --- | --- |
| `ANDROID_KEYSTORE_B64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` | The Play **upload** key (`upload-keystore.jks`). The build refuses any other key (checked against its public fingerprint in `release.yml`). |
| `PLAY_SERVICE_ACCOUNT_JSON` | Key of the service account `crossdrop-release@api-4914878283957576311-185590.iam.gserviceaccount.com` (Google Cloud project "Google Play Android Developer"). |
| `AZURE_AD_TENANT_ID`, `AZURE_AD_APPLICATION_CLIENT_ID`, `AZURE_AD_APPLICATION_SECRET`, `SELLER_ID` | Microsoft Store (Partner Center) API access, see below. **The client secret expires 2028-10-17.** |
| `APPSTORE_KEY_ID`, `APPSTORE_ISSUER_ID`, `APPSTORE_KEY_P8` | App Store Connect API key `crossdrop-ci` (Admin role): cloud signing and upload of the App Store builds, and Apple's notary service for the Mac downloads. See Apple below. |
| `HOMEBREW_TAP_DEPLOY_KEY` | Private half of an ed25519 deploy key with write access to GranTurismo/homebrew-tap only (fingerprint `SHA256:7/IJKSgOVUcliGwgMhD/HbC3xIhkDC5iQuGPL4Wg2Y4`). To replace it: make a new key, add the public half as a write deploy key on the tap, set the secret, delete the old deploy key. |
| `WINGET_TOKEN` | Optional. A classic GitHub token with `public_repo` for Komac (`publish-winget`); without it that job is skipped with a notice. |
| `APT_GPG_PRIVATE_KEY` | The private half of the apt repository's signing key (armored export, no passphrase). How it is made, and why it must never change: `desktop/RELEASE.md` → Linux. |
| `MACOS_CERTIFICATE`, `MACOS_CERTIFICATE_PASSWORD`, `MACOS_SIGN_IDENTITY`, `MACOS_TEAM_ID` | The "Developer ID Application: Gogita Kupatadze (C58ABB3474)" certificate (one `.p12` with only that identity, random password) used to sign the Mac downloads. **Expires 2027-12-07.** |

Secrets can't be read back from GitHub, and the Google key was deliberately not kept anywhere else. If one is
lost, create a new one and replace it. Another repository gets its own new key for the same service account
(Google Cloud → IAM & Admin → Service accounts → crossdrop-release → Keys → Add key), not a copy of this one.

### Google Play

The service account was invited under Play Console → Users and permissions → **Account permissions**, so it
covers every app in the developer account, including apps added later. Its permissions: view app
information, view app quality, release to production, release to testing tracks (Play also switches on
"manage policy declarations" and "manage deep links" with these). No admin, financial or store-listing
rights. To use it for another app, run the script with that package name:

```sh
PLAY_SERVICE_ACCOUNT_FILE=key.json tools/release/play_upload.sh --check com.granturismo.gcamator
PLAY_SERVICE_ACCOUNT_FILE=key.json tools/release/play_upload.sh --upload <package> app.aab notes.txt
```

`tools/release/play_upload.sh` talks to the Android Publisher API with `curl`, `openssl` and `jq` only, no
third-party action. To revoke access: remove the user in Play Console, or delete the key in Google Cloud
(IAM & Admin → Service accounts → crossdrop-release → Keys).

New Play policy forms (for example the photo-permission declaration) and the Data safety form still have to
be filled in once on the website. After that, routine updates don't.

### Microsoft Store

The Store's API needs a Microsoft Entra tenant linked to the Partner Center account. Set up on 2026-11-17:

- Tenant **GT** (`kupatadze.onmicrosoft.com`), created through Partner Center's "Create Microsoft Entra ID" (that
  wizard asks for a billing account and a payment method; the card is only for identity verification). Its admin
  is `GogitaKupatadze@kupatadze.onmicrosoft.com`, protected by Microsoft Authenticator. This is a separate account
  from the Outlook login: Partner Center's *User management* page needs the admin (Account settings → User
  management → "Sign in with Microsoft Entra ID"), and the Outlook account can't sign in to the tenant.
- The tenant is associated with the Partner Center account (Account settings → Tenants).
- App registration **`crossdrop-release`** (client ID `c71e80b6-fc00-4a92-b7d7-b805fadad446`) with a client secret, added in
  Partner Center → User management → Microsoft Entra applications with the **Developer** role (upload packages
  and submit; no financial info, no account settings). Microsoft's docs say "Manager", but Developer was proven
  enough (below), so it's the smaller key. If the API ever answers 401/403, widen the role to Manager there.
- Secrets `AZURE_AD_TENANT_ID`, `AZURE_AD_APPLICATION_CLIENT_ID`, `AZURE_AD_APPLICATION_SECRET`, `SELLER_ID`
  (32006500) are set in GitHub.

The release's Store job runs `msstore publish --noCommit` (upload as a draft), sets "What's new" from
`release/<version>/msstore.txt`, then `msstore submission publish`. The package must have a higher version than
the live one (the version bump before tagging takes care of that).

**Check it any time:** Actions → *Microsoft Store check* → Run workflow. It logs in and reads the product (read-only).
Give it `msix_run_id` (a build run whose `CrossDrop-windows` artifact has an `.msix` with a higher version) to also
upload that package as a draft, set the notes and delete the draft; that passed on 2026-11-17.

**Renewing the client secret** (before 2028-10-17; the check workflow starts failing when it expires): sign in to
https://entra.microsoft.com as the tenant admin → App registrations → crossdrop-release → Certificates & secrets
→ New client secret, then `gh secret set AZURE_AD_APPLICATION_SECRET` with the new value (pipe it from the
clipboard: `pbpaste | gh secret set AZURE_AD_APPLICATION_SECRET`, so it is never printed).

### Apple

Set up 2026-11-17, nothing in the repository holds a certificate or a provisioning profile:

- **App Store Connect API key** `crossdrop-ci` (Key ID `GRJCH6W9NX`, role **Admin**, which Apple's cloud signing needs;
  the issuer ID is in the secret `APPSTORE_ISSUER_ID`). The `.p8` file was downloaded once, loaded into the secret
  `APPSTORE_KEY_P8` and then deleted from the Mac. To rotate or revoke: App Store Connect → Users and Access →
  Integrations → Team Keys.
- **The `apple` job** (macOS runner, newest stable Xcode, at least 26) archives the iPhone/iPad app and the Mac
  (Catalyst) app and signs them through Apple's cloud signing with that key. On a tag it uploads both to App Store
  Connect. A dry run signs and exports only.
- **The `appstore_review` job** (`tools/release/appstore_submit.py`, Apple's API with the same key) then waits for Apple to
  process the builds, attaches each to the App Store version (renaming an editable older version or creating one),
  sets "What's New" from `release/<version>/appstore.txt` and submits iPhone/iPad and the Mac app to **App Review**, set to
  release automatically after approval. A version already in review or live is left alone, so re-running is safe.
  If Apple wants something only you can give (a screenshot size, the review contact details, a form), that job fails
  *without* failing the release: the builds stay uploaded, `release.sh` says "NOT submitted", you fix it in App Store
  Connect and run **Actions -> App Store submit** (version, build, notes folder, "submit" on; with it off the workflow only
  reads and prints the state). Apple's own review then takes about a day.
- **The App Store page itself** (name, subtitle, description, keywords, promotional text, screenshots) lives in
  `store-assets/appstore/<locale>/` and is written by **Actions -> App Store listing** (`tools/release/appstore_listing.py`;
  `set` without "apply" prints what would change). Apple only takes the name, subtitle, description, keywords and
  screenshots on a version that is still editable, so run `prepare` first: it makes a draft of the next iPhone/iPad
  version, `set` fills it, and the next release's `appstore_review` job renames that draft to the release's version and
  submits it, page changes included. The promotional text changes at any time, on the live page. The name and subtitle
  are shared with the Mac page. Only English (en-US) exists on the App Store page so far; the other folders are skipped
  until their language is added in App Store Connect.
- **It skips itself** (with a notice) when `ios/project.yml` still has the same `CURRENT_PROJECT_VERSION` as the previous
  release, because App Store Connect refuses a build number it has seen. To ship an Apple update, bump
  `MARKETING_VERSION` and `CURRENT_PROJECT_VERSION` there before tagging (last uploaded and submitted: 1.4.0, build 5).
- **The Mac downloads** are signed with the Developer ID certificate and notarized with the same API key (no Apple
  ID password anywhere); macOS opens them with a double-click. The certificate expires **2027-12-07**: renew it at
  developer.apple.com → Certificates (type "Developer ID Application"), export the new identity and replace the four
  `MACOS_*` secrets.
- Proven on 2026-11-17: a dry run built and cloud-signed both Apple apps on a clean GitHub runner, notarized and
  stapled both DMGs, and App Store Connect's upload service accepted the key (it rejected only the already-used
  build number 3 when I validated that build). The real upload happens on the first release with a bumped build.

## Play statistics

`tools/release/play_stats.sh <out-dir>` gathers CrossDrop's Google Play statistics with the same service account
(`PLAY_SERVICE_ACCOUNT_JSON`), read-only: the monthly bulk reports (installs, uninstalls and active devices by day, country,
app version, Android version and device; ratings; crashes; store-listing visitors and conversion; reviews), Android vitals
(crash and ANR rates) and the last week's written reviews. The key lives only in GitHub, so the script starts
**Actions -> Play statistics** (`.github/workflows/play-stats.yml`, which runs `tools/release/play_stats_fetch.sh`).
This repository is public, so the workflow encrypts its result to a one-off certificate the script made; only this
machine can open it, and the script deletes the artifact once it has it. Write the output somewhere outside the
repository. Options: a second argument for other packages (space-separated), a third for months (default 3),
`PLAY_REPORTS_BUCKET` when the workflow can't guess Play's reports bucket (Play Console -> Download reports -> Copy
Cloud Storage URI). Vitals need the "Google Play Developer Reporting API" enabled in the service account's Cloud project.

## Play store listing

The listing texts live in `fastlane/metadata/android/<language>/` (`title.txt` ≤ 30 characters, `short_description.txt`
≤ 80, `full_description.txt` ≤ 4000; Play's language codes, e.g. `es-419`, `pt-BR`, `ka-GE`). The same folder is what
F-Droid and IzzyOnDroid read (fastlane layout): `en-US/images/` (icon, feature graphic, phone screenshots) and
`en-US/changelogs/<versionCode>.txt` are theirs; Play's upload only sends the three texts. After editing them, run
**Actions -> Play store listing**: by default a dry run (Google validates every text, nothing changes); tick "publish" to
send them to Google's review. Languages already on Play are updated in place, so the promo video and the graphics stay;
the translations reuse the en-US screenshots. Locally: `PLAY_DRY_RUN=1 tools/release/play_upload.sh --listings
com.crossdrop fastlane/metadata/android` with a key file in `PLAY_SERVICE_ACCOUNT_FILE`. The texts in other languages are
machine translations: have a native reader look at them when you can.
