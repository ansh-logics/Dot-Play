import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  inviteLink,
  identityFromProfile,
  loadName,
  loadSavedRoom,
  newMemberId,
  newRoomId,
  newSecret,
  parseInvite,
  partySocketUrl,
  saveName,
  saveRoom,
} from "./identity";

describe("id generators", () => {
  it("generates lowercase hex ids of expected lengths and distinct secrets", () => {
    expect(newRoomId()).toMatch(/^[a-f0-9]{32}$/);
    expect(newMemberId()).toMatch(/^[a-f0-9]{16}$/);
    const s1 = newSecret();
    const s2 = newSecret();
    expect(s1).toMatch(/^[a-f0-9]{64}$/);
    expect(s2).toMatch(/^[a-f0-9]{64}$/);
    expect(s1).not.toBe(s2);
  });
});

describe("partySocketUrl", () => {
  it("builds the wss party URL for the built-in relay", () => {
    const id = "a".repeat(32);
    expect(partySocketUrl(id)).toBe(
      `wss://dot-music-remote.anshbhatt140.workers.dev/party/${id}`,
    );
  });
});

describe("parseInvite", () => {
  const id = "0123456789abcdef0123456789abcdef";

  it("accepts invite links, bare ids, surrounding whitespace/uppercase, and query strings", () => {
    expect(parseInvite(inviteLink(id))).toBe(id);
    expect(parseInvite(id)).toBe(id);
    expect(parseInvite(`  ${id.toUpperCase()}  `)).toBe(id);
    expect(parseInvite(`${inviteLink(id)}?x=1`)).toBe(id);
  });

  it("rejects invalid inputs", () => {
    expect(parseInvite("hello")).toBeNull();
    expect(parseInvite("a".repeat(31))).toBeNull();
    expect(parseInvite("https://example.com/party/xyz")).toBeNull();
    expect(parseInvite(`${inviteLink(id)}f`)).toBeNull();
  });
});

describe("storage", () => {
  beforeEach(() => {
    const store = new Map<string, string>();
    vi.stubGlobal("localStorage", {
      getItem: (k: string) => store.get(k) ?? null,
      setItem: (k: string, v: string) => void store.set(k, v),
      removeItem: (k: string) => void store.delete(k),
    });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("saves and loads name", () => {
    saveName("Riya");
    expect(loadName()).toBe("Riya");
  });

  it("round-trips a saved room and clears it on null", () => {
    const room = {
      roomId: "a".repeat(32),
      memberId: "b".repeat(16),
      secret: "c".repeat(64),
      leftAt: 12345,
    };
    saveRoom(room);
    expect(loadSavedRoom()).toEqual(room);
    saveRoom(null);
    expect(loadSavedRoom()).toBeNull();
  });

  it("returns null for malformed stored room values", () => {
    localStorage.setItem("dot.listenTogether.room", '{"roomId":"nope"}');
    expect(loadSavedRoom()).toBeNull();
    localStorage.setItem("dot.listenTogether.room", "{");
    expect(loadSavedRoom()).toBeNull();
  });
});

describe("identityFromProfile", () => {
  it("uses the account's name and photo", () => {
    expect(identityFromProfile({ name: " Ansh ", avatarUrl: "https://yt3.ggpht.com/a" })).toEqual({
      name: "Ansh",
      avatar: "https://yt3.ggpht.com/a",
    });
    expect(identityFromProfile({ name: "Ansh", avatarUrl: "" })).toEqual({ name: "Ansh" });
  });

  it("is null when there is no usable name", () => {
    expect(identityFromProfile(null)).toBeNull();
    expect(identityFromProfile({ name: "  ", avatarUrl: "" })).toBeNull();
    expect(identityFromProfile({ name: "YouTube Music Account", avatarUrl: "" })).toBeNull();
  });

  it("shortens a long name to 32 characters", () => {
    const who = identityFromProfile({ name: "x".repeat(50), avatarUrl: "" });
    expect(who?.name).toBe("x".repeat(32));
  });
});

describe("without localStorage", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("returns null and does not throw when localStorage is undefined", () => {
    vi.stubGlobal("localStorage", undefined);
    expect(loadName()).toBeNull();
    expect(() => saveName("x")).not.toThrow();
  });
});
