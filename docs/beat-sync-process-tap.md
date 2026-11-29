# Real beat sync from a YouTube player we can't touch

How dot-music listens to its own music to sync visuals to the beat, without access to the audio stream.

**Status (2026-11-29):** the approach is **proven by a working spike** in the real app (results below). The full beat engine is not built yet; the last section lists what remains.

---

## 1. The problem

dot-music shows kinetic lyrics: words that fly in, a camera that sways, particles that ripple. We wanted those visuals to hit the **beat** of the music, not just the lyric timing.

The obstacle is how playback works:

- Music plays through the **YouTube IFrame player**, inside a WKWebView (Tauri on macOS).
- The iframe is **cross-origin** (youtube.com), so the page can't read its `<video>` element: no Web Audio, no `captureStream`, no samples.
- YouTube gives no beat or tempo data, and Spotify's Audio Analysis API is closed to new apps (deprecated November 2024).
- The proper fix, a native Rust audio engine that decodes the music itself, is a large project and only works for files we decode, not YouTube.

So before this, the visuals could only **guess** rhythm from lyric word timings, which is all we had.

## 2. The idea

The audio still has to reach the speakers, and on macOS it goes through **Core Audio**. Since **macOS 14.2**, Apple lets an app capture the audio of **specific processes** with **process taps**.

The YouTube audio is played by WebKit helper processes that belong to *our* app. So we can tap **our own app's audio, and nothing else**, analyse it live, and get real beats.

```
YouTube iframe ──► WebKit GPU process (ours) ──► Core Audio ──► speakers
                                   │
                         process tap (read-only copy)
                                   ▼
                    private aggregate device ──► IOProc callback
                                   ▼
                FFT ► bass onset detection ► tempo / beat grid
                                   ▼
                     beat events ──► kinetic lyrics visuals
```

## 3. How each part works

### 3.1 Finding *our* audio process: the hard part

WebKit doesn't play media in our app's process. On current macOS it plays it in a separate helper, **`com.apple.WebKit.GPU`**. That helper is an XPC service started by the system:

- it is **not** a child process of our app;
- **every** app using WebKit (Safari, Mail, other Tauri apps) has its own `WebKit.GPU` helper;
- picking the wrong one would capture another app's audio, which is a privacy bug.

**Solution:**
1. List Core Audio's process objects (`kAudioHardwarePropertyProcessObjectList`). For each, read its PID, bundle ID and whether it is playing (`kAudioProcessPropertyIsRunningOutput`).
2. For each PID, ask macOS which process is **responsible** for it: `responsibility_get_pid_responsible_for_pid`, loaded with `dlsym` because it isn't a public header API. macOS uses this "responsible process" to attribute XPC helpers to the app that caused them, for example for permission prompts.
3. A WebKit helper is ours if its responsible PID is **our PID**, or **the PID responsible for us**.

**Why both PIDs?** The first spike run found nothing because it only accepted the first case:

| Run mode | Our app is responsible to | The WebKit helper is responsible to |
|---|---|---|
| Normal app, launched from Finder | itself | our app |
| `tauri dev`, launched from a terminal | the terminal (PID 75930) | the terminal (PID 75930) |

In dev mode both point at the launcher. Matching against "our PID or our responsible PID" handles both. The real report showed this exactly: app PID 22441 and helper PID 22904, both responsible to 75930.

### 3.2 The tap

```swift
let desc = CATapDescription(stereoMixdownOfProcesses: [targetProcessObject])
desc.muteBehavior = .unmuted   // the user still hears the music
desc.isPrivate = true          // not visible to other apps
AudioHardwareCreateProcessTap(desc, &tapID)
```

A tap isn't a device on its own, so we wrap it in a **private aggregate device**:
- tap list = our tap's UUID;
- no sub-devices;
- private;
- tap auto-start.

Then we register an **IOProc** (`AudioDeviceCreateIOProcIDWithBlock`) that receives the audio in real time as float32 frames. Everything is torn down afterwards: the IOProc, the aggregate device and the tap.

All of this is gated with `if #available(macOS 14.2, *)`. Older systems keep the lyric-timing fallback.

### 3.3 Permission and privacy

- macOS asks once for **"System Audio Recording"**, a milder permission than Screen Recording. The app's `Info.plist` carries `NSAudioCaptureUsageDescription`, which explains the use.
- The audio is **only analysed in memory**: nothing is written to disk or sent anywhere.
- Only our own process is tapped. Other apps, calls and the microphone are never touched.
- **Signing caveat:** macOS ties the permission to the app's code signature. dot-music is ad-hoc signed, so the permission may be asked for again after updates. A stable self-signed certificate fixes that without paying for notarization.
- **Dev caveat:** under `tauri dev` the permission is attributed to the launching terminal, the responsible process. The installed app asks for itself.

### 3.4 Analysis: bass onsets and tempo

Written from scratch on purpose. The well-known beat trackers (aubio, essentia) are GPL/AGPL and can't be bundled.

