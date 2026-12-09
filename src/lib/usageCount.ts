import { randomHex, relayHttpBase } from "./listenTogether/identity";

const ID_KEY = "dot.installId";
const DAY_KEY = "dot.installSeenDay";
const DAY_MS = 86_400_000;

/** This install's random id, made up once. It says nothing about the person or the machine. */
export function installId(): string | null {
  try {
    const saved = localStorage.getItem(ID_KEY);
    if (saved && /^[a-f0-9]{32}$/.test(saved)) return saved;
    const id = randomHex(16);
    localStorage.setItem(ID_KEY, id);
    return id;
  } catch {
    return null;
  }
}

/**
 * Tells the relay this install exists, at most once a day, so installs can be counted.
 * Only the random id is sent. Failing is fine: it tries again at the next launch.
 */
export async function reportInstall(now: number = Date.now()): Promise<boolean> {
  const id = installId();
  if (id === null) return false;
  const today = String(Math.floor(now / DAY_MS));
  try {
    if (localStorage.getItem(DAY_KEY) === today) return false;
    // "no-cors" with a plain-text body: one request, and the app doesn't need the answer.
    await fetch(`${relayHttpBase()}/stats/seen`, { method: "POST", mode: "no-cors", body: id });
    localStorage.setItem(DAY_KEY, today);
    return true;
  } catch {
    return false;
  }
}
