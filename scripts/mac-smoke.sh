#!/bin/sh
# Opens a universal build twice, as Apple silicon and as Intel (through Rosetta), and keeps a
# screenshot of each and which kind of code ran, in ./smoke. For CI on an Apple-silicon Mac.
#   sh scripts/mac-smoke.sh path/to/dot-music.app
set -u
APP="${1:?usage: scripts/mac-smoke.sh <dot-music.app>}"
BIN="$APP/Contents/MacOS/dot-music"
mkdir -p smoke
lipo -archs "$BIN" > smoke/archs.txt 2>&1
# Rosetta, for the Intel half; already there on most machines.
/usr/bin/pgrep -q oahd || sudo softwareupdate --install-rosetta --agree-to-license > /dev/null 2>&1 || true

# A picture with an empty window is under 100 KB, one with the app in it over 500. An empty one
# fails the test, and says what the app and its web engine were doing.
empty=0
check_filled() {
  size=$(($(wc -c < "smoke/$1.png") + 0))
  [ "$size" -ge 250000 ] && return
  empty=1
  echo "$1: the window is empty ($size bytes)" | tee -a smoke/archs.txt
  ps -Ao pcpu,time,state,comm | grep -i "webkit\|dot-music" >> smoke/archs.txt
}

# Starts the app with the given launcher, waits for it, and keeps a screenshot and its kind.
#   look <name> <launcher...>
look() {
  name=$1
  shift
  "$@" "$BIN" > "smoke/app-$name.log" 2>&1 &
  sleep 45
  pid=$(pgrep -f "$BIN" | head -1)
  if [ -n "$pid" ]; then
    echo "$name: $(vmmap --summary "$pid" 2> /dev/null | grep 'Code Type' | head -1)" >> smoke/archs.txt
  else
    echo "$name: the app is not running" >> smoke/archs.txt
  fi
  screencapture -x "smoke/$name-home.png" || echo "$name: screencapture failed" >> smoke/archs.txt
  check_filled "$name-home"
  pkill -f "$BIN" || true
  sleep 4
}

look apple-silicon env
look intel arch -x86_64
exit "$empty"
