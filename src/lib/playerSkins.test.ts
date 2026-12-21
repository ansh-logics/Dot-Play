import { beforeEach, describe, expect, it, vi } from "vitest"
import { PLAYER_LOOKS, getSkin, loadSkin, lookOf, nextSkin, resetSkinMemory, saveSkin } from "./playerSkins"

function memoryStorage(): Storage {
  const values = new Map<string, string>()
  return {
    get length() {
      return values.size
    },
    clear: () => values.clear(),
    getItem: (key) => values.get(key) ?? null,
    key: (index) => [...values.keys()][index] ?? null,
    removeItem: (key) => values.delete(key),
    setItem: (key, value) => values.set(key, value),
  }
}

const setLook = (look: "signature" | "glass") => localStorage.setItem("dot_app_skin", look)

describe("player styles per app look", () => {
  beforeEach(() => {
    vi.stubGlobal("localStorage", memoryStorage())
    resetSkinMemory()
  })

  it("each look lists only its own styles", () => {
    expect(PLAYER_LOOKS.signature.styles.map((s) => s.id)).toEqual(["signature", "scurve", "orbit", "wave"])
    expect(PLAYER_LOOKS.glass.styles.map((s) => s.id)).not.toContain("signature")
    expect(lookOf("scurve")).toBe("signature")
    expect(lookOf("orbit")).toBe("signature")
    expect(lookOf("wave")).toBe("signature")
    expect(lookOf("vinyl")).toBe("glass")
  })

  it("falls back to each look's own default", () => {
    expect(loadSkin("signature")).toBe("signature")
    expect(loadSkin("glass")).toBe("apple")
  })

  it("remembers a pick per look", () => {
    saveSkin("scurve")
    saveSkin("vinyl")
    expect(loadSkin("signature")).toBe("scurve")
    expect(loadSkin("glass")).toBe("vinyl")
  })

  it("never shows another look's style", () => {
    localStorage.setItem("dot_player_skin_signature", "vinyl")
    expect(loadSkin("signature")).toBe("signature")
  })

  it("Glass keeps the style saved before 2.0", () => {
    localStorage.setItem("dot_player_skin", "nothing")
    expect(loadSkin("glass")).toBe("nothing")
    expect(loadSkin("signature")).toBe("signature")
  })

  it("getSkin follows the app's look", () => {
    saveSkin("scurve")
    saveSkin("flow")
    setLook("signature")
    expect(getSkin()).toBe("scurve")
    setLook("glass")
    expect(getSkin()).toBe("flow")
  })

  it("steps through a look's styles and wraps", () => {
    expect(nextSkin("signature")).toBe("scurve")
    expect(nextSkin("wave")).toBe("signature")
  })
})
