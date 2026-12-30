import { MOMENTS, RAISED, type Glyph, type Poured } from "./flow";
import { FACE } from "./lettering";
import { lifted, type Box, type Cover } from "./stage";

/**
 * Lets letters made of the cover flow into each other, on the graphics chip. For every letter it
 * knows how far each place is from the outline (a distance field, found by jump flooding), and
 * mixing two of these fields gives every form in between. All letters are poured into one
 * picture, where close ones run together like drops. They are poured for several moments at
 * once, as long as a camera's shutter would be open: what moves meanwhile is blurred. It draws
 * on its own canvas, right under the picture.
 */

/** What the poured letters look like. Lengths are in units of the picture. */
export interface Look {
  /** How much of the soft, rounded outline a letter has, by how far it is on its way. */
  soft: (e: number) => number;
  /** Letters closer than about this run together. */
  goo: number;
  /** How much fatter they are, how far their edge wobbles, and how long the waves are. */
  fat: number;
  wobble: number;
  wave: number;
  time: number;
  /** How much the dark parts of the cover are lifted, so a dark cover still shows on black. */
  lift: number;
}

export interface Melter {
  resize: (width: number, height: number, W: number, H: number) => void;
  /** Gets the cover and letters ready before they are needed, at most one a picture. */
  prepare: (cover: Cover, letters: readonly Glyph[]) => void;
  /** Paints the cover, cut out by the letters, on black. False when that isn't possible. */
  paint: (cover: Cover, place: (picture: HTMLCanvasElement) => Box, letters: Poured[], look: Look) => boolean;
  stop: () => void;
}

/** Points a letter's field has for its size, and how much finer the letter is painted for it. */
const POINTS = 192;
const FINE = 2;
/** The longest field: joined scripts make a letter of a whole word. */
const LONGEST = 1400;
/** What a field covers around the letter's baseline and beside its width, for a size of 1. */
const [ABOVE, BELOW, BESIDE] = [1.2, 0.5, 0.2];
/** Units per point of the picture the letters are poured into. */
const CELL = 2;
/** There are this many of them, with four moments in each: together all `MOMENTS`. */
const POOLS = [0, 1, 2, 3];
const KEEP_FIELDS = 96;
const KEEP_COVERS = 3;

const HEAD = "#version 300 es\nprecision highp float; precision highp int; precision highp sampler2D;\n";
const WHOLE = "#version 300 es\nvoid main() { gl_Position = vec4(vec2((gl_VertexID << 1) & 2, gl_VertexID & 2) * 2. - 1., 0., 1.); }";

/** How much of a point the shape covers, and which way the shape is from there (asked all around, so every slope is right). */
const COVERS = `uniform sampler2D ink; uniform vec2 size;
float at(vec2 p) { return texture(ink, p / size).a; }
vec2 way(vec2 p) {
  vec2 n = vec2(0);
  for (int i = 0; i < 16; i++) { float turn = float(i) * .3926991; vec2 d = vec2(cos(turn), sin(turn)); n += d * at(p + 1.5 * d); }
  float far = length(n); return far > 0. ? n / far : n;
}
`;

/**
 * At the outline: the way to it, as exactly as the grey of its smoothed edge tells. That makes
 * the field much finer than its points. (`off`: how far the middle of a point is from a straight
 * edge that covers `a` of it, after Gustavson.)
 */
const SEED = `${COVERS}out vec4 o;
float off(vec2 n, float a) {
  n = abs(n); if (n.x < n.y) n = n.yx;
  if (n.y < 1e-3) return .5 - a;
  float corner = .5 * n.y / n.x;
  if (a < corner) return .5 * (n.x + n.y) - sqrt(2. * n.x * n.y * a);
  if (a < 1. - corner) return (.5 - a) * n.x;
  return sqrt(2. * n.x * n.y * (1. - a)) - .5 * (n.x + n.y);
}
void main() {
  vec2 p = gl_FragCoord.xy, x = vec2(1, 0), y = vec2(0, 1); float a = at(p);
  float jump = max(max(abs(at(p - x) - a), abs(at(p + x) - a)), max(abs(at(p - y) - a), abs(at(p + y) - a)));
  if ((a < .004 || a > .996) && jump < .996) { o = vec4(1e4); return; }
  vec2 n = way(p);
  o = vec4(n * off(n, a), 0., 0.);
}`;

