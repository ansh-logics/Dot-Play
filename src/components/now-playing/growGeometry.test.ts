import { describe, expect, it } from "vitest";
import { centredOn, fullPanel, panelTransforms, pictureIn, type Box } from "./growGeometry";

const view = { width: 1000, height: 600 };

/** Reads a transform back into the box it draws, for an element laid out `size` big at 0, 0. */
function drawn(transform: string, size: { width: number; height: number }): Box {
  const [x, y] = transform.match(/translate\(([^)]+)\)/)![1].split(",").map(parseFloat);
  const scale = transform.match(/scale\(([^)]+)\)/)?.[1].split(",").map(parseFloat) ?? [1, 1];
  return { left: x, top: y, width: size.width * scale[0], height: size.height * (scale[1] ?? scale[0]) };
}

describe("panelTransforms", () => {
  const box = { left: 200, top: 520, width: 700, height: 80 };
  const radius = 20;
  const [tall, wide, ...circles] = panelTransforms(box, radius, view);

  it("draws two bands that cross, each short of the corners in one direction", () => {
    expect(drawn(tall, view)).toEqual({ left: 220, top: 520, width: 660, height: 80 });
    const w = drawn(wide, view);
    expect(w).toMatchObject({ left: 200, top: 540, width: 700 });
    expect(w.height).toBeCloseTo(40);
  });

  it("puts a circle in each corner, touching the box's edges", () => {
    const d = { width: 2 * radius, height: 2 * radius };
    expect(circles.map((c) => drawn(c, d))).toEqual([
      { left: 200, top: 520, ...d },
      { left: 860, top: 520, ...d },
      { left: 200, top: 560, ...d },
      { left: 860, top: 560, ...d },
    ]);
  });
});

describe("fullPanel", () => {
  it("covers the window's square corners with its round ones", () => {
    const radius = 33;
    const full = fullPanel(view, radius);
    // From the middle of the top left circle to the window's corner is less than the radius.
    expect(Math.hypot(full.left + radius, full.top + radius)).toBeLessThan(radius);
    expect(full.left + full.width - view.width).toBeCloseTo(-full.left);
    expect(full.top + full.height - view.height).toBeCloseTo(-full.top);
  });
});

describe("pictureIn", () => {
  it("fills the frame and keeps the picture's shape", () => {
    expect(pictureIn({ width: 100, height: 100 }, { width: 1280, height: 720 })).toEqual({ width: 1280 / 7.2, height: 100 });
    expect(pictureIn({ width: 300, height: 100 }, { width: 500, height: 500 })).toEqual({ width: 300, height: 300 });
  });
});

describe("centredOn", () => {
  it("moves centre onto centre", () => {
    const from = { left: 100, top: 100, width: 400, height: 200 };
    const to = { left: 0, top: 500, width: 48, height: 48 };
    expect(centredOn(from, to, 0.12)).toBe("translate(-276px, 324px) scale(0.12)");
  });
});
