#!/bin/sh
# Opens a universal build as Apple silicon and as Intel (through Rosetta), waits for its page, and
# keeps a screenshot of each and which kind of code ran, in ./smoke. A window that stays empty
# fails the test. For CI on an Apple-silicon Mac.
#   sh scripts/mac-smoke.sh path/to/dot-music.app
set -u
APP="${1:?usage: scripts/mac-smoke.sh <dot-music.app>}"
BIN="$APP/Contents/MacOS/dot-music"
WAIT_MAX=180
mkdir -p smoke
lipo -archs "$BIN" > smoke/archs.txt 2>&1
# Rosetta, for the Intel half; already there on most machines.
/usr/bin/pgrep -q oahd || sudo softwareupdate --install-rosetta --agree-to-license > /dev/null 2>&1 || true
failed=0

say() { echo "$*" | tee -a smoke/archs.txt; }

# Takes the screenshot. A picture with an empty window is under 100 KB, one with the app in it
# over 500.
filled() { screencapture -x "$1" && [ $(($(wc -c < "$1") + 0)) -ge 250000 ]; }

# What an app with an empty window is doing: how busy it and its web engine are, whether its own
# server answers, and where its main thread is.
why_empty() {
  ps -Ao pid,pcpu,time,state,comm | grep -i "webkit\|dot-music" | grep -v grep
  for port in $(lsof -nP -a -p "$1" -iTCP -sTCP:LISTEN 2> /dev/null | sed -n 's/.*:\([0-9]*\) (LISTEN)/\1/p' | sort -u); do
    echo "port $port: $(curl -s -m 5 -o /dev/null -w '%{http_code}, %{size_download} bytes in %{time_total} s' "http://localhost:$port/")"
  done
  sample "$1" 2 -mayDie 2> /dev/null | sed -n '/com.apple.main-thread/,/^$/p' | head -60
}

# Starts the app with the given launcher and waits for its page: the first start of the Intel code
# is slow, as Rosetta translates it.
#   look <name> <launcher...>
look() {
  name=$1
  shift
  "$@" "$BIN" > "smoke/app-$name.log" 2>&1 &
  waited=0
  until filled "smoke/$name-home.png" || [ "$waited" -ge "$WAIT_MAX" ]; do
    sleep 5
    waited=$((waited + 5))
  done
  pid=$(pgrep -f "$BIN" | head -1)
  if [ -z "$pid" ]; then
    failed=1
    say "$name: the app is not running"
  elif [ "$waited" -ge "$WAIT_MAX" ]; then
    failed=1
    say "$name: the window is still empty after $waited s"
    why_empty "$pid" 2>&1 | tee -a smoke/archs.txt
  else
    say "$name: the page was there after about $waited s"
    sleep 5
    screencapture -x "smoke/$name-home.png"
    say "$name: $(vmmap --summary "$pid" 2> /dev/null | grep 'Code Type' | head -1)"
  fi
  pkill -f "$BIN" || true
  sleep 4
}

look apple-silicon env
look intel arch -x86_64
look intel-second-start arch -x86_64
exit "$failed"
