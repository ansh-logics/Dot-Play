/** Where the pieces of the growing player go (growPlayer.ts). Only arithmetic, so it can be tested. */

export interface Size {
  width: number;
  height: number;
}

export interface Box extends Size {
  left: number;
  top: number;
}

/**
 * How far past the window the finished panel reaches, as a share of its corner radius: just
 * enough for its round corners to end up outside the window's square ones.
 */
const OVERSHOOT = 0.3;

/**
 * The transforms that draw a panel with round corners over `box`, without ever changing a size
 * or a clip: a tall band and a wide band (each laid out as big as the window and scaled), then
 * the four corner circles (laid out 2 × `radius` wide and only moved).
 */
export function panelTransforms(box: Box, radius: number, view: Size): string[] {
  const { left, top, width, height } = box;
  const band = (x: number, y: number, w: number, h: number) =>
    `translate(${x}px, ${y}px) scale(${w / view.width}, ${h / view.height})`;
  const circle = (x: number, y: number) => `translate(${x}px, ${y}px)`;
  const right = left + width - 2 * radius;
  const bottom = top + height - 2 * radius;
  return [
    band(left + radius, top, width - 2 * radius, height),
    band(left, top + radius, width, height - 2 * radius),
    circle(left, top),
    circle(right, top),
    circle(left, bottom),
    circle(right, bottom),
  ];
}

/** The panel once it fills the window. */
export function fullPanel(view: Size, radius: number): Box {
  const past = OVERSHOOT * radius;
  return { left: -past, top: -past, width: view.width + 2 * past, height: view.height + 2 * past };
}

/** How big a picture is drawn when it covers `frame` (object-fit: cover). */
export function pictureIn(frame: Size, natural: Size): Size {
  const scale = Math.max(frame.width / natural.width, frame.height / natural.height);
  return { width: natural.width * scale, height: natural.height * scale };
}

/** The transform that lays a box centred on `from` over `to`, at `scale`. */
export function centredOn(from: Box, to: Box, scale: number): string {
  const x = to.left + to.width / 2 - (from.left + from.width / 2);
  const y = to.top + to.height / 2 - (from.top + from.height / 2);
  return `translate(${x}px, ${y}px) scale(${scale})`;
}
