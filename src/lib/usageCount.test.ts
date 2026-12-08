import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { installId, reportInstall } from "./usageCount";

const DAY_MS = 86_400_000;

describe("usage count", () => {
  const fetchMock = vi.fn(async (_url: string, _init?: RequestInit) => new Response(null));

  beforeEach(() => {
    const store = new Map<string, string>();
    vi.stubGlobal("localStorage", {
      getItem: (key: string) => store.get(key) ?? null,
      setItem: (key: string, value: string) => void store.set(key, value),
    });
    fetchMock.mockClear();
    vi.stubGlobal("fetch", fetchMock);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("makes one id and keeps it", () => {
    const id = installId();
    expect(id).toMatch(/^[a-f0-9]{32}$/);
    expect(installId()).toBe(id);
  });

  it("replaces a damaged saved id", () => {
    localStorage.setItem("dot.installId", "not-an-id");
    expect(installId()).toMatch(/^[a-f0-9]{32}$/);
  });

  it("reports once a day, sending only the id", async () => {
    expect(await reportInstall(5 * DAY_MS)).toBe(true);
    expect(await reportInstall(5 * DAY_MS + 1000)).toBe(false);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [url, init] = fetchMock.mock.calls[0];
    expect(url.endsWith("/stats/seen")).toBe(true);
    expect(init).toEqual({ method: "POST", mode: "no-cors", body: installId() });

    expect(await reportInstall(6 * DAY_MS)).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("tries again later when the request fails", async () => {
    fetchMock.mockRejectedValueOnce(new Error("offline"));
    expect(await reportInstall(5 * DAY_MS)).toBe(false);
    expect(await reportInstall(5 * DAY_MS)).toBe(true);
  });
});
