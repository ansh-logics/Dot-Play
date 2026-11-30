#!/usr/bin/env bash
# Split a song into 4 stems (vocals, drums, bass, other) with Demucs, for the spatial toy's Stems mode.
#
#   ./stems.sh "/path/to/song.flac"
#
# Output: docs/spatial-toy/stems/<song name>/{vocals,drums,bass,other}.flac
# Then in the toy: "Load stems…" and pick all four files (or drop them on the page).
#
# Needs the Demucs environment at ~/Developer/demucs-env (see README.md in this folder).
set -euo pipefail

if [[ $# -lt 1 || ! -f "$1" ]]; then
  echo "usage: $0 /path/to/song.(flac|wav|mp3|m4a)" >&2
  exit 1
fi

ENV="${DEMUCS_ENV:-$HOME/Developer/demucs-env}"
HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="$HERE/stems"
MODEL="${DEMUCS_MODEL:-htdemucs_ft}"   # htdemucs_ft = best quality (slower); htdemucs = ~4x faster
DEVICE="${DEMUCS_DEVICE:-cpu}"        # set DEMUCS_DEVICE=mps to try the Apple GPU

if [[ ! -x "$ENV/bin/demucs" ]]; then
  echo "Demucs not found in $ENV. Install it first (see README.md)." >&2
  exit 1
fi

echo "Separating with $MODEL (first run downloads the model, ~300 MB)…"
"$ENV/bin/demucs" -n "$MODEL" -d "$DEVICE" --flac -o "$OUT" --filename "{track}/{stem}.{ext}" "$1"

# Demucs writes stems/<model>/<track>/…; flatten to stems/<track>/…
TRACK="$(basename "${1%.*}")"
mkdir -p "$OUT/$TRACK"
mv -f "$OUT/$MODEL/$TRACK/"* "$OUT/$TRACK/"
rm -rf "$OUT/$MODEL"

echo
echo "Stems ready in: $OUT/$TRACK"
ls -1 "$OUT/$TRACK"
