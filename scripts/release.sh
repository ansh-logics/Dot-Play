#!/bin/sh
# Builds dot(.)music and publishes a GitHub release that installed apps update to automatically.
#
#   scripts/release.sh <notes.md>
#   DRY_RUN=1 scripts/release.sh <notes.md>   # build and write latest.json, publish nothing
#
# Bump "version" in src-tauri/tauri.conf.json and src-tauri/Cargo.toml first and commit it.
# Needs the updater signing key at ~/.tauri/dot-music.key (or TAURI_SIGNING_PRIVATE_KEY) and an
# authenticated `gh`. Uploads the .dmg (first installs), the signed .app.tar.gz (updates) and
# latest.json, which the app checks at releases/latest/download/latest.json.
#
# The app is universal: one bundle that runs natively on Apple silicon and on Intel Macs. Both
# Rust targets are needed: rustup target add aarch64-apple-darwin x86_64-apple-darwin
set -eu

NOTES="${1:?usage: scripts/release.sh <notes.md>}"

# Last.fm scrobbling is compiled in only when both keys are set; 1.8.0 shipped without it.
if [ -z "${DOT_LASTFM_API_KEY:-}" ] || [ -z "${DOT_LASTFM_API_SECRET:-}" ]; then
  if [ -z "${ALLOW_NO_LASTFM:-}" ]; then
    echo "DOT_LASTFM_API_KEY and DOT_LASTFM_API_SECRET are not set: this build would have no Last.fm." >&2
    echo "Set both, or run with ALLOW_NO_LASTFM=1 to build without it." >&2
    exit 1
  fi
fi
REPO="ansh-logics/Dot-Play"
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"

VERSION=$(node -p "require('./src-tauri/tauri.conf.json').version")
TAG="v$VERSION"
TARGET=universal-apple-darwin
BUNDLE="src-tauri/target/$TARGET/release/bundle"
ARCH=universal

if git rev-parse -q --verify "refs/tags/$TAG" >/dev/null || gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then
  echo "$TAG already exists; bump the version first." >&2
  exit 1
fi
for need in aarch64-apple-darwin x86_64-apple-darwin; do
  if ! rustup target list --installed | grep -qx "$need"; then
    echo "The universal build needs the $need Rust target: rustup target add $need" >&2
    exit 1
  fi
done
if [ -n "$(git status --porcelain -- src src-tauri)" ]; then
  echo "Commit the app changes before releasing." >&2
  exit 1
fi

export TAURI_SIGNING_PRIVATE_KEY="${TAURI_SIGNING_PRIVATE_KEY:-$HOME/.tauri/dot-music.key}"
export TAURI_SIGNING_PRIVATE_KEY_PASSWORD="${TAURI_SIGNING_PRIVATE_KEY_PASSWORD:-}"
npm run tauri build -- --target "$TARGET"

# Both halves must be in the app, or Intel Macs (or Apple silicon ones) would get a broken update.
APP_BINARY="$BUNDLE/macos/dot-music.app/Contents/MacOS/dot-music"
for half in arm64 x86_64; do
  if ! lipo -archs "$APP_BINARY" | tr ' ' '\n' | grep -qx "$half"; then
    echo "The built app has no $half code (lipo says: $(lipo -archs "$APP_BINARY")); not releasing." >&2
    exit 1
  fi
done

DMG="$BUNDLE/dmg/dot-music_${VERSION}_${ARCH}.dmg"
UPDATE="$BUNDLE/macos/dot-music_${VERSION}_${ARCH}.app.tar.gz"
cp "$BUNDLE/macos/dot-music.app.tar.gz" "$UPDATE"
cp "$BUNDLE/macos/dot-music.app.tar.gz.sig" "$UPDATE.sig"

LATEST="$BUNDLE/latest.json"
node -e '
  const fs = require("fs");
  const [version, notes, sig, url, out] = process.argv.slice(1);
  fs.writeFileSync(out, JSON.stringify({
    version,
    notes: fs.readFileSync(notes, "utf8"),
    pub_date: new Date().toISOString(),
    // One universal bundle serves both kinds of Mac.
    platforms: Object.fromEntries(
      ["darwin-aarch64", "darwin-x86_64"].map((p) => [p, { signature: fs.readFileSync(sig, "utf8").trim(), url }]),
    ),
  }, null, 2) + "\n");
' "$VERSION" "$NOTES" "$UPDATE.sig" \
  "https://github.com/$REPO/releases/download/$TAG/$(basename "$UPDATE")" "$LATEST"

if [ -n "${DRY_RUN:-}" ]; then
  echo "Dry run: built $DMG, $UPDATE and $LATEST; nothing published."
  exit 0
fi

git push origin HEAD
gh release create "$TAG" "$DMG" "$UPDATE" "$UPDATE.sig" "$LATEST" \
  --repo "$REPO" --target "$(git rev-parse HEAD)" --title "dot(.)music $TAG" --notes-file "$NOTES" --latest
