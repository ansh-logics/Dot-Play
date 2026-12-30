# dot(.)music: a YouTube Music app for Mac, Windows, Linux and Android

![dot(.)music on a phone and on the desktop, playing the same song in the S-Curve player](docs/social-preview.png)

**dot(.)music is a free, open-source YouTube Music app for macOS, Windows, Linux and Android.** It plays your YouTube Music library in its own small, fast window, with lyrics that light up word by word, nine player styles, a phone remote, and Listen Together rooms where friends hear the same second of the song. It also plays the music files on your own computer.

[**Download**](https://dot-music.anshbhatt.space/#install) · [Website](https://dot-music.anshbhatt.space) · [All releases](https://github.com/ansh-logics/Dot-Play/releases) · [Discord](https://discord.gg/G9HAeT9eV) · [Report an issue](https://github.com/ansh-logics/Dot-Play/issues)

If you like it, a star helps other people find it.

## Features

- **Word-synced lyrics.** Lyrics light up word by word as the song plays. Songs without real timing show as plain text.
- **Kinetic lyrics.** Lyrics cut like a music video, moving on the beat, in five styles (Edit, Fade, Lens, Dust and Typewriter) with a look picked from the song's genre.
- **Nine player styles, in two looks.** Signature draws the whole player around the cover: Signature, S-Curve, Orbit and Wave. Glass has Flow, Apple (frosted glass in your album's colours), Nothing (dot matrix), Vinyl (a record that spins up and coasts to a stop) and Cassette (a hi-fi deck with a tape counter).
- **On device.** Add the folders with your own music, and it is sorted by folder, song, album and artist, with search. Hi-res files play straight from your disk.
- **Stats.** What you listened to, and how much. It stays on your computer.
- **Listen Together.** Start a room, send a link, and up to 15 friends hear the same second of the same song, each in their own app. No audio is sent between you.
- **Phone Remote.** Scan a QR code and control the player from your phone's browser over any network. End-to-end encrypted, nothing to install.
- **Playlist import.** Paste a public playlist or album link from Spotify, Apple Music, Deezer or YouTube, or a plain list of songs, and each song is matched on YouTube Music.
- **Immersive mode.** Full screen, on as many displays as you like. In Signature the lyrics are part of the picture, in six modes: River, Wave, Orbit, Mercury, Bounce and Clock. Glass shows a clock, big synced lyrics or the artwork. On Mac it can start by itself, like a screensaver.
- **Last.fm scrobbling.** Connect your account in Settings.
- **Menu bar mini player.** One click away, and it uses no memory while it is closed.
- **Native controls.** Media keys, AirPods, Control Center and the lock screen.
- **Small and fast.** Built with Tauri and Rust instead of a bundled browser. The Windows installer is about 7 MB; the Mac download is about 22 MB and covers Apple silicon and Intel.
- **Automatic updates** on Mac, Windows and Linux (AppImage).

![The six Signature immersive modes: River, Wave, Orbit, Mercury, Bounce and Clock](docs/immersive-modes.jpg)

| Apple style | Vinyl style |
| --- | --- |
| ![dot(.)music in the Apple style with synced lyrics](site/public/shots/app-apple.jpg) | ![dot(.)music in the Vinyl style with a spinning record](site/public/shots/app-vinyl.jpg) |

| Cassette style | Immersive mode in Glass |
| --- | --- |
| ![dot(.)music in the Cassette style, a hi-fi tape deck](site/public/shots/app-cassette.jpg) | ![Immersive mode showing big synced lyrics on a second display](site/public/shots/immersive-lyrics.jpg) |

## Install

### macOS

Runs on Macs with Apple silicon or Intel, on macOS 13 Ventura or newer. One universal app covers both.

The fastest way is one command in Terminal. It downloads the latest release from GitHub, checks it, puts it in Applications and opens it:

```bash
curl -fsSL https://dot-music.anshbhatt.space/install.sh | sh
```

You can [read the script](site/public/install.sh) first. Or download the `.dmg` from the [latest release](https://github.com/ansh-logics/Dot-Play/releases/latest) and drag dot-music into Applications. The app is not yet signed with a paid Apple Developer ID, so the first launch is blocked: open it once, then go to **System Settings → Privacy & Security** and click **Open Anyway**.

### Windows

Requires 64-bit Windows 10 or 11.

Download the installer (`.exe`) from the newest `windows-v*` entry on the [releases page](https://github.com/ansh-logics/Dot-Play/releases) and run it. The installer is not code-signed yet, so SmartScreen may stop it: click **More info**, then **Run anyway**. Updates install themselves after that.

### Linux (beta)

For 64-bit systems. Get it from the newest `linux-v*` entry on the [releases page](https://github.com/ansh-logics/Dot-Play/releases):

- **Most distros:** the `.AppImage`. Make it runnable (`chmod +x`) and open it. This is the one that updates itself.
- **Ubuntu, Debian, Mint, Pop!_OS:** the `.deb`, installed with `sudo apt install ./<file>.deb`.
- **Arch-based systems:** see the steps on the [website](https://dot-music.anshbhatt.space/#install).

### Android

A native app for phones with Android 8 or newer, with eight player designs of its own. Download the APK from the newest `android-v*` entry on the [releases page](https://github.com/ansh-logics/Dot-Play/releases); the app tells you when a new version is out. Its source is in the [`android` branch](https://github.com/ansh-logics/Dot-Play/tree/android).

## FAQ

**Is it free?** Yes. dot(.)music is free and the code is in this repository.

**Do I need a YouTube Music account?** You sign in with your own YouTube Music account inside the app, so your library, playlists and history come with you. The music in your own folders plays without one.

**Is this an official YouTube Music app?** No. dot(.)music is an independent project and is not affiliated with or endorsed by YouTube or Google.

**Which devices does it run on?** Macs with Apple silicon or Intel on macOS 13 or newer, 64-bit Windows 10 or 11, 64-bit Linux (beta), and Android 8 or newer. There is no iPhone app yet.

**Why did the app forget my look?** Versions before 2.2 lost their settings at every start. Update, choose your look once more, and it stays.

More answers are on the [website](https://dot-music.anshbhatt.space/#faq).

## Guides

- [YouTube Music desktop app for Mac](https://dot-music.anshbhatt.space/youtube-music-desktop-app-mac)
- [YouTube Music desktop app for Windows](https://dot-music.anshbhatt.space/youtube-music-desktop-app-windows)
- [Synced lyrics for YouTube Music](https://dot-music.anshbhatt.space/youtube-music-synced-lyrics)
- [Listen to YouTube Music together](https://dot-music.anshbhatt.space/listen-to-youtube-music-together)
- [Import a Spotify playlist into YouTube Music](https://dot-music.anshbhatt.space/import-spotify-playlist-to-youtube-music)
- [Control YouTube Music from your phone](https://dot-music.anshbhatt.space/youtube-music-phone-remote)

## How it works

```text
React interface
  -> Tauri commands for search, library data and the files in your folders
  -> normalized track and playlist data
  -> YouTube IFrame Player API for songs from YouTube Music
     or an audio element for songs from your own folders
  -> player events synchronized back into React state
```

The visible player is dot(.)music's own interface. For songs from YouTube Music, a hidden YouTube player is the playback engine: it supplies the real playback state, current time, duration and error events. dot(.)music does not host music; what can be played from YouTube remains subject to YouTube's embedding and rights rules.

## Tech stack

| Layer | Technology |
| --- | --- |
| Desktop application | Tauri 2 |
| Frontend | React 19, TypeScript, Vite |
| Native layer | Rust |
| Playback | YouTube IFrame Player API; an HTML audio element for your own files |
| Phone Remote and Listen Together | A small relay on Cloudflare Workers, in [`relay/`](relay) |
| Website | Vite and React, in [`site/`](site) |

## Build from source

### Prerequisites

- Node.js 20 or newer
- Rust toolchain
- Xcode Command Line Tools on macOS
- On Linux: `webkit2gtk-4.1`, `gtk3`, `libayatana-appindicator` and the GStreamer plugins

### Run in the browser

```bash
npm install
npm run dev
```

### Run as the desktop app

```bash
npm run tauri dev
```

### Validate a production build

```bash
npm run build
npm run lint
npm test
cargo check --manifest-path src-tauri/Cargo.toml
```

## Releases and auto-update

Installed apps update themselves from GitHub Releases (`tauri-plugin-updater`). A release build
checks its system's `latest.json` shortly after launch and every 6 hours, verifies the download
against the public key in `src-tauri/tauri.conf.json`, and offers "Restart to update".

| System | Built by | Release |
| --- | --- | --- |
| Mac | `scripts/release.sh`, on a Mac | `v*` |
| Windows | the "Windows release" workflow | `windows-v*` |
| Linux | the "Linux release" workflow | `linux-v*` |

To publish a release:

1. Bump `version` in `src-tauri/tauri.conf.json`, `src-tauri/Cargo.toml` and `src-tauri/Cargo.lock`.
2. Write the notes in `marketing/v<version>/release-notes.md`, and push both on a `release/*` branch.
   That starts "Test apps", which builds and opens the app on all three systems.
3. Go through the [release checklist](docs/release-checklist.md).
4. Run `scripts/release.sh` with the notes. It builds the universal app, signs the update, writes
   `latest.json` and creates the GitHub release with the `.dmg` and the `.app.tar.gz`.
5. Run the Windows and Linux release workflows on the same branch.

The private signing key lives at `~/.tauri/dot-music.key` and is never committed. Keep a backup:
without it, installed apps can't be updated, and a new key means everyone reinstalls by hand.

## Contributing

Bug reports and ideas are very welcome: [open an issue](https://github.com/ansh-logics/Dot-Play/issues/new/choose),
or come say hi on the [Discord](https://discord.gg/G9HAeT9eV). Pull requests too: see
[CONTRIBUTING.md](CONTRIBUTING.md) for how to run the app and what a good pull request includes.
Everyone taking part follows the [code of conduct](CODE_OF_CONDUCT.md); security problems go
through the [security policy](SECURITY.md).

## License

[MIT](LICENSE). Song titles, lyrics and cover art belong to their artists and labels.

## Author

**Ansh Bhatt**

Full-stack developer and builder of dot(.)music

Email: [anshbhatt140@icloud.com](mailto:anshbhatt140@icloud.com)

## Acknowledgements

dot(.)music uses the YouTube IFrame Player API for playback. YouTube and YouTube Music are trademarks of their respective owners. dot(.)music is an independent project and is not affiliated with or endorsed by YouTube or Google.