/** One round of jump flooding: everyone asks around, a step further than they know. */
const FLOOD = `uniform sampler2D near; uniform int stride; out vec4 o;
void main() {
  ivec2 c = ivec2(gl_FragCoord.xy), size = textureSize(near, 0); vec2 best = vec2(1e4); float least = 1e9;
  for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
    ivec2 way = ivec2(x, y) * stride, p = c + way;
    if (any(lessThan(p, ivec2(0))) || any(greaterThanEqual(p, size))) continue;
    vec2 d = texelFetch(near, p, 0).rg;
    if (d.x > 5e3) continue;
    d += vec2(way); float far = dot(d, d);
    if (far < least) { least = far; best = d; }
  }
  o = vec4(best, 0., 0.);
}`;

/** The distance, less than 0 inside. Close to the outline it is taken to the line, not to the nearest known spot on it. */
const MEASURE = `${COVERS}uniform sampler2D near; uniform float cell; out vec4 o;
void main() {
  vec2 p = gl_FragCoord.xy, d = texelFetch(near, ivec2(p), 0).rg; float far = length(d), f = at(p) > .5 ? -far : far;
  if (far < 2.) f = mix(dot(d, way(p + d)), f, smoothstep(.8, 2., far));
  o = vec4(vec2(f * cell), 0., 0.);
}`;

/** Keeps the field in red and softens the copy in green. */
const SOFTEN = `uniform sampler2D field; uniform ivec2 way; out vec4 o;
void main() {
  ivec2 c = ivec2(gl_FragCoord.xy), last = textureSize(field, 0) - 1; float sum = 0., all = 0.;
  for (int i = -12; i <= 12; i++) {
    float w = exp(-float(i * i) / 45.);
    sum += w * texelFetch(field, clamp(c + way * i * 2, ivec2(0), last), 0).g; all += w;
  }
  o = vec4(texelFetch(field, c, 0).r, sum / all, 0., 0.);
}`;

const AREA = `#version 300 es
uniform vec4 area; uniform vec2 extent; out highp vec2 p;
void main() { p = mix(area.xy, area.zw, vec2(gl_VertexID & 1, gl_VertexID >> 1)); gl_Position = vec4(p / extent * 2. - 1., 0., 1.); }`;

/**
 * One letter on its way into another, at sixteen moments. What is written adds up over all
 * letters: the logarithm of the sum is a distance again, in which close letters have run together.
 */
const POUR = `uniform sampler2D from, to; uniform vec4 fromFrame, toFrame, box[${MOMENTS}], how[${MOMENTS}]; uniform vec2 widths, drops; uniform float soft, goo;
in vec2 p; layout(location = 0) out vec4 a; layout(location = 1) out vec4 b; layout(location = 2) out vec4 c; layout(location = 3) out vec4 d;
float drop(vec2 q) { return distance(q, vec2(0., -${RAISED})) - .5; }
float letter(sampler2D field, vec4 frame, vec2 q) {
  vec2 near = clamp(q, frame.xy, frame.zw), f = texture(field, (near - frame.xy) / (frame.zw - frame.xy)).rg;
  return mix(f.r, f.g, soft) + distance(q, near);
}
float pour(int i) {
  vec2 q = (p - box[i].xy) / box[i].zw; vec3 h = how[i].xyz;
  float a = drops.x > 0. ? drop(q) : letter(from, fromFrame, vec2(q.x * widths.x, q.y));
  float b = drops.y > 0. ? drop(q) : letter(to, toFrame, vec2(q.x * widths.y, q.y));
  float d = mix(mix(a, b, h.x), drop(q), h.y);
  return h.z * exp(clamp(-d * box[i].w / goo, -12., 8.));
}
vec4 four(int i) { return vec4(pour(i), pour(i + 1), pour(i + 2), pour(i + 3)); }
void main() { a = four(0); b = four(4); c = four(8); d = four(12); }`;

