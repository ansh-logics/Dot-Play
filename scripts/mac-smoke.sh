#!/bin/sh
# Opens a built Mac app binary, waits for it to load, and keeps a screenshot, the app's log and
# which kind of code it ran (Apple silicon or Intel) in ./smoke. For CI; no sign-in.
#   sh scripts/mac-smoke.sh path/to/dot-music
set -u
APP="${1:?usage: scripts/mac-smoke.sh <dot-music binary>}"
mkdir -p smoke
{ sw_vers; uname -m; lipo -archs "$APP"; } > smoke/system.txt 2>&1

"$APP" > smoke/app.log 2>&1 &
pid=$!
sleep 45
if kill -0 "$pid" 2> /dev/null; then
  echo "still running after 45s" >> smoke/system.txt
  # The screen may need a permission the runner doesn't give; the log still says what happened.
  screencapture -x smoke/home.png 2>> smoke/system.txt || echo "no screenshot" >> smoke/system.txt
  kill "$pid" 2> /dev/null
else
  echo "the app exited within 45s" >> smoke/system.txt
  exit 1
fi
