# Release checklist

What has to be checked on a real computer before a release. Everything else (building, unit
tests, the app opening and drawing on Mac, Windows and Linux) is checked on GitHub by the
"Test apps" workflow. That workflow can't judge playback: YouTube refuses the addresses of
GitHub's machines, whatever the browser.

Takes about ten minutes per computer. Do it on the Mac every release; on Windows and Linux
when you have the machine, or ask a tester in the Discord (#windows, #linux) to run the
"Playback" part.

## Before you start

- [ ] "Test apps" passed for this commit (Actions → Test apps), and its screenshots look right.
- [ ] The version is bumped in `src-tauri/tauri.conf.json`, `src-tauri/Cargo.toml` and `Cargo.lock`.
- [ ] Release notes are written in `marketing/vX.Y.Z/release-notes.md`.

## Playback

- [ ] A song from Home plays, with sound, within a few seconds.
- [ ] It keeps playing past 30 seconds.
- [ ] Pause, play, seek (drag the progress bar), volume and mute work.
- [ ] Next and previous work, from the player and from the keyboard's media keys.
- [ ] A song left to finish moves on to the next one by itself.
- [ ] A playlist plays in order; shuffle and repeat do what they say.
- [ ] Speed (0.75× and 1.25×) changes the speed without changing the pitch.
- [ ] Crossfade on (6 s): the end of a song blends into the next.

## Around playback

- [ ] Lyrics appear and follow the song; the lyrics view in Now Playing and in immersive mode.
- [ ] The player styles switch and look right: Signature, S-Curve, Orbit and Wave in Signature; Flow,
      Apple, Nothing, Vinyl and Cassette in Glass.
- [ ] The look, the player style and other settings are still there after quitting and opening the
      app twice (in a finished build, not `tauri dev`).
- [ ] On device: a folder can be added, its songs are listed and one plays.
- [ ] The immersive modes open in both looks.
- [ ] The menu bar / tray player shows the song and its controls work.
- [ ] System-wide keys (Settings → Shortcuts) work with the app in the background.
- [ ] Last.fm: Settings → Scrobbling shows Connect (not "Not available in this build"), and a
      song played past halfway appears on the Last.fm profile.
- [ ] Signed in: Library tabs load (Playlists, Albums, Artists, Songs) and liking a song sticks.
- [ ] Search finds songs, artists and albums; pasting a YouTube Music link opens it.

## Per system

**Mac**
- [ ] Both halves of the universal app (the release script refuses one without them). If you
      have time: run the Intel half once with
      `arch -x86_64 path/to/dot-music.app/Contents/MacOS/dot-music`.
- [ ] Glass panels are blurred; Now Playing's colours follow the artwork.

**Windows**
- [ ] The installer runs, and the installed app updates from the previous version.
- [ ] Media keys and the Windows media overlay show the song.

**Linux** (beta: Actions → Linux release, after the Mac and Windows releases)
- [ ] The AppImage from the previous linux-v* release offers the update and installs it.
- [ ] Settings is blurred, not see-through; the centre cover in Top Picks is there.
- [ ] On Arch-based systems, with the "system web engine" steps from the release page.

## After releasing

- [ ] The release page has every file (Mac: `.dmg`, `.app.tar.gz`, `.sig`, `latest.json`;
      Windows: `-setup.exe`, `.sig`, and `windows-latest/latest.json` updated; Linux:
      `.AppImage`, `.AppImage.sig`, `.deb`, and `linux-latest/latest.json` updated).
- [ ] An installed copy of the previous version offers the update and installs it.
- [ ] The website's download button points at the new version.
