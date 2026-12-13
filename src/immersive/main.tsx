import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import "../components/vinyl/vinyl.css";
import "./Immersive.css";
import { Immersive } from "./Immersive";
import { applySolidGlass, isLinux } from "../lib/solidGlass";

// Linux's web engine often draws no backdrop blur: the glass panels take their solid look there.
if (isLinux(navigator.userAgent)) applySolidGlass();

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <Immersive />
  </StrictMode>,
);
