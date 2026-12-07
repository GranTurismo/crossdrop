#!/usr/bin/env bash
# Archive the App Store app without a development certificate.
#
#   tools/release/appstore_archive.sh ios|mac <path/to/CrossDrop.xcarchive> [extra xcodebuild arguments]
#
# Xcode's automatic signing wants an "Apple Development" certificate just to archive. A CI machine starts without one, so it
# made a new one every run until the account reached Apple's limit ("Choose a certificate to revoke", 2026-12-07). That
# signature is thrown away anyway: `xcodebuild -exportArchive` signs again with Apple's cloud-managed distribution certificate.
# So this archives unsigned, then signs ad hoc only to carry the entitlements: the export takes them from the archived app.
set -euo pipefail

kind="${1:?usage: $0 ios|mac <archive> [xcodebuild arguments]}"; archive="${2:?archive path}"; shift 2
cd "$(dirname "$0")/../.."
team="$(sed -n 's/.*DEVELOPMENT_TEAM: \(.*\)/\1/p' ios/project.yml)"
[ -n "$team" ] || { echo "no DEVELOPMENT_TEAM in ios/project.yml" >&2; exit 1; }
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT

case "$kind" in
  ios) dest='generic/platform=iOS';                         plist=Info.plist;          idkey=application-identifier
       app_ent=ios/CrossDrop/CrossDrop.entitlements;        share_ent='';              opts=() ;;
  mac) dest='generic/platform=macOS,variant=Mac Catalyst';  plist=Contents/Info.plist; idkey=com.apple.application-identifier
       app_ent=ios/CrossDrop/CrossDrop-Mac.entitlements;    share_ent=ios/CrossDropShare/CrossDropShare-Mac.entitlements; opts=(--options runtime) ;;
  *) echo "ios or mac, not $kind" >&2; exit 2 ;;
esac

xcodebuild -project ios/CrossDrop.xcodeproj -scheme CrossDrop -configuration Release \
  -destination "$dest" -archivePath "$archive" CODE_SIGNING_ALLOWED=NO "$@" archive

app="$archive/Products/Applications/CrossDrop.app"
sign() {  # sign <bundle> <entitlements file, or empty>
  local bundle="$1" ent="$tmp/$(basename "$1").plist" id
  id="$(plutil -extract CFBundleIdentifier raw "$bundle/$plist")"
  if [ -n "$2" ]; then plutil -convert xml1 -o "$ent" "$2"; else plutil -create xml1 "$ent"; fi
  # PlistBuddy, because plutil reads the dots in these names as a path.
  /usr/libexec/PlistBuddy -c "Add :$idkey string $team.$id" -c "Add :com.apple.developer.team-identifier string $team" "$ent"
  codesign --force --sign - --generate-entitlement-der ${opts[@]+"${opts[@]}"} --entitlements "$ent" "$bundle"
  echo "ad hoc: $id"; codesign -d --entitlements - --xml "$bundle" 2>/dev/null | plutil -convert xml1 -o - - | sed -n 's/.*<key>\(.*\)<\/key>.*/    \1/p'
}
# Anything nested has to be signed before what contains it. (Today there are no frameworks: CrossDropCore is static.)
while IFS= read -r f; do codesign --force --sign - "$f"; done < <(find "$app" \( -name '*.framework' -o -name '*.dylib' \) -prune)
while IFS= read -r x; do sign "$x" "$share_ent"; done < <(find "$app" -name '*.appex' -prune)
sign "$app" "$app_ent"
codesign --verify --deep --strict "$app"
