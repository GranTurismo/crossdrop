#!/usr/bin/env bash
# Builds the CrossDrop Flatpak from a release tarball on disk, lints it as Flathub does, and writes a single-file bundle.
#
#   packaging/flatpak/build_bundle.sh <CrossDrop-<v>-linux-x64.tar.gz> <version> <output dir>
#
# Writes <output dir>/CrossDrop-<version>-linux-x64.flatpak and <output dir>/lint-*.json. Meant for the
# ghcr.io/flathub-infra/flatpak-github-actions:freedesktop-<runtime> container (run --privileged), which already has the
# runtime + SDK, flatpak-builder, flatpak-builder-lint and appstreamcli; .github/workflows/flatpak.yml runs it there.
# The manifest Flathub builds downloads the tarball from the GitHub release; this script builds a copy of it whose main
# source is the local file instead, so an unpublished build (the release workflow's own artifact) can be tested.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
app=dev.gtgroup.CrossDrop
tarball="$(realpath "${1:?usage: build_bundle.sh <tarball> <version> <output dir>}")"
version="${2:?version}"
mkdir -p "${3:?output dir}"; out="$(cd "$3" && pwd)"
# flatpak-builder's state and the OSTree repo want a native Linux file system (hard links, xattrs), not a bind mount.
work="${FLATPAK_WORK:-$(mktemp -d)}"
bundle="$out/CrossDrop-$version-linux-x64.flatpak"
total=7; n=0
step() { n=$((n + 1)); printf '\n[%s%s] %d/%d %s\n' "$(printf '%*s' "$n" '' | tr ' ' '#')" "$(printf '%*s' $((total - n)) '' | tr ' ' '-')" "$n" "$total" "$*"; }

# Errors that only Flathub's reviewers can waive (an exception in flathub-infra/flatpak-builder-lint). Anything else
# fails the build. None today; if automerge-flathubbot-prs comes back into flathub.json (README.md, step 6), add
# flathub-json-automerge-enabled here.
KNOWN_EXCEPTIONS=""
# Only when the screenshot can't be fetched at all (see below): the repo then has no mirrored screenshots.
UNMIRRORED="appstream-screenshots-not-mirrored-in-ostree appstream-external-screenshot-url"

lint() {   # lint <kind> <path> <report> [more allowed errors] — fail on errors that aren't known exceptions
  local kind="$1" target="$2" report="$3" allowed="$KNOWN_EXCEPTIONS ${4:-}" rc=0
  flatpak-builder-lint "$kind" "$target" >"$report" 2>&1 || rc=$?
  cat "$report"
  [ "$rc" = 0 ] && { echo "lint $kind: clean"; return 0; }
  local errors bad=""
  errors="$(python3 -I -c 'import json,sys
try: d = json.load(open(sys.argv[1]))
except Exception: print("lint-output-is-not-json"); sys.exit()
print("\n".join(d.get("errors", [])) or "lint-failed-without-errors")' "$report")"
  for e in $errors; do
    case " $allowed " in *" $e "*) echo "lint $kind: '$e' is expected here (see the comments in build_bundle.sh)";; *) bad="$bad $e";; esac
  done
  [ -z "$bad" ] || { echo "::error::flatpak-builder-lint $kind:$bad"; return 1; }
}

step "CI copy of the manifest with the local tarball as main source"
rm -rf "$work/src"; mkdir -p "$work/src"
cp -a "$here/$app.desktop" "$here/$app.metainfo.xml" "$here/icons" "$work/src/"
cp "$tarball" "$work/src/CrossDrop-linux-x64.tar.gz"
sum="$(sha256sum "$tarball" | cut -d' ' -f1)"
sed -E -e "s#^( *)url: https://github\.com/GranTurismo/crossdrop/releases/download/.*-linux-x64\.tar\.gz\$#\1path: CrossDrop-linux-x64.tar.gz#" \
       -e "s#^( *)sha256: [0-9a-f]{64}\$#\1sha256: $sum#" "$here/$app.yml" >"$work/src/$app.yml"
