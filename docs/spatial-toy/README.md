# Spatial toy

A browser experiment for hearing stereo music turned into headphone surround. Background: `../surround-sound-primer.md`.

Open `index.html` in Chrome or Safari (double-click it), or serve it with caching off: `python3 docs/spatial-toy/serve.py`, then http://localhost:5820. Wear headphones and load a song.

If a change doesn't show up, the browser cached the old page: hard-reload with Cmd+Shift+R.

## Methods

| Method | How it splits the song | Quality |
|---|---|---|
| Basic M/S | "same in both ears" vs "different" | rough |
| Spectral | per-frequency: centre / panned / diffuse ambience, live in the browser | good, but the vocal's reverb stays in the ambience |
| Stems (Demucs) | a neural network separates vocals, drums, bass, other | best, but offline (run it first) |
| Live (htdemucs) | the same network, streaming: the toy sends what's playing to a local server | near Stems quality, ~8 s behind the music |

## Stems with Demucs

One-time install (about 1 GB, in its own environment outside the repo):

```bash
uv venv --python 3.11 ~/Developer/demucs-env
uv pip install --python ~/Developer/demucs-env/bin/python "demucs==4.0.1" "torch==2.8.0" "torchaudio==2.8.0" "numpy<2" soundfile
```

`torchaudio` 2.9+ removed the save function Demucs uses, so keep the 2.8 pin.

Separate a song:

```bash
./stems.sh "/path/to/song.flac"
```

Stems land in `stems/<song>/` (git-ignored). In the toy, click **Load stems…** and select all four files, or drop them on the page.

Options:
- `DEMUCS_MODEL=htdemucs ./stems.sh …` is about 4× faster with slightly lower quality than the default `htdemucs_ft`.
- `DEMUCS_DEVICE=mps ./stems.sh …` uses the Apple GPU.

## Live htdemucs (streaming, with delay)

Install the extra package (one time):

```bash
uv pip install --python ~/Developer/demucs-env/bin/python "websockets>=12"
```

Start the server and leave it running:

```bash
~/Developer/demucs-env/bin/python docs/spatial-toy/live_server.py
```

In the toy, load a song and choose Method → **Live (htdemucs)**; it connects right away. Press Play. If a chunk would arrive late, the delay grows by itself (in 0.5 s steps) instead of leaving a gap. The status line shows compute time per chunk, the minimum possible delay, and late chunks.

How it works: the browser streams the playing audio in 93 ms blocks over a WebSocket. Every 4 s of new audio, the server runs htdemucs once on the latest 7.8 s window, using the Apple GPU (`mps`), and sends back the 4 stems for that 4 s. The model always processes a full 7.8 s window, so each update costs the same about 1.5–2 s whatever the chunk size.

Measured on an M2 with 8 GB, browser open, "Tum Se Tum Tak":

| | value |
|---|---|
| compute per 4 s chunk | ~1.7 s (2.4× faster than real time) |
| minimum delay | ~6.7 s (4 s chunk + 1 s look-ahead + compute) |
| late chunks at 8 s delay | 0 of 10 |
| with 2.5 s chunks | compute rose to ~2.6 s under browser load and chunks arrived late |

Knobs: `HOP=3 TAIL=0.8 …/live_server.py` gives a shorter delay but less headroom. The server runs a tiny dummy separation every 20 s while idle, because on 8 GB macOS swaps the idle model out, and the first chunk then took 10 s.

Why this isn't dot-music's live engine as-is: a delay of seconds can't stay in sync with the YouTube video, and it keeps the GPU about 40% busy. A dot-music version needs a small streaming model (vocals vs. rest), with updates around 100 ms.
