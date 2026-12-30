import "./index.css";
import { openSettings } from "./lib/settingsStore";

// The saved settings first: the app's modules read them as they load.
void openSettings().then(() => import("./start"));
