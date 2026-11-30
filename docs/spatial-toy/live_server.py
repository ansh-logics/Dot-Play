"""Live (delayed) htdemucs stem separation for the spatial toy.

The browser streams the audio it is playing (stereo float32) over a WebSocket.
This server runs htdemucs on a sliding 7.8 s window and sends back the 4 stems,
HOP seconds at a time. The browser plays them DELAY seconds behind the live audio.

    ~/Developer/demucs-env/bin/python docs/spatial-toy/live_server.py

Env: HOP (s, default 4.0), TAIL (s of look-ahead context, default 1.0), PORT (default 8765).

Timeline for one chunk [s, s+HOP):
    needs audio up to s+HOP+TAIL  ->  run model on the 7.8 s window ending there
    ->  send stems for [s, s+HOP)
Minimum delay ~= HOP + TAIL + compute time. On an M2 (8 GB) with the browser open: about 4 + 1 + 2 = 7 s.
A bigger HOP costs delay but leaves the GPU idle more of the time, so it keeps up under load.
"""
import asyncio
import json
import os
import time

import numpy as np
import torch
import websockets
from demucs.pretrained import get_model

PORT = int(os.environ.get("PORT", 8765))
HOP_S = float(os.environ.get("HOP", 4.0))
TAIL_S = float(os.environ.get("TAIL", 1.0))
XF_S = 0.25  # crossfade between consecutive chunks, hides window seams (longer = smoother joins)

DEV = "mps" if torch.backends.mps.is_available() else "cpu"
bag = get_model("htdemucs")
model = bag.models[0] if hasattr(bag, "models") else bag
model.eval().to(DEV)
SR = model.samplerate
SEG = int(float(model.segment) * SR)
HOP, TAIL, XF = int(HOP_S * SR), int(TAIL_S * SR), int(XF_S * SR)
assert HOP + TAIL + XF <= SEG, "HOP + TAIL must fit inside the 7.8 s model window"


def separate(window: np.ndarray) -> np.ndarray:
    """window: (2, SEG) float32 -> (4 sources, 2, SEG)."""
    ref = window.mean(0)
    mean, std = float(ref.mean()), float(ref.std()) + 1e-8
    x = torch.from_numpy((window - mean) / std)[None].to(DEV)
    with torch.no_grad():
        out = model(x)
    if DEV == "mps":
        torch.mps.synchronize()
    return out[0].float().cpu().numpy() * std


# warm-up so the first real chunk isn't slow
t = time.perf_counter()
separate(np.zeros((2, SEG), np.float32))
print(f"htdemucs ready on {DEV} (warm-up {time.perf_counter() - t:.1f}s). "
      f"hop {HOP_S}s, tail {TAIL_S}s. ws://127.0.0.1:{PORT}", flush=True)


last_use = time.perf_counter()


async def handler(ws):
    state = {}

    def reset():
        state.update(audio=np.zeros((2, 0), np.float32), base=0, received=0, next_out=0, prev_tail=None)

    reset()
    await ws.send(json.dumps({"type": "ready", "sources": list(model.sources), "sr": SR,
                              "hop": HOP, "tail": TAIL, "device": DEV}))
    async for msg in ws:
        if isinstance(msg, str):
            if json.loads(msg).get("type") == "reset":
                reset()
            continue
        x = np.frombuffer(msg, np.float32).reshape(-1, 2).T
        s = state
        s["audio"] = np.concatenate([s["audio"], x], axis=1)
        s["received"] += x.shape[1]

        while s["received"] >= s["next_out"] + HOP + TAIL + XF:
            win_end = s["next_out"] + HOP + TAIL + XF
            win_start = win_end - SEG
            window = np.zeros((2, SEG), np.float32)
            src_from = max(win_start, s["base"])
            window[:, src_from - win_start:] = s["audio"][:, src_from - s["base"]: win_end - s["base"]]

            t0 = time.perf_counter()
            stems = await asyncio.to_thread(separate, window)
            ms = (time.perf_counter() - t0) * 1000
            global last_use
            last_use = time.perf_counter()

            o = s["next_out"] - win_start
            chunk = stems[:, :, o: o + HOP + XF].copy()
            if s["prev_tail"] is not None:
                fade = np.linspace(0, 1, XF, dtype=np.float32)
                chunk[:, :, :XF] = s["prev_tail"] * (1 - fade) + chunk[:, :, :XF] * fade
            s["prev_tail"] = chunk[:, :, HOP:].copy()

            header = np.array([s["next_out"], HOP], np.int32).tobytes()
            await ws.send(header + np.ascontiguousarray(chunk[:, :, :HOP], np.float32).tobytes())
            await ws.send(json.dumps({"type": "stat", "ms": round(ms), "start": s["next_out"],
                                      "backlog_s": round((s["received"] - win_end) / SR, 2)}))
            s["next_out"] += HOP

            # keep only what the next window can need
            keep_from = max(0, s["next_out"] + HOP + TAIL + XF - SEG)
            if keep_from > s["base"]:
                s["audio"] = s["audio"][:, keep_from - s["base"]:]
                s["base"] = keep_from


async def keep_warm():
    """macOS swaps idle memory out on 8 GB machines; a tiny run every 20 s keeps the model resident."""
    global last_use
    while True:
        await asyncio.sleep(20)
        if time.perf_counter() - last_use > 15:
            await asyncio.to_thread(separate, np.zeros((2, SEG), np.float32))


async def main():
    asyncio.create_task(keep_warm())
    async with websockets.serve(handler, "127.0.0.1", PORT, max_size=2**24):
        await asyncio.Future()


if __name__ == "__main__":
    asyncio.run(main())
