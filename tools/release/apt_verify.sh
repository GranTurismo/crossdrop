#!/usr/bin/env bash
# Runs INSIDE a clean Ubuntu/Debian container: sets CrossDrop's apt repository up exactly as the instructions on its
# home page say, then installs the package from it, as a user would.
#
#   docker run --rm --platform linux/amd64 -v "$PWD/tools/release:/tools:ro" ubuntu:24.04 \
#     /tools/apt_verify.sh https://granturismo.github.io/crossdrop [expected-version]
#
# It fails unless apt accepts the signature (the key comes from the site), the newest version it offers is the
# expected one (when given: GitHub Pages' CDN may serve the previous index for a few minutes after a deploy, so it
# retries for a while), and the installed package has its launcher. Used by .github/workflows/apt-repo.yml after
# every deploy, and by hand against a repository served from tools/release/build_apt_repo.sh's output.
set -euo pipefail

url="${1:?usage: apt_verify.sh <site url> [expected version]}"
url="${url%/}"
want="${2:-}"
export DEBIAN_FRONTEND=noninteractive

apt-get update -qq
apt-get install -y -qq ca-certificates curl >/dev/null
# Every desktop already has the freedesktop menu folders; a bare container does not, and the package's post-install
# (xdg-desktop-menu) refuses to run without them.
mkdir -p /usr/share/applications /usr/share/desktop-directories /etc/xdg/menus

install -d -m 0755 /etc/apt/keyrings
curl -fsSL "$url/crossdrop-archive-keyring.gpg" -o /etc/apt/keyrings/crossdrop.gpg
echo "deb [arch=amd64 signed-by=/etc/apt/keyrings/crossdrop.gpg] $url stable main" > /etc/apt/sources.list.d/crossdrop.list

got=""
for attempt in $(seq 1 20); do
  if apt-get update 2>&1 | tee /tmp/apt-update.log | grep -qE '^(E|W):'; then
    echo "apt update complained (attempt $attempt):"; grep -E '^(E|W):' /tmp/apt-update.log
  else
    got="$(apt-cache policy crossdrop | sed -n 's/^  Candidate: //p')"
    if [ -n "$got" ] && [ "$got" != "(none)" ] && { [ -z "$want" ] || [ "$got" = "$want" ]; }; then break; fi
    echo "candidate is '${got:-none}', waiting for ${want:-a version} (attempt $attempt)"
  fi
  got=""
  sleep 30
done
[ -n "$got" ] || { echo "::error::apt never offered crossdrop${want:+ $want} from $url"; cat /tmp/apt-update.log; apt-cache policy crossdrop; exit 1; }
apt-cache policy crossdrop

apt-get install -y crossdrop
have="$(dpkg-query -W -f='${Version}' crossdrop)"
[ "$have" = "$got" ] || { echo "::error::installed $have but apt offered $got"; exit 1; }
[ -x /opt/crossdrop/bin/CrossDrop ] || { echo "::error::the launcher isn't at /opt/crossdrop/bin/CrossDrop"; dpkg -L crossdrop | head -20; exit 1; }
echo "apt install from $url: ok (crossdrop $have)"
