import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import "./TrayPlayer.css";
import { TrayPlayer } from "./TrayPlayer";
import { applySolidGlass, isLinux } from "../lib/solidGlass";

// Windows has no native popover blur behind the window: the page draws its own solid panel.
if (navigator.userAgent.includes("Windows")) document.documentElement.classList.add("is-windows");
// Linux's web engine often draws no backdrop blur: the glass panels take their solid look there.
if (isLinux(navigator.userAgent)) applySolidGlass();

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <TrayPlayer />
  </StrictMode>,
);
