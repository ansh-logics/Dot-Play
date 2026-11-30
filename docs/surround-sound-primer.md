# Surround sound for dot-music: a primer

A systems-level guide to how surround and spatial audio work, and whether dot-music could make music sound "around you" using the same process tap that powers beat sync (see `beat-sync-process-tap.md`).

Aim: understand the whole system without going deep into the maths. About 20 minutes of reading.

---

## 0. The short answer

**Yes, it's possible**, with one correction to the idea.

- Real **surround** means several physical speakers (5.1, 7.1, Atmos), each fed a different signal. Most dot-music users have a laptop or headphones, so that's out.
- What we *can* do is **spatial audio** (also called *virtual surround* or *binaural audio*): process the sound so that, **on headphones**, the brain hears it coming from in front, behind, above, and so on. AirPods Spatial Audio and "8D audio" on YouTube work this way.
- YouTube music is **stereo**: two channels, with no information about where each instrument was. So we aren't *revealing* hidden surround. We're **inventing** a space, called **upmixing**. That's fine; Dolby has done it for 40 years. It means quality depends on how well we split the music into parts.
- Splitting by **lows/mids/highs** (your audio-reactivity idea) works as an **effect**, not a faithful surround mix. Section 5 explains why, and covers the better ways to split.

---

## 1. How you hear direction

You have two ears and can still tell if a sound is behind you. Your brain uses three cues:

| Cue | What happens | Good for |
|---|---|---|
| **Time difference** (ITD) | Sound from the left reaches the left ear about 0.6 ms before the right ear. | Left vs right, mostly low and mid frequencies |
| **Level difference** (ILD) | Your head blocks sound, so the far ear hears it quieter, especially highs. | Left vs right, mostly high frequencies |
| **Ear-shape filtering** (HRTF) | The folds of your outer ear, your head and shoulders colour the sound differently depending on direction. Your brain has learned these "colours". | **Front vs back, up vs down** |

Plus **distance cues**: far sounds are quieter, duller (fewer highs) and have more room echo (reverb) compared to the direct sound.

**Key idea:** if you apply these cues to a sound digitally, then play it straight into the ears through headphones, the brain believes the sound comes from that direction. That's the whole trick of spatial audio.

**HRTF** (Head-Related Transfer Function) is the name for the set of filters that captures the third cue: "this is how a sound from 135° behind-left gets coloured before reaching each eardrum". Measured HRTF sets are freely available, and Apple ships one inside its audio frameworks.

---

## 2. Channels vs objects

There are two ways to describe a surround mix.

**Channel-based** (old way): the mix is made for fixed speaker positions.

```
Stereo  2.0   L  R
5.1           L  R  C(enter)  LFE(sub)  Ls  Rs   (surround left/right)
7.1.4         5.1 + rear pair + 4 ceiling speakers
```

The ".1" is the **LFE** (low-frequency effects) channel for the subwoofer. Bass gets its own channel because **people can't hear the direction of deep bass**. That's why one subwoofer anywhere in a room works. Keep this in mind for section 5.

**Object-based** (Dolby Atmos, Apple Spatial Audio): every sound is an **object** with audio plus a **position (x, y, z)** that can move over time. The playback device works out how to render it: on 12 speakers, on 2 speakers, or on headphones through HRTF.

For dot-music, **objects are the right model**: we'd split the music into a few sources, give each a position (which can move with the beat), and let a renderer turn that into headphone audio.

---

## 3. Some groundwork your memory was close to

From your audio-reactivity project, roughly:

- **Samples**: raw audio is a stream of numbers, usually 44,100 or 48,000 per second per channel. In Core Audio (our tap) each is a float between −1.0 and 1.0. That's the *time domain*: a waveform.
- **FFT**: converts a short chunk of samples into the *frequency domain*: "how much energy is at each pitch right now". The output is a list of **bins**.
- **0–255**: in the browser, Web Audio's `AnalyserNode.getByteFrequencyData()` gives each bin's loudness squeezed into a byte, 0–255. With `fftSize = 256` you get **128 bins**. That's the "0–255" and the "128" you remember. They're *loudness* and *bin count*, not bits of audio.
- Each bin covers `sampleRate / fftSize` Hz. At 48 kHz with 256: ~187 Hz per bin.
- **Lows, mids, highs** are ranges of **Hz**:

