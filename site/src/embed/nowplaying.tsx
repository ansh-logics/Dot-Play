import { StrictMode, useEffect, useMemo } from "react";
import { createRoot } from "react-dom/client";
import { pretendTauri } from "./control";
import { demoQueue, demoSong, isDemoSong } from "./demoSongs";
import { SONG, loadCover, seedAppStorage, songTrack } from "./song";
import { handleCommand } from "./tauriMock";

/**
 * Capture page (dev only, used by `npm run capture`): the app's real Now Playing screen in a
 * given state, read from the URL, e.g. `?skin=vinyl&time=64&playing=1&lyrics=0`. `&song=orbit`
 * plays a made-up song with a drawn cover (demoSongs.ts) instead of the site's one.
 */
const params = new URLSearchParams(location.search);
const SKIN = params.get("skin") ?? "apple";
const TIME = Number(params.get("time") ?? 64);
const PLAYING = params.get("playing") !== "0";
const LYRICS = params.get("lyrics") === "1";
const DEMO = params.get("song");
const noop = () => {};

async function boot() {
  pretendTauri();
  const demo = isDemoSong(DEMO) ? demoSong(DEMO) : null;
  const cover = demo?.cover ?? (await loadCover());
  seedAppStorage(cover);
  if (demo) {
    localStorage.setItem("dot_highres_image_cache_v2", JSON.stringify({ [demo.track.videoId]: cover }));
    handleCommand("get_lyrics", () => ({ source: "Preview", syncedLyrics: demo.lyrics }));
  }
  // Each app look keeps its own player styles: these four belong to Signature, the rest to Glass.
  const look = ["signature", "scurve", "orbit", "wave"].includes(SKIN) ? "signature" : "glass";
  localStorage.setItem("dot_app_skin", look);
  localStorage.setItem(`dot_player_skin_${look}`, SKIN);
  await import("@app/index.css");
  await import("@app/App.css");
  const { NowPlaying } = await import("@app/components/now-playing/NowPlaying");
  const track = demo?.track ?? songTrack(cover);
  const upcoming = isDemoSong(DEMO) ? demoQueue(DEMO) : [];

  function Screen() {
    const session = useMemo(() => ({ history: [], currentTrack: track, upcoming, currentTime: 0, isAutoplay: false }), []);
    const modes = useMemo(() => ({ repeat: "off" as const, shuffle: false, autoplay: true }), []);

    // Lyrics follow the app's own L shortcut (on by default on wide screens).
    useEffect(() => {
      const id = window.setInterval(() => {
        // The Signature players always show the lyrics: there is no button to press.
        if (document.querySelector(".scp-stage, .sigp-cover")) {
          window.clearInterval(id);
          document.body.dataset.ready = "1";
          return;
        }
        const btn = document.querySelector<HTMLElement>('.np-icon-btn[aria-label="Lyrics"]');
        if (!btn || btn.hasAttribute("disabled")) return;
        const on = btn.getAttribute("aria-pressed") === "true";
        if (on !== LYRICS) window.dispatchEvent(new KeyboardEvent("keydown", { key: "l", bubbles: true }));
        else {
          window.clearInterval(id);
          document.body.dataset.ready = "1";
        }
      }, 200);
      return () => window.clearInterval(id);
    }, []);

    return (
      <NowPlaying
        isOpen
        onClose={noop}
        session={session}
        history={[]}
        isPlaying={PLAYING}
        isBuffering={false}
        isReady
        currentTime={TIME}
        duration={demo?.duration ?? SONG.duration}
        playbackError={null}
        volume={70}
        isMuted={false}
        modes={modes}
        onPlayPause={noop}
        onNext={noop}
        onPrevious={noop}
        onSeek={noop}
        onToggleMute={noop}
        onVolumeChange={noop}
        onCycleRepeat={noop}
        onToggleAutoplay={noop}
        onToggleShuffle={noop}
        onSelectTrack={noop}
        onReorderUpcoming={noop}
        onRemoveUpcoming={noop}
        onClearUpcoming={noop}
        onPlayNext={noop}
        onAddToQueue={noop}
      />
    );
  }

  createRoot(document.getElementById("root")!).render(
    <StrictMode>
      <Screen />
    </StrictMode>,
  );
}

void boot();