The spike's analyser (Swift, Apple's Accelerate/vDSP):
1. Mix to mono. Frames of **1024 samples**, a hop of **512**, a **Hann window**, then a real FFT (`vDSP_DFT_zrop`).
2. **Low-band energy:** sum the magnitudes of the bins up to about 140 Hz, where kick drums live.
3. **Spectral flux:** the positive change in that energy from one frame to the next. A kick is a sudden rise.
4. **Adaptive threshold:** the moving median over ±8 frames × 1.5, plus a small constant (0.05 × mean flux). This adapts to loud and quiet passages.
5. **Onsets:** local peaks above the threshold, at least 100 ms apart.
6. **Tempo:** the median inter-onset interval converted to BPM, then **folded** into 70–180 BPM by doubling or halving. **Confidence** is the share of intervals within ±12% of the median, or of double or half of it.

## 4. Spike results (real run, macOS 27.3, 2026-11-29)

| Question | Result |
|---|---|
| Found our audio process? | Yes: `com.apple.WebKit.GPU` PID 22904, "our WebKit audio helper, running output" |
| Tap and device created? | Yes, every Core Audio call returned status 0 (create, start, stop, destroy) |
| Real audio captured? | 14.98 s at 48 kHz stereo, 718,848 frames, **0 dropped**, RMS 0.034, peak 0.10 |
| Latency | About **11 ms** from the device (512-frame buffer, 0 device or safety latency), about 30–40 ms with analysis |
| Tempo | **127.8 BPM**, confidence **0.78** |
| Detector quality | Too sensitive: 119 onsets in 15 s, one every 0.117 s. That's exactly a sixteenth note at 128 BPM (0.469 s ÷ 4), so it also caught hi-hats. Tempo folding still recovered the right BPM. |

**Conclusion:** the platform part (finding the process, tapping, permission, latency) is solved. The analysis needs a proper kick detector and beat tracker (section 7).

## 5. Alternatives considered

| Option | Why not |
|---|---|
| Web Audio or `captureStream` on the YouTube player | Cross-origin iframe: the browser blocks access to its media |
| ScreenCaptureKit audio | Works on older macOS, but needs **Screen Recording** permission, which is far scarier for users |
| Tap all system audio | Captures other apps (calls, other players): a privacy problem and noisy input. Kept only as an opt-in fallback idea |
| Native audio engine (decode the files ourselves) | The right long-term path for local and lossless files, but large, and it doesn't cover YouTube playback |
| Spotify Audio Analysis | Closed to new apps since November 2024 |
| aubio or essentia beat tracking | GPL/AGPL, so they can't be bundled |
| Beat data from lyric timing | Our previous approach: works offline and everywhere, but it's a guess. It stays as the fallback |

## 6. Where it lives (spike)

- `src-tauri/swift/AudioTapProbe.swift`: discovery, tap, capture and analysis. It exports `@_cdecl("dot_audio_tap_probe")`, which returns a JSON report.
- `src-tauri/src/audio_probe.rs`: the Tauri command `audio_tap_probe(seconds)`, which runs the Swift call on a blocking thread.
- `src-tauri/build_swift.rs`: compiles the Swift into a static library and links CoreAudio, AudioToolbox and Accelerate.
- `src-tauri/Info.plist`: the `NSAudioCaptureUsageDescription` text.
- Settings → About → "Beat sync probe (experimental)": runs it for 15 s and shows the report.

The Swift ↔ Rust bridge follows the app's existing pattern for on-device translation: a static Swift library with `@_cdecl` C functions, and C strings returned and freed across the boundary.

## 7. What's left for the full feature

1. **Kick detector:** a narrower bass band (about 40–120 Hz) with finer frequency resolution (a larger window, or a band-pass envelope), so it catches kicks and not hi-hats.
2. **Beat tracker:** a stable tempo plus a phase-locked beat grid (for example autocorrelation or a comb filter over the onset envelope). Visuals then hit every beat, even quiet ones, and ignore off-beat noise.
3. **Live engine:** a long-running tap that sends `beat` and band-energy events (bass, mids, highs) to the frontend about 50 times a second, minus a fixed latency offset.
4. **Visual reactions:**
   - Dust ripples and bloom on kicks;
   - Edit camera hits on beats;
   - grain and glow breathing with the bass.

   All of these respect Calm/Lively and the WCAG limit of three flashes a second.
5. **The setting** "Sync visuals to the beat": off until permission is granted. The lyric-timing rhythm is the fallback, including on macOS before 14.2.
6. **Remove the probe button** once the engine exists.

## 8. Interview talking points

- **Constraint-driven design.** We couldn't touch the audio stream (cross-origin iframe), so we went one layer down to where the audio must go anyway: the OS mixer.
- **Least privilege.** We tap one process, our own, not the whole system. We chose the "System Audio Recording" permission over "Screen Recording", and the audio never leaves memory.
- **A real systems bug, found by measuring.** The first run failed because WebKit's audio helper is an XPC service, not a child process. Its "responsible process" differs between dev and release launches. The fix came from the data in the report, not from guessing.
- **Spike before building.** About a day of work answered the three risky questions (process ownership, permission and signing, latency) with numbers, before committing to the full feature.
- **Licensing awareness.** Analysis written in-house, because the standard beat trackers are GPL.
- **Honest results.** The detector over-triggers on sixteenth notes; the tempo folding hides that, and the next step names the fix.
- **Graceful degradation.** On macOS 14.2+ with permission granted: real beats. Otherwise: lyric-timing rhythm. Reduce Motion is respected throughout.
