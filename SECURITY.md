# Security policy

## Reporting a vulnerability

Please don't report security problems in public issues.

Use GitHub's private reporting instead:
[Report a vulnerability](https://github.com/ansh-logics/Dot-Play/security/advisories/new). Only
the maintainers can see it. Include what you found, how to reproduce it, and what it lets
someone do.

You'll get a reply within a few days. Once it's fixed, a new version is released and you're
credited in the release notes, unless you'd rather not be.

## What's in scope

- **The desktop app** (`src/`, `src-tauri/`): especially anything that exposes the YouTube
  sign-in session the app keeps, lets a web page call the app's commands, or runs code from
  outside the app.
- **The updater**: anything that could make an installed app accept an update that isn't signed
  with the project's key.
- **The Phone Remote and Listen Together relay** (`relay/`): its messages are end-to-end
  encrypted, so anything that lets the relay or someone else read or forge them.
- **The website's install script** (`site/public/install.sh`).

## Supported versions

Only the latest release gets security fixes. Installed apps update themselves, so a fix reaches
everyone on macOS, Windows and Linux (AppImage) within hours of the release. The Linux `.deb` and
the Android app are updated by hand.
