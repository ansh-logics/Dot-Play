# Contributing to dot(.)music

Thanks for wanting to help. Bug reports, ideas and pull requests are all welcome.

## Before you start

- **Bugs and ideas:** open an [issue](https://github.com/ansh-logics/Dot-Play/issues/new/choose).
  The templates ask for the few details that make a bug fixable.
- **Questions, and quick chats:** the [Discord](https://discord.gg/G9HAeT9eV).
- **A bigger change** (a new feature, a new platform, a redesign): open an issue first and say
  what you have in mind. It saves you building something that can't be merged.

## Running it

You need Node.js 20 or newer and a Rust toolchain. On macOS, the Xcode Command Line Tools (the
lyrics translation needs a recent Xcode). On Linux, `webkit2gtk-4.1`, `gtk3`,
`libayatana-appindicator` and the GStreamer plugins.

```bash
npm install
npm run tauri dev     # the desktop app
npm run dev           # just the interface, in a browser
```

## Before opening a pull request

Run the checks the CI runs:

```bash
npx tsc -b
npm test
npm run lint
cargo test --manifest-path src-tauri/Cargo.toml --lib
```

Then:

- **Keep it focused.** One change per pull request. A change that touches every system (lyrics,
  playback, settings) should say so, even if you only built it for one.
- **Don't break the other systems.** The app runs on macOS, Windows and Linux. Put
  system-specific code behind `#[cfg(target_os = "…")]` in Rust, or `.is-windows` / `.is-linux`
  in CSS, and say which systems you tested on.
- **Add tests** for logic you change (Rust `#[cfg(test)]` modules, or a `*.test.ts` next to the
  file). Interface changes: a screenshot or short video in the pull request helps a lot.
- **Write commits in plain words**, like `fix(lyrics): …` or `feat(linux): …`.

A maintainer can run the "Test apps" workflow on your branch: it builds the app on macOS (Apple
silicon and Intel), Windows and Linux, opens it, and keeps screenshots.

## What's out of scope

- Downloading or ripping audio from YouTube, or anything that gets around YouTube's protections.
- Features that need a paid YouTube or third-party account to work for everyone.
- Large new dependencies for small gains: the app's size and speed are part of the point.

## Licence

By contributing, you agree your contribution is released under the project's [MIT licence](LICENSE).