/** `spent`: the part of the time between two moments that a place was inside, if the edge moved evenly. */
const SHOW = `uniform sampler2D pool0, pool1, pool2, pool3, cover, under; uniform vec4 box, underBox;
uniform vec2 extent; uniform vec3 least; uniform float px, height, goo, fat, wobble, wave, time, fade; out vec4 o;
float one;
vec4 far(sampler2D pool, vec2 p) { return -goo * log(max(texture(pool, p / extent), 1e-7)); }
vec4 spent(vec4 a, vec4 b) { return clamp(.5 - .5 * (a + b) / max(abs(a - b), one), 0., 1.); }
void main() {
  vec2 p = vec2(gl_FragCoord.x, height - gl_FragCoord.y) / px;
  float grown = wobble * sin(p.x * 6.28 / wave + time * 7.) * cos(p.y * 7.5 / wave - time * 6.) - fat;
  vec4 a = far(pool0, p) + grown, b = far(pool1, p) + grown, c = far(pool2, p) + grown, d = far(pool3, p) + grown;
  one = max(length(vec2(dFdx(d.w), dFdy(d.w))), 1e-4);
  float edge = (dot(spent(a, vec4(a.yzw, b.x)) + spent(b, vec4(b.yzw, c.x)) + spent(c, vec4(c.yzw, d.x)), vec4(1)) + dot(spent(d, d.yzww).xyz, vec3(1))) / 15.;
  vec3 ink = texture(cover, (p - box.xy) / box.zw).rgb;
  if (fade < 1.) ink = mix(texture(under, (p - underBox.xy) / underBox.zw).rgb, ink, fade);
  o = vec4(mix(vec3(5., 5., 6.) / 255., max(ink, least), edge), 1.);
}`;

type Uniforms = Record<string, WebGLUniformLocation | null>;

function build(gl: WebGL2RenderingContext) {
  // Fields hold more than eight bits; without this the chip can't write them.
  if (!gl.getExtension("EXT_color_buffer_float") && !gl.getExtension("EXT_color_buffer_half_float")) return null;
  const program = (fragment: string, vertex = WHOLE) => {
    const made = gl.createProgram();
    for (const [type, source] of [
      [gl.VERTEX_SHADER, vertex],
      [gl.FRAGMENT_SHADER, HEAD + fragment],
    ] as const) {
      const shader = gl.createShader(type);
      if (!shader) return null;
      gl.shaderSource(shader, source);
      gl.compileShader(shader);
      gl.attachShader(made, shader);
      gl.deleteShader(shader);
    }
    gl.linkProgram(made);
    if (!gl.getProgramParameter(made, gl.LINK_STATUS)) return null;
    const uniforms: Uniforms = {};
    for (let i = 0; i < (gl.getProgramParameter(made, gl.ACTIVE_UNIFORMS) as number); i++) {
      const info = gl.getActiveUniform(made, i);
      if (info) uniforms[info.name.replace("[0]", "")] = gl.getUniformLocation(made, info.name);
    }
    return { made, uniforms };
  };
  gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, true);
  gl.blendFunc(gl.ONE, gl.ONE);
  const seed = program(SEED);
  const flood = program(FLOOD);
  const measure = program(MEASURE);
  const soften = program(SOFTEN);
  const pour = program(POUR, AREA);
  const show = program(SHOW);
  gl.bindVertexArray(gl.createVertexArray());
  const [target, basin] = [gl.createFramebuffer(), gl.createFramebuffer()];
  gl.bindFramebuffer(gl.FRAMEBUFFER, basin);
  gl.drawBuffers(POOLS.map((i) => gl.COLOR_ATTACHMENT0 + i));
  gl.bindFramebuffer(gl.FRAMEBUFFER, null);
  return seed && flood && measure && soften && pour && show ? { seed, flood, measure, soften, pour, show, target, basin } : null;
}

