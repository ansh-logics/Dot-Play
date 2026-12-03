import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { MotionConfig } from "motion/react";
import "./index.css";
import App from "./App.tsx";

// Windows gets solid floating panels (styles/windows.css): its web view may not draw the blur.
if (navigator.userAgent.includes("Windows")) document.documentElement.classList.add("is-windows");

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    {/* Motion animations follow the system's Reduce motion setting (fades stay, movement goes). */}
    <MotionConfig reducedMotion="user">
      <App />
    </MotionConfig>
  </StrictMode>,
);
