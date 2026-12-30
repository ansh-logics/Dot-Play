import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { MotionConfig } from "motion/react";
import "./index.css";
// Sets <html data-theme> (light / dark) before the first paint.
import "./lib/appTheme";
import App from "./App.tsx";
import { syncPauseForOtherAudio } from "./lib/pauseForOtherAudio";
import { syncWallpaperSettings } from "./lib/wallpaperSettings";
import { applyCornerStyle } from "./lib/cornerStyle";
import { watchWindowAway } from "./lib/windowAway";

// Marks Windows for styles that differ there (the tray player has its own in tray/TrayPlayer.css).
if (navigator.userAgent.includes("Windows")) document.documentElement.classList.add("is-windows");
// …and desktop Linux (Android's browser also says "Linux").
if (navigator.userAgent.includes("Linux") && !navigator.userAgent.includes("Android")) document.documentElement.classList.add("is-linux");
// Rounded or square panel corners, as chosen in Settings → Appearance.
applyCornerStyle();

// Pause when another app plays: the backend watches, once it knows the saved choice.
syncPauseForOtherAudio();
watchWindowAway();
syncWallpaperSettings();

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    {/* Motion animations follow the system's Reduce motion setting (fades stay, movement goes). */}
    <MotionConfig reducedMotion="user">
      <App />
    </MotionConfig>
  </StrictMode>,
);
