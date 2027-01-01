# dot(.)music for Android

The source of the Android app, version 1.3.0. It is a native app written in Kotlin with Jetpack Compose; the desktop app in the rest of this repository is separate.

[Download the APK](https://github.com/ansh-logics/Dot-Play/releases/tag/android-v1.3.0) · [Website](https://dot-music.anshbhatt.space/#android) · [Discord](https://discord.gg/G9HAeT9eV)

## Build

You need JDK 21 and the Android SDK (platform 37). From this folder:

```bash
./gradlew assembleFast
```

`fast` is signed with your own debug key and runs at full speed. It can't be installed over the released app, because that one has a different signature.

Last.fm needs your own API key: set `DOT_LASTFM_API_KEY` and `DOT_LASTFM_API_SECRET` before you build. Without them, everything else works.

## Licence

This folder is licensed under the [GNU General Public License v3.0](LICENSE), because it uses GPL-3.0 code. The desktop app outside this folder stays under the MIT licence.

Thanks to these projects, which the app uses to talk to YouTube Music:

- [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) and [NewPipe](https://github.com/TeamNewPipe/NewPipe), GPL-3.0
- [InnerTubeX](https://github.com/MetrolistGroup/innertubex) by the Metrolist team, GPL-3.0

Fonts: see [fonts.txt](app/src/main/assets/licenses/fonts.txt). Photos: see [MOOD_PHOTO_CREDITS.md](MOOD_PHOTO_CREDITS.md).

Not affiliated with YouTube or Google.
