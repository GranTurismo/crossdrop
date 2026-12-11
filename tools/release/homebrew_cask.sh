#!/usr/bin/env bash
# Prints CrossDrop's Homebrew cask for one release, from that release's SHA256SUMS.txt:
#
#   tools/release/homebrew_cask.sh 0.14.1 SHA256SUMS.txt > Casks/crossdrop.rb
#
# release.yml runs it after publishing a release and pushes the result to the tap
# (github.com/GranTurismo/homebrew-tap), so `brew upgrade` sees every new version:
#
#   brew install --cask granturismo/tap/crossdrop
#
# Both DMGs are signed with a Developer ID and notarized (release.yml), which Homebrew requires of casks.
set -euo pipefail

version="${1:?usage: homebrew_cask.sh <version> <SHA256SUMS.txt>}"
sums="${2:?missing the path of SHA256SUMS.txt}"

sha_of() {
  local name="CrossDrop-$version-macos-$1.dmg" sha
  sha="$(awk -v n="$name" '$2 == n || $2 == "*" n { print $1 }' "$sums")"
  [[ "$sha" =~ ^[0-9a-f]{64}$ ]] || { echo "::error::no SHA-256 for $name in $sums" >&2; exit 1; }
  echo "$sha"
}
arm="$(sha_of apple-silicon)"
intel="$(sha_of intel)"

cat <<EOF
cask "crossdrop" do
  arch arm: "apple-silicon", intel: "intel"

  version "$version"
  sha256 arm:   "$arm",
         intel: "$intel"

  url "https://github.com/GranTurismo/crossdrop/releases/download/v#{version}/CrossDrop-#{version}-macos-#{arch}.dmg",
      verified: "github.com/GranTurismo/crossdrop/"
  name "CrossDrop"
  desc "Send files between phones and computers over your own Wi-Fi"
  homepage "https://crossdrop.gtgroup.dev/"

  livecheck do
    url :url
    strategy :github_latest
  end

  depends_on macos: :monterey

  app "CrossDrop.app"

  uninstall quit: "com.crossdrop.desktop"

  # Received files stay where they are (~/Downloads/CrossDrop): they belong to the person, not the app.
  zap trash: [
    "~/Library/Application Support/CrossDrop",
    "~/Library/Saved Application State/com.crossdrop.desktop.savedState",
  ]
end
EOF
