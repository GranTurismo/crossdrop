#!/usr/bin/env bash
# Builds CrossDrop's apt repository: plain static files, served by GitHub Pages (.github/workflows/apt-repo.yml)
# or by any web server.
#
#   GNUPGHOME=<dir holding the signing key> \
#     tools/release/build_apt_repo.sh <out-dir> <key fingerprint> <site url> <crossdrop_*.deb>...
#
# Layout (one suite "stable", one component "main", one architecture):
#
#   pool/main/c/crossdrop/crossdrop_<version>_amd64.deb
#   dists/stable/main/binary-amd64/{Packages,Packages.gz,Release}
#   dists/stable/{Release,InRelease,Release.gpg}            signed with the key
#   crossdrop-archive-keyring.gpg  (binary: what `signed-by=` wants)  and  crossdrop-archive-keyring.asc
#   index.html                                              the install instructions
#
# Every .deb handed in stays in the repository, so pass the versions that should stay installable. The script
# finishes by checking the shipped keyring against the shipped signature, the way apt will.
# Needs apt-ftparchive (apt-utils), gpg, gpgv, gzip and dpkg-deb: Linux only (run it in a container on a Mac).
set -euo pipefail

out="${1:?usage: build_apt_repo.sh <out-dir> <key fingerprint> <site url> <package.deb>...}"
fpr="${2:?missing the fingerprint of the signing key}"
url="${3:?missing the URL of the site, e.g. https://granturismo.github.io/crossdrop}"
shift 3
[ "$#" -gt 0 ] || { echo "::error::no .deb files given"; exit 1; }
url="${url%/}"
[ -n "${GNUPGHOME:-}" ] || { echo "::error::set GNUPGHOME to the directory that holds the signing key"; exit 1; }
for tool in apt-ftparchive gpg gpgv gzip dpkg-deb; do
  command -v "$tool" >/dev/null || { echo "::error::$tool is not installed (apt-get install apt-utils gnupg)"; exit 1; }
done
gpg --batch --list-secret-keys "$fpr" >/dev/null 2>&1 || { echo "::error::the key $fpr isn't in GNUPGHOME"; exit 1; }

rm -rf "$out"
pool="$out/pool/main/c/crossdrop"
suite="$out/dists/stable"
idx="$suite/main/binary-amd64"
mkdir -p "$pool" "$idx"

latest=""; latest_deb=""
for deb in "$@"; do
  pkg="$(dpkg-deb -f "$deb" Package)"; ver="$(dpkg-deb -f "$deb" Version)"; arch="$(dpkg-deb -f "$deb" Architecture)"
  [ "$pkg" = crossdrop ] || { echo "::error::$deb is package '$pkg', not crossdrop"; exit 1; }
  [ "$arch" = amd64 ] || { echo "::error::$deb is for '$arch'; the repository is amd64 only"; exit 1; }
  dest="$pool/${pkg}_${ver#*:}_${arch}.deb"
  [ ! -e "$dest" ] || { echo "::error::two packages are version $ver"; exit 1; }
  cp "$deb" "$dest"
  echo "pool: $(basename "$dest") ($(du -h "$dest" | cut -f1))"
  if [ -z "$latest" ] || dpkg --compare-versions "$ver" gt "$latest"; then latest="$ver"; latest_deb="$dest"; fi
done

# Packages lists Filename: relative to the repository root, so run from there.
(
  cd "$out"
  apt-ftparchive --arch amd64 packages pool > dists/stable/main/binary-amd64/Packages
)
gzip -9nk "$idx/Packages"
grep -q '^Filename: pool/main/c/crossdrop/' "$idx/Packages" || { echo "::error::Packages is empty or has no pool paths"; exit 1; }
cat > "$idx/Release" <<EOF
Archive: stable
Component: main
Origin: CrossDrop
Label: CrossDrop
Architecture: amd64
EOF

# The suite's Release: the hashes of the index files, then signed twice (InRelease = inline, Release.gpg = detached).
apt-ftparchive \
  -o APT::FTPArchive::Release::Origin=CrossDrop \
  -o APT::FTPArchive::Release::Label=CrossDrop \
  -o APT::FTPArchive::Release::Suite=stable \
  -o APT::FTPArchive::Release::Codename=stable \
  -o APT::FTPArchive::Release::Architectures=amd64 \
  -o APT::FTPArchive::Release::Components=main \
  -o "APT::FTPArchive::Release::Description=CrossDrop: private, ad-free local file sharing" \
  -o APT::FTPArchive::MD5=false -o APT::FTPArchive::SHA1=false \
  release "$suite" > "$suite/Release.tmp"
