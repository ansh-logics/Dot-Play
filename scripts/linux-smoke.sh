#!/bin/sh
# Opens the Linux build on a virtual screen under several web-engine settings and keeps
# screenshots and the app's logs in ./smoke. For CI (Ubuntu); no sign-in. Playback can't be
# judged here: YouTube refuses data-centre addresses whatever the browser.
#   sh scripts/linux-smoke.sh path/to/dot-music.deb
set -u
DEB="${1:?usage: scripts/linux-smoke.sh <dot-music.deb>}"

mkdir -p smoke
sudo apt-get update -qq
sudo apt-get install -y -qq xvfb xdotool imagemagick pulseaudio dbus-x11 x11-utils mesa-utils openbox \
  gstreamer1.0-tools gstreamer1.0-plugins-good gstreamer1.0-plugins-bad gstreamer1.0-libav > /dev/null
# A bare path would be read as a package name: apt needs it absolute.
sudo apt-get install -y -qq "$(realpath "$DEB")" > /dev/null
command -v dot-music > /dev/null || { echo "the app did not install" > smoke/app.log; exit 1; }

export DISPLAY=:99
Xvfb :99 -screen 0 1280x800x24 > /dev/null 2>&1 &
sleep 2
eval "$(dbus-launch --sh-syntax)"
openbox > /dev/null 2>&1 &
pulseaudio --start --exit-idle-time=-1 || true
pactl load-module module-null-sink sink_name=smoke > /dev/null || true
pactl set-default-sink smoke || true
{ dpkg -s libwebkit2gtk-4.1-0 | grep Version; gst-inspect-1.0 --version | head -2; } > smoke/versions.txt 2>&1

shot() { import -window root "smoke/$1.png"; }
# A picture of an empty window is a few KB, one with the app in it near 1 MB. An empty one fails
# the test, and says what the app and its web engine were doing.
empty=0
check_filled() {
  size=$(($(wc -c < "smoke/$1.png") + 0))
  [ "$size" -ge 200000 ] && return
  empty=1
  echo "$1: the window is empty ($size bytes)" | tee -a smoke/versions.txt
  ps -eo pcpu,time,stat,comm | grep -i "webkit\|dot-music" >> smoke/versions.txt
}
click() { xdotool mousemove "$1" "$2" click 1; }

# Opens the app with the given settings for the web engine, waits for its window, and keeps a
# screenshot of the home page and of Settings (a glass panel that needs backdrop blur to read).
#   look <name> [VAR=value ...]
look() {
  name=$1
  shift
  env "$@" dot-music > "smoke/app-$name.log" 2>&1 &
  # The first start on a fresh machine can take a minute: wait for the window, then for the page.
  tries=0
  until xdotool search --onlyvisible --class dot-music > /dev/null 2>&1 || [ "$tries" -ge 60 ]; do
    tries=$((tries + 1))
    sleep 2
  done
  echo "$name: window after about $((tries * 2))s" >> smoke/versions.txt
  xdotool search --onlyvisible --class dot-music | head -1 | xargs -r -I{} xdotool windowsize {} 1280 800 windowmove {} 0 0 || true
  sleep 22
  shot "$name-1-home"
  check_filled "$name-1-home"
  click 107 447
  sleep 6
  shot "$name-2-settings"
  pkill dot-music || true
  sleep 4
}

look default
look forced-compositing WEBKIT_FORCE_COMPOSITING_MODE=1
look no-dmabuf WEBKIT_DISABLE_DMABUF_RENDERER=1
look no-compositing WEBKIT_DISABLE_COMPOSITING_MODE=1
glxinfo -B > smoke/graphics.txt 2>&1 || true
exit "$empty"
