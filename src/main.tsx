import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { MotionConfig } from "motion/react";
import "./index.css";
import App from "./App.tsx";
import { applySolidGlass, isLinux } from "./lib/solidGlass";

// Marks Windows for styles that differ there (the tray player has its own in tray/TrayPlayer.css).
if (navigator.userAgent.includes("Windows")) document.documentElement.classList.add("is-windows");
// Linux's web engine often draws no backdrop blur: the glass panels take their solid look there.
if (isLinux(navigator.userAgent)) applySolidGlass();

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    {/* Motion animations follow the system's Reduce motion setting (fades stay, movement goes). */}
    <MotionConfig reducedMotion="user">
      <App />
    </MotionConfig>
  </StrictMode>,
);