mv "$suite/Release.tmp" "$suite/Release"

sign=(gpg --batch --yes --pinentry-mode loopback --local-user "$fpr" --digest-algo SHA512)
"${sign[@]}" --clearsign --output "$suite/InRelease" "$suite/Release"
"${sign[@]}" --armor --detach-sign --output "$suite/Release.gpg" "$suite/Release"

gpg --batch --export "$fpr" > "$out/crossdrop-archive-keyring.gpg"
gpg --batch --armor --export "$fpr" > "$out/crossdrop-archive-keyring.asc"
[ -s "$out/crossdrop-archive-keyring.gpg" ] || { echo "::error::exporting the public key failed"; exit 1; }
gpgv --keyring "$out/crossdrop-archive-keyring.gpg" "$suite/Release.gpg" "$suite/Release" 2>&1 | sed 's/^/gpgv: /'
gpgv --keyring "$out/crossdrop-archive-keyring.gpg" "$suite/InRelease" 2>&1 | sed 's/^/gpgv: /'

# Which systems the newest package installs on: tools/release/deb_widen_deps.sh (from 0.14.2) lets the old library
# names satisfy it, which is what Ubuntu 22.04 / Debian 12 / Mint 21 have.
if dpkg-deb -f "$latest_deb" Depends | grep -q '| libasound2\b'; then
  systems="Ubuntu 22.04 or newer, Debian 12 or newer, Linux Mint 21 or newer"
else
  systems="Ubuntu 24.04 or newer, Debian 13 or newer, Linux Mint 22 or newer"
fi

pretty_fpr="$(echo "$fpr" | sed -E 's/(.{4})/\1 /g; s/ $//')"
cat > "$out/index.html" <<EOF
<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>CrossDrop for Linux: apt repository</title>
<style>
  :root { color-scheme: dark; }
  body { margin: 0; background: #06080C; color: #E9EEF2; font: 16px/1.55 system-ui, sans-serif; }
  main { max-width: 46rem; margin: 0 auto; padding: 3rem 1.25rem 4rem; }
  h1 { font-size: 1.7rem; margin: 0 0 .25rem; }
  h1 span { color: #5CF2C0; }
  p.lead { color: #9AA6B2; margin-top: 0; }
  pre { background: rgba(255,255,255,.06); border: 1px solid rgba(255,255,255,.1); border-radius: 12px; padding: 1rem 1.1rem; overflow-x: auto; font: 14px/1.5 ui-monospace, "JetBrains Mono", monospace; }
  code { font: 14px ui-monospace, "JetBrains Mono", monospace; }
  a { color: #5CF2C0; }
  small { color: #9AA6B2; }
</style>
</head>
<body>
<main>
  <h1>CrossDrop <span>for Linux</span></h1>
  <p class="lead">Private, ad-free file sharing over your own Wi-Fi. Latest version in this repository: <strong>$latest</strong>.</p>

  <h2>Install</h2>
  <p>$systems (64-bit Intel/AMD):</p>
  <pre>sudo install -d -m 0755 /etc/apt/keyrings
sudo curl -fsSL $url/crossdrop-archive-keyring.gpg -o /etc/apt/keyrings/crossdrop.gpg
echo "deb [arch=amd64 signed-by=/etc/apt/keyrings/crossdrop.gpg] $url stable main" | sudo tee /etc/apt/sources.list.d/crossdrop.list
sudo apt update
sudo apt install crossdrop</pre>
  <p>Updates arrive with the rest of your system's updates (<code>sudo apt update &amp;&amp; sudo apt upgrade</code>).
  To remove it: <code>sudo apt remove crossdrop</code> and delete <code>/etc/apt/sources.list.d/crossdrop.list</code>.</p>

  <h2>The signing key</h2>
  <p>Everything in this repository is signed. Key fingerprint:</p>
  <pre>$pretty_fpr</pre>
  <p>Download it as <a href="crossdrop-archive-keyring.asc">ASCII</a> or <a href="crossdrop-archive-keyring.gpg">binary</a>.</p>

  <p><small>Other ways to get CrossDrop (Fedora/openSUSE <code>.rpm</code>, a portable <code>.tar.gz</code>, Windows, macOS, Android):
  <a href="https://github.com/GranTurismo/crossdrop/releases/latest">GitHub releases</a>.</small></p>
</main>
</body>
</html>
EOF

echo "apt repository ready in $out (latest $latest, key $fpr)"
find "$out" -type f | sort | sed "s|^$out/||; s|^|  |"
