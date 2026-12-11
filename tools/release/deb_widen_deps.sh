#!/usr/bin/env bash
# Lets the CrossDrop .deb install on Ubuntu 22.04, Debian 12 and Linux Mint 21 as well as on newer systems.
#
#   tools/release/deb_widen_deps.sh path/to/crossdrop_<version>_amd64.deb      (rewrites the file in place)
#
# jpackage builds the .deb on Ubuntu 24.04 and writes the library package names it finds there. Two of them were
# renamed for the 64-bit time_t transition (libasound2 -> libasound2t64, libpng16-16 -> libpng16-16t64), so apt on
# Ubuntu 22.04 / Debian 12 / Mint 21 refuses the package although the app runs there with the old-named libraries.
# This turns each renamed dependency into "new name | old name"; nothing else in the package changes.
# Needs dpkg-deb (Debian/Ubuntu); run it right after :desktop:packageDeb (desktop-linux.yml does).
set -euo pipefail

deb="$(realpath "${1:?usage: deb_widen_deps.sh <package.deb>}")"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

dpkg-deb -R "$deb" "$work/pkg"
control="$work/pkg/DEBIAN/control"
before="$(sed -n 's/^Depends: //p' "$control")"
[ -n "$before" ] || { echo "::error::$deb has no Depends line"; exit 1; }

# Each entry is matched whole (between ", " separators), so an already widened list is left as it is.
after="$(printf '%s\n' "$before" | tr ',' '\n' | sed 's/^ *//; s/ *$//' | while IFS= read -r dep; do
  case "$dep" in
    libasound2t64)  echo "libasound2t64 | libasound2" ;;
    libpng16-16t64) echo "libpng16-16t64 | libpng16-16" ;;
    *)              echo "$dep" ;;
  esac
done | paste -sd, - | sed 's/,/, /g')"

if [ "$after" = "$before" ]; then
  echo "Depends unchanged: $before"
  exit 0
fi
sed -i "s/^Depends: .*/Depends: $after/" "$control"
dpkg-deb --root-owner-group -Zxz --build "$work/pkg" "$work/out.deb" >/dev/null
mv "$work/out.deb" "$deb"
echo "Depends: $(dpkg-deb -f "$deb" Depends)"
