import { describe, expect, it } from "vitest"
import { isSignInExpired } from "./likes"

describe("isSignInExpired", () => {
  it("knows a refused sign-in from other failures", () => {
    // The first is what library.rs sends for a 401.
    expect(isSignInExpired("Sign-in expired: YouTube Music refused the request (401 Unauthorized)")).toBe(true)
    expect(isSignInExpired("YouTube Music refused the request (403 Forbidden)")).toBe(false)
    expect(isSignInExpired("Couldn't reach YouTube Music: timed out")).toBe(false)
    expect(isSignInExpired(undefined)).toBe(false)
  })
})
