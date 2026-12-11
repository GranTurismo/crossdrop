# F-Droid, IzzyOnDroid and Obtainium

The Android app builds two ways from the same code:

- **Play** (default): `./gradlew :app:bundleRelease`. Adds Google Play's in-app rating prompt through
  `app/play.gradle.kts` and `app/src/play/`.
- **FOSS**: `./gradlew :app:assembleRelease -Pcrossdrop.foss`, or any build where `app/play.gradle.kts` is missing.
  No proprietary code at all; `app/src/foss/` has a rating prompt that does nothing. This is the APK for GitHub
  releases, IzzyOnDroid and Obtainium. F-Droid builds the same thing from source with `com.crossdrop.yml`.

Anything Google-only added later goes in `app/play.gradle.kts` + `app/src/play/`, with a stand-in in `app/src/foss/`.

Store texts and graphics live in `fastlane/metadata/android/<language>/` (Play's listing upload reads the same
texts). `en-US/images/` holds the icon, feature graphic and phone screenshots; `en-US/changelogs/<versionCode>.txt`
holds each release's notes (500 characters at most).

## F-Droid

1. Tag a release that contains the FOSS switch (the first one: `v0.14.2`). Then fill in `com.crossdrop.yml`:
   `versionName`, `versionCode`, `commit` (the tag's full hash: `git rev-parse 'v0.14.2^{commit}'`),
   `CurrentVersion`, `CurrentVersionCode`, and delete the comment at the top.
2. Submit it. Both ways need a GitLab account:
   - **Merge request** (faster): fork https://gitlab.com/fdroid/fdroiddata, add the file as
     `metadata/com.crossdrop.yml`, run `fdroid lint com.crossdrop` and `fdroid rewritemeta com.crossdrop` there, and open
     a merge request with their "App inclusion" template. Their CI builds the app; a volunteer reviews it.
   - **Request for packaging**: open an issue at https://gitlab.com/fdroid/rfp/-/issues and wait for a volunteer to
     write the recipe.
3. After the merge, the app shows up with the next F-Droid index build, usually within a few days.

From then on, updates are automatic. F-Droid's checkupdates bot sees each new `v1.2.3` tag (`desktop-v*` tags don't
match), reads `versionCode`/`versionName` from `app/build.gradle.kts` at that tag, adds a build and F-Droid builds and
signs it, usually a few days after the tag. For that to work:

- `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` must already be in the tagged commit (copy
  `release/<version>/play.txt`).
- The tag must build after the recipe's `rm:` (it deletes `desktop`, `app/play.gradle.kts`, `app/src/play`). A change
  that needs a new `rm:` or build step is a new merge request to fdroiddata.

F-Droid signs with its own key, so its APK can't update a Play or GitHub install, or the other way round; people have
to uninstall first. Reproducible builds (F-Droid ships our signed APK) would fix that later.

## IzzyOnDroid (faster)

IzzyOnDroid takes the APK attached to each GitHub release and the texts and images from `fastlane/`, so it needs the
FOSS APK on the release, signed with our release key, not debuggable, and under 30 MB. Requests go to
https://codeberg.org/IzzyOnDroid/repodata/issues (needs a Codeberg account). After it's added, each new GitHub release
reaches it on its own, usually within a day.

## Obtainium

Nothing to do: people add `https://github.com/GranTurismo/crossdrop` and Obtainium installs the `.apk` from each
release.