| Band | Range | What's there |
|---|---|---|
| Sub-bass | 20–60 Hz | felt more than heard, 808s |
| Bass | 60–250 Hz | kick drum body, bass guitar |
| Mids | 250 Hz–4 kHz | vocals, guitars, piano, snare, most of the "music" |
| Highs | 4–20 kHz | hi-hats, cymbals, "s" sounds, air |

Our beat detector already does this: FFT, then watch the **bass** bins for sudden jumps (onsets).

**One important difference:** for *visuals* you only need to **measure** the bands. For *audio* you must **cut the sound itself** into bands and play them back. You do that with **filters** (a crossover: low-pass, band-pass, high-pass), not with the 0–255 numbers.

---

## 4. The pipeline, as a system

Whatever splitting method we choose, the system looks like this:

```
 YouTube (stereo)
      │
 process tap  ── muteBehavior = .muted   ◄── new: the user must NOT hear the original
      │                                       (beat sync uses .unmuted)
      ▼
 ┌─────────────── SPLIT ───────────────┐
 │ into a few "sources" (section 5)   │
 └─────────────────────────────────────┘
      │  source A   source B   source C ...
      ▼
 ┌────────────── PLACE ────────────────┐
 │ give each a 3D position             │ ◄── beat events can move positions
 │ (fixed, or moving with the music)   │
 └─────────────────────────────────────┘
      ▼
 ┌────────────── RENDER ───────────────┐
 │ HRTF binaural renderer               │  Apple: AVAudioEnvironmentNode or PHASE
 │ (+ a little room reverb)             │  Browser: PannerNode, panningModel "HRTF"
 └─────────────────────────────────────┘
      ▼
 headphones (2 channels that sound like many)
```

Three jobs: **split, place, render**. Apple's frameworks handle **render** for us. **Place** is a design and UI question, which is where dot-music shines. **Split** is the hard part and decides quality.

---

## 5. Ways to split stereo, from cheapest to best

### Level 1: Mid/Side (the classic upmix)

Any stereo track can be rewritten as:

- **Mid** = (L + R) / 2: what's the same in both speakers. Usually **vocals, kick, bass, snare**: the centre of the song.
- **Side** = (L − R) / 2: what's different. Usually **reverb, stereo pads, wide guitars, room ambience**.

Put **Mid in front**, **Side around and behind you**, and you get a convincing "I'm inside the room" effect. This is roughly how Dolby Pro Logic II turned stereo films into 5.1. It's pure arithmetic, needs no ML, adds almost no delay, and sounds natural.

**Best quality-to-effort. Start here.**

### Level 2: Frequency bands (your idea)

Cut the sound into lows / mids / highs with filters, then place each band somewhere, for example highs circling overhead and pulsing with the beat.

What works: it's simple, real-time, and looks and sounds great with visuals. "8D audio" is basically this.

The catch: **a band is not an instrument.** A vocal has energy in the mids *and* the highs. Send highs behind you and the singer's "s" sounds fly behind your head while their voice stays in front. The sound smears. And bass can't be placed anyway (section 2), so lows should stay centred.

Use it as a **creative effect** ("Orbit mode"), not as "surround".

### Level 3: Stem separation (ML)

A neural network (for example **Demucs**, open source from Meta) splits a song into real **stems**: vocals, drums, bass, other. Now you can place actual instruments: vocals in front, drums around you, guitars to the side. That's a real object-based mix.