/** What a letter's field covers: left, top, right, bottom, for a size of 1. */
const frameOf = ({ width }: { width: number }) => [-width / 2 - BESIDE, -ABOVE, width / 2 + BESIDE, BELOW] as const;

export function createMelter(canvas: HTMLCanvasElement): Melter | null {
  const context = canvas.getContext("webgl2", { alpha: false, antialias: false, depth: false, stencil: false });
  if (!context) return null;
  const gl = context;
  let parts = build(gl);
  if (!parts) return null;

  let [W, H, NX, NY] = [0, 0, 0, 0];
  const fields = new Map<string, WebGLTexture>();
  const covers = new Map<HTMLCanvasElement, WebGLTexture>();
  let pool: WebGLTexture[] = [];
  const sheet = document.createElement("canvas").getContext("2d", { willReadFrequently: true });

  const onLost = (event: Event) => {
    event.preventDefault();
    parts = null;
    fields.clear();
    covers.clear();
    pool = [];
  };
  const onRestored = () => {
    parts = build(gl);
  };
  canvas.addEventListener("webglcontextlost", onLost);
  canvas.addEventListener("webglcontextrestored", onRestored);

  const bind = (unit: number, texture: WebGLTexture, at: WebGLUniformLocation | null) => {
    gl.activeTexture(gl.TEXTURE0 + unit);
    gl.bindTexture(gl.TEXTURE_2D, texture);
    gl.uniform1i(at, unit);
  };
  const texture = () => {
    const made = gl.createTexture();
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, made);
    for (const [name, value] of [
      [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE],
      [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE],
      [gl.TEXTURE_MAG_FILTER, gl.LINEAR],
      [gl.TEXTURE_MIN_FILTER, gl.LINEAR],
    ]) gl.texParameteri(gl.TEXTURE_2D, name, value);
    return made;
  };
  /** Runs the current program over every point of a field. */
  const fill = (into: WebGLTexture) => {
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, into, 0);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
  };
  const keyOf = ({ weight, text }: Glyph) => `${weight} ${text}`;

  function fieldOf(glyph: Glyph): WebGLTexture | null {
    const key = keyOf(glyph);
    const known = fields.get(key);
    if (known) {
      fields.delete(key);
      fields.set(key, known);
      return known;
    }
    if (!parts || !sheet) return null;
    const { seed, flood, measure, soften, target } = parts;
    const [left, top, right, bottom] = frameOf(glyph);
    const points = Math.min(POINTS, LONGEST / (right - left));
    const [nx, ny] = [Math.ceil((right - left) * points), Math.ceil((bottom - top) * points)];
    sheet.canvas.width = nx * FINE;
    sheet.canvas.height = ny * FINE;
    // The canvas is a whole number of points: the letter is stretched by less than one of them.
    sheet.setTransform((nx * FINE) / (right - left), 0, 0, (ny * FINE) / (bottom - top), 0, 0);
    sheet.translate(-left, -top);
    sheet.scale(1 / 100, 1 / 100);
    sheet.font = `${glyph.weight} 100px ${FACE}`;
    sheet.textAlign = "center";
    sheet.fillStyle = "#fff";
    sheet.fillText(glyph.text, 0, 0);
    const ink = texture();
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, sheet.canvas);
    const [field, ...work] = [0, 1, 2].map(() => {
      const made = texture();
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RG16F, nx, ny, 0, gl.RG, gl.HALF_FLOAT, null);
      return made;
    });
    let [a, b] = work;

    gl.bindFramebuffer(gl.FRAMEBUFFER, target);
    gl.viewport(0, 0, nx, ny);
    gl.useProgram(seed.made);
    bind(0, ink, seed.uniforms.ink);
    gl.uniform2f(seed.uniforms.size, nx, ny);
    fill(a);
    gl.useProgram(flood.made);
    for (let stride = 2 ** Math.floor(Math.log2(Math.max(nx, ny) - 1)); stride >= 1; stride /= 2) {
      bind(0, a, flood.uniforms.near);
      gl.uniform1i(flood.uniforms.stride, stride);
      fill(b);
      [a, b] = [b, a];
    }
    gl.useProgram(measure.made);
    bind(0, a, measure.uniforms.near);
    bind(1, ink, measure.uniforms.ink);
    gl.uniform2f(measure.uniforms.size, nx, ny);
    gl.uniform1f(measure.uniforms.cell, 1 / points);
    fill(b);
    gl.useProgram(soften.made);
    bind(0, b, soften.uniforms.field);
    gl.uniform2i(soften.uniforms.way, 1, 0);
    fill(a);
    bind(0, a, soften.uniforms.field);
    gl.uniform2i(soften.uniforms.way, 0, 1);
    fill(field);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    for (const used of [ink, ...work]) gl.deleteTexture(used);

    fields.set(key, field);
    for (const [old, made] of fields) {
      if (fields.size <= KEEP_FIELDS) break;
      gl.deleteTexture(made);
      fields.delete(old);
    }
    return field;
  }

  function coverOf(picture: HTMLCanvasElement): WebGLTexture {
    const known = covers.get(picture);
    if (known) return known;
    const made = texture();
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, picture);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
    gl.generateMipmap(gl.TEXTURE_2D);
    covers.set(picture, made);
    for (const [old, gone] of covers) {
      if (covers.size <= KEEP_COVERS) break;
      gl.deleteTexture(gone);
      covers.delete(old);
    }
    return made;
  }

  /** Null for a picture the browser doesn't let us read. */
  const tryCover = (picture: HTMLCanvasElement) => {
    try {
      return coverOf(picture);
    } catch {
      return null;
    }
  };

  /** The pictures the letters are poured into. */
  const poolOf = () => {
    if (!pool.length) {
      pool = POOLS.map(() => {
        const made = texture();
        gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA16F, NX, NY, 0, gl.RGBA, gl.HALF_FLOAT, null);
        return made;
      });
      gl.bindFramebuffer(gl.FRAMEBUFFER, parts?.basin ?? null);
      pool.forEach((made, i) => gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0 + i, gl.TEXTURE_2D, made, 0));
      gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    }
    return pool;
  };

  return {
    resize(width, height, w, h) {
      canvas.width = width;
      canvas.height = height;
      [W, H] = [w, h];
      const [nx, ny] = [Math.ceil(W / CELL), Math.ceil(H / CELL)];
      if (nx === NX && ny === NY) return;
      [NX, NY] = [nx, ny];
      for (const old of pool) gl.deleteTexture(old);
      pool = [];
    },
    prepare(cover, letters) {
      if (!parts || !cover.readable) return;
      if (!covers.has(cover.image)) tryCover(cover.image);
      else {
        const next = letters.find((letter) => !fields.has(keyOf(letter)));
        if (next) fieldOf(next);
      }
    },
    paint(cover, place, letters, { soft, goo, fat, wobble, wave, time, lift }) {
      if (!parts || !cover.readable) return false;
      const image = tryCover(cover.image);
      const under = cover.under && cover.fade < 1 ? tryCover(cover.under) : image;
      if (!image || !under) return false;
      // A drop has no field and needs none: anything the chip may read stands in for it.
      const ready = letters.map(({ from, to }) => [from ? fieldOf(from) : image, to ? fieldOf(to) : image] as const);
      if (ready.some(([a, b]) => !a || !b)) return false;
      const pools = poolOf();
      const extent = [NX * CELL, NY * CELL] as const;

      const { pour, show, basin } = parts;
      // What is this far away changes nothing any more.
      const rim = fat + Math.abs(wobble) + 5 * goo;
      const all = [Infinity, Infinity, -Infinity, -Infinity];
      gl.bindFramebuffer(gl.FRAMEBUFFER, basin);
      gl.viewport(0, 0, NX, NY);
      gl.clearColor(0, 0, 0, 0);
      gl.clear(gl.COLOR_BUFFER_BIT);
      gl.enable(gl.BLEND);
      gl.useProgram(pour.made);
      gl.uniform2f(pour.uniforms.extent, ...extent);
      gl.uniform1f(pour.uniforms.goo, goo);
      letters.forEach(({ from, to, box, how, e, area }, i) => {
        const [a, b] = ready[i];
        if (!a || !b) return;
        bind(0, a, pour.uniforms.from);
        bind(1, b, pour.uniforms.to);
        gl.uniform4f(pour.uniforms.fromFrame, ...frameOf(from ?? { width: 1 }));
        gl.uniform4f(pour.uniforms.toFrame, ...frameOf(to ?? { width: 1 }));
        gl.uniform2f(pour.uniforms.widths, from?.width ?? 1, to?.width ?? 1);
        gl.uniform2f(pour.uniforms.drops, from ? 0 : 1, to ? 0 : 1);
        gl.uniform4fv(pour.uniforms.box, box);
        gl.uniform4fv(pour.uniforms.how, how);
        gl.uniform1f(pour.uniforms.soft, soft(e));
        const reach = [area[0] - rim, area[1] - rim, area[2] + rim, area[3] + rim] as const;
        gl.uniform4f(pour.uniforms.area, ...reach);
        gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
        reach.forEach((v, n) => (all[n] = n < 2 ? Math.min(all[n], v) : Math.max(all[n], v)));
      });
      gl.disable(gl.BLEND);
      gl.bindFramebuffer(gl.FRAMEBUFFER, null);

      const px = canvas.width / W;
      gl.viewport(0, 0, canvas.width, canvas.height);
      gl.clearColor(5 / 255, 5 / 255, 6 / 255, 1);
      gl.clear(gl.COLOR_BUFFER_BIT);
      // Everything else stays black.
      const [left, top] = [Math.max(0, Math.floor(all[0] * px)), Math.max(0, Math.floor(all[1] * px))];
      const [right, bottom] = [Math.min(canvas.width, Math.ceil(all[2] * px)), Math.min(canvas.height, Math.ceil(all[3] * px))];
      if (right <= left || bottom <= top) return true;
      gl.enable(gl.SCISSOR_TEST);
      gl.scissor(left, canvas.height - bottom, right - left, bottom - top);
      gl.useProgram(show.made);
      const { uniforms } = show;
      pools.forEach((one, i) => bind(i, one, uniforms[`pool${i}`]));
      bind(4, image, uniforms.cover);
      bind(5, under, uniforms.under);
      gl.uniform4f(uniforms.box, ...place(cover.image));
      gl.uniform4f(uniforms.underBox, ...place(cover.under ?? cover.image));
      gl.uniform2f(uniforms.extent, ...extent);
      gl.uniform3fv(uniforms.least, lifted(cover.accent, lift).map((v) => v / 255));
      const values = { px, height: canvas.height, goo, fat, wobble, wave, time, fade: cover.under ? cover.fade : 1 };
      for (const [name, value] of Object.entries(values)) gl.uniform1f(uniforms[name], value);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
      gl.disable(gl.SCISSOR_TEST);
      return true;
    },
    stop() {
      canvas.removeEventListener("webglcontextlost", onLost);
      canvas.removeEventListener("webglcontextrestored", onRestored);
      for (const made of [...fields.values(), ...covers.values(), ...pool]) gl.deleteTexture(made);
      fields.clear();
      covers.clear();
      pool = [];
    },
  };
}