grep -q '^ *path: CrossDrop-linux-x64.tar.gz$' "$work/src/$app.yml" || { echo "::error::could not point the manifest at the local tarball"; exit 1; }
echo "tarball $tarball ($sum)"
# Flatpak takes the app's version from the newest <release>. On Flathub the update bot adds it; here, a release this
# folder doesn't list yet gets one in the build's copy, so the bundle doesn't call itself the previous version.
if ! grep -q "<release version=\"$version\"" "$work/src/$app.metainfo.xml"; then
  echo "::notice::$app.metainfo.xml has no <release> for $version yet; the bundle gets one dated today"
  sed -i "s#^\( *\)<releases>#&\n\1  <release version=\"$version\" date=\"$(date -u +%F)\"/>#" "$work/src/$app.metainfo.xml"
  grep -q "<release version=\"$version\"" "$work/src/$app.metainfo.xml" || { echo "::error::could not add the release"; exit 1; }
fi

step "Lint the manifest, the metainfo and the desktop entry (the files that go to Flathub)"
lint manifest "$here/$app.yml" "$out/lint-manifest.json"
# The metainfo's screenshot points at main, so it only exists once packaging/flatpak/ is merged. Until then, build
# with the same picture from the commit being built (GITHUB_SHA in CI) or FLATPAK_SCREENSHOT_URL, so screenshot
# mirroring (what Flathub's builder does) is still exercised. With neither, skip mirroring and say so.
shot="$(sed -n 's#.*<image>\(https://[^<]*\)</image>.*#\1#p' "$here/$app.metainfo.xml" | head -1)"
mirror=(--compose-url-policy=full --mirror-screenshots-url=https://dl.flathub.org/media)
unmirrored=""
if curl -sfIL -o /dev/null "$shot"; then
  echo "screenshot is published: $shot"
  lint appstream "$work/src/$app.metainfo.xml" "$out/lint-appstream.json"
else
  alt="${FLATPAK_SCREENSHOT_URL:-}"
  if [ -z "$alt" ] && [ -n "${GITHUB_SHA:-}" ]; then
    alt="https://raw.githubusercontent.com/${GITHUB_REPOSITORY:-GranTurismo/crossdrop}/$GITHUB_SHA/${shot#*/main/}"
  fi
  if [ -n "$alt" ] && curl -sfIL -o /dev/null "$alt"; then
    echo "::notice::$shot isn't published yet (it is once packaging/flatpak/ is on main); building with $alt"
    sed -i "s#<image>$shot</image>#<image>$alt</image>#" "$work/src/$app.metainfo.xml"
    lint appstream "$work/src/$app.metainfo.xml" "$out/lint-appstream.json"
  else
    echo "::warning::$shot can't be fetched: building without screenshot mirroring, appstream checked offline"
    appstreamcli validate --strict --no-net --explain "$work/src/$app.metainfo.xml"
    mirror=(); unmirrored="$UNMIRRORED"
  fi
fi
desktop-file-validate "$here/$app.desktop" && echo "desktop entry: valid"

step "flatpak-builder"
flatpak-builder --disable-rofiles-fuse --force-clean --default-branch=stable "${mirror[@]}" \
  --state-dir="$work/state" --repo="$work/repo" "$work/build" "$work/src/$app.yml"
# With mirroring, flatpak-builder commits the screenshots as their own ref (screenshots/<arch>), as Flathub publishes them.
ostree refs --repo="$work/repo"

step "What went into /app"
find "$work/build/files" -maxdepth 2 | sort | head -40
cat "$work/build/metadata"
du -sh "$work/build/files"

step "Lint the built repo"
lint repo "$work/repo" "$out/lint-repo.json" "$unmirrored"

step "Single-file bundle"
flatpak build-bundle --runtime-repo=https://dl.flathub.org/repo/flathub.flatpakrepo "$work/repo" "$bundle" "$app" stable
ls -lh "$bundle"

step "Done"
echo "bundle: $bundle"