The catch: heavy on CPU/GPU, usually needs a few seconds of buffered audio (it isn't truly live), and leaves small artifacts. On Apple Silicon it's feasible with a Core ML model, but it's a project of its own.

### Combining them

A sensible design: **Mid/Side for the base surround, plus a light band-based beat effect on top** (for example, only the highs get a subtle swirl on each beat). That's cheap, live, and uses the beat engine we already have.

---

## 6. Where your beat detection fits in

The beat engine produces **events** (beat, downbeat, energy level). In spatial audio those events can drive **positions**:

- On every downbeat, nudge the hi-hat band 30° around the head.
- In a chorus (high energy), widen the Side channel; in a verse, pull it in.
- Tie the visual camera sway in kinetic lyrics to the same angle, so **what you see and what you hear move together**. Nobody else does this, and it's the real product idea here.

---

## 7. Real problems to plan for

| Problem | Why it matters |
|---|---|
| **Must mute the original** | The tap needs `muteBehavior = .muted`, then we play our processed version. Otherwise the user hears both, doubled and phasey. |
| **Latency** | Tap, then process, then output adds delay (target < 20 ms). The video and lyrics must stay in sync with what you hear. Mid/Side and filters are fine; stem separation is not live. |
| **Headphones only** | Binaural audio sounds odd on laptop speakers. Detect the output device, or offer it as a headphone mode. |
| **AirPods double-processing** | If the user has Apple Spatial Audio on, macOS spatialises our already-spatialised audio. We'd tell them to turn it off, or mark our output as already spatial. |
| **Fatigue** | Constant movement is tiring. Small, musical motion beats a wild spin. |
| **Personal ears** | Generic HRTFs work for most people but not perfectly; some hear "behind" as "inside the head". Apple's personalised spatial audio profile helps where available. |
| **Failure path** | If the tap fails, we must fall back to normal playback right away, never silence. |

---

## 8. Glossary

- **Binaural**: two-channel audio made for headphones that carries 3D direction cues.
- **HRTF**: the per-direction filters that make sound seem to come from a place.
- **Upmix**: making more channels or space from fewer (stereo → surround).
- **Mid/Side (M/S)**: rewriting L/R as centre + difference.
- **Stem**: one isolated part of a song (vocals, drums...).
- **Object audio**: sounds with positions, rendered for whatever playback device is used.
- **LFE / subwoofer**: the bass channel; bass isn't directional.
- **Crossover / filter**: splits audio into frequency bands.
- **Latency**: delay between input and output.

---

## 9. Reading list, in order

Read the first three and you'll understand the system. The rest is for when you build.

1. **Wikipedia: "Sound localization"**, section on cues. The "how ears hear direction" part, in more depth.
2. **Wikipedia: "Head-related transfer function"**. Just the intro and the "how it works" section.
3. **Wikipedia: "Dolby Pro Logic"**, Pro Logic II section. How stereo got turned into surround for decades (Mid/Side upmixing in practice).
4. **MDN: "Web audio spatialization basics"** and **`PannerNode`** (`panningModel: "HRTF"`). The fastest way to *hear* HRTF: a 30-line browser toy with a local MP3, no app changes.
5. **Apple Developer: `AVAudioEnvironmentNode`** (and the newer **PHASE** framework). The native renderer we'd use in the app.
6. **Wikipedia: "Ambisonics"**. Optional: a third way to describe a sound field (neither channels nor objects). Good to know it exists.
7. **GitHub: facebookresearch/demucs**. Optional: the README is enough to see what stem separation can do.

---

## 10. A suggested first step (when it's time)

Not a build plan, just the smallest useful experiment:

1. A **browser toy**: load an MP3, apply Mid/Side, put Mid in front and Side behind using `PannerNode` HRTF, and add a toggle. Listen on headphones. If it doesn't wow you here, it won't in the app.
2. Then add a band split with a beat-driven swirl on the highs, and compare.
3. Only if both feel good, move it native: tap `.muted`, run M/S in the IOProc, render with `AVAudioEnvironmentNode`.
