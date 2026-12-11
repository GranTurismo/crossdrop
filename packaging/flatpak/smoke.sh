#!/usr/bin/env bash
# Installs a CrossDrop Flatpak bundle into a throw-away user installation and starts it under a virtual display.
#
#   packaging/flatpak/smoke.sh CrossDrop-<v>-linux-x64.flatpak
#
# It must: install (the runtime comes from the system installation or Flathub), start inside the sandbox, keep running,
# listen on its transfer port, put its state in the app's sandboxed data folder and received files in ~/Downloads/CrossDrop,
# and turn a second launch away while the first keeps running (single instance). Needs flatpak, Xvfb and dbus-run-session
# (all in the flatpak-github-actions container). Set SMOKE_SECONDS to change how long it must stay up (default 20).
set -euo pipefail

bundle="$(realpath "${1:?usage: smoke.sh <bundle.flatpak>}")"
app=dev.gtgroup.CrossDrop
alive_for="${SMOKE_SECONDS:-20}"
work="$(mktemp -d)"
export HOME="$work/home" XDG_RUNTIME_DIR="$work/run"
mkdir -p "$HOME" && mkdir -m 700 "$XDG_RUNTIME_DIR"
log="$work/app.log"
bar() { printf '[%s%s] %s' "$(printf '%*s' "$1" '' | tr ' ' '#')" "$(printf '%*s' $((10 - $1)) '' | tr ' ' '-')" "$2"; echo; }

bar 1 "install $bundle into a throw-away user installation"
flatpak remote-add --user --if-not-exists flathub https://dl.flathub.org/repo/flathub.flatpakrepo
flatpak install --user -y --noninteractive "$bundle"
flatpak info --user "$app"

bar 2 "start Xvfb and the app"
Xvfb :77 -screen 0 1280x800x24 -nolisten tcp >/dev/null 2>&1 &
xvfb=$!
export DISPLAY=:77
sleep 2
# The session bus is what a desktop provides (flatpak run talks to it, the app's "Show in Files" uses it).
dbus-run-session -- flatpak run --user --env=JAVA_TOOL_OPTIONS=-Dcrossdrop.debug=1 "$app" >"$log" 2>&1 &
runner=$!
cleanup() { flatpak kill "$app" >/dev/null 2>&1 || true; kill "$runner" "$xvfb" 2>/dev/null || true; }
trap cleanup EXIT

ok=false
for i in $(seq 1 120); do
  if ! kill -0 "$runner" 2>/dev/null; then echo "::error::the app exited early"; cat "$log"; exit 1; fi
  if grep -q "listening on :" "$log"; then ok=true; break; fi
  [ $((i % 5)) = 0 ] && bar $((i / 12)) "waiting for the transfer listener ($i/120 s)"
  sleep 1
done
$ok || { echo "::error::no 'listening on' line after 120 s"; cat "$log"; exit 1; }
port="$(grep -o 'listening on :[0-9]*' "$log" | head -1 | grep -o '[0-9]*$')"
bar 5 "listening on :$port; keeping it up for ${alive_for} s"
for i in $(seq 1 "$alive_for"); do
  kill -0 "$runner" 2>/dev/null || { echo "::error::the app died after starting"; cat "$log"; exit 1; }
  sleep 1
done
(exec 3<>"/dev/tcp/127.0.0.1/$port") || { echo "::error::nothing is listening on $port"; cat "$log"; exit 1; }
flatpak ps --columns=application,pid | grep -q "$app" || { echo "::error::flatpak ps doesn't list $app"; exit 1; }

bar 7 "folders"
# Inside the sandbox XDG_DATA_HOME is ~/.var/app/<id>/data, so the app's state stays there; Downloads is the real one.
state="$HOME/.var/app/$app/data/CrossDrop"
[ -d "$state" ] || { echo "::error::no state folder at $state"; find "$HOME" -maxdepth 5 -type d | head -40; exit 1; }
[ -d "$HOME/Downloads/CrossDrop" ] || { echo "::error::no inbox at ~/Downloads/CrossDrop"; find "$HOME" -maxdepth 4 -type d | head -40; exit 1; }
echo "state: $state; inbox: ~/Downloads/CrossDrop"

bar 8 "a second launch must hand over to the first and exit"
timeout 60 dbus-run-session -- flatpak run --user "$app" >"$log.2" 2>&1 || { echo "::error::a second launch did not exit"; cat "$log.2"; exit 1; }
kill -0 "$runner" 2>/dev/null || { echo "::error::the first copy died when a second was started"; cat "$log"; exit 1; }

bar 10 "smoke test passed"
grep -E '^W/|Exception' "$log" || true
