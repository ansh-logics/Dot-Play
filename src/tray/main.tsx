import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import "./TrayPlayer.css";
import { TrayPlayer } from "./TrayPlayer";

// Linux and older Windows have no native blur behind the window: the page draws its own solid
// panel. Windows 11 22H2 and later draw a dark blur (the app sets __TRAY_BLUR__ when they do).
const windowsBlur = (window as { __TRAY_BLUR__?: boolean }).__TRAY_BLUR__ === true;
if (navigator.userAgent.includes("Windows")) document.documentElement.classList.add(windowsBlur ? "is-windows-blur" : "is-windows");
if (navigator.userAgent.includes("Linux") && !navigator.userAgent.includes("Android")) document.documentElement.classList.add("is-linux");

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <TrayPlayer />
  </StrictMode>,
);
