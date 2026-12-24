import { describe, expect, it } from "vitest"
import { storageShares } from "./diskSpace"

describe("storageShares", () => {
  it("splits the disk into downloads, other and free", () => {
    expect(storageShares({ availableBytes: 400, totalBytes: 1000 }, 100)).toEqual({
      downloads: 0.1,
      other: 0.5,
      free: 0.4,
    })
  })

  it("never lets downloads exceed the used space", () => {
    const shares = storageShares({ availableBytes: 900, totalBytes: 1000 }, 500)
    expect(shares.downloads).toBeCloseTo(0.1)
    expect(shares.other).toBe(0)
  })

  it("is all zeros for an unknown disk", () => {
    expect(storageShares({ availableBytes: 0, totalBytes: 0 }, 10)).toEqual({ downloads: 0, other: 0, free: 0 })
  })
})
