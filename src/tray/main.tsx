import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import "./TrayPlayer.css";
import { TrayPlayer } from "./TrayPlayer";

// Windows has no native popover blur behind the window: the page draws its own solid panel.
if (navigator.userAgent.includes("Windows")) document.documentElement.classList.add("is-windows");

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <TrayPlayer />
  </StrictMode>,
);
