/**
 * Animated Flint Store capes: the timing and layout the launcher's previews play them by. The manifest is the Store's
 * `asset.animation` (Store docs/LAUNCHER-API.md "Animated capes"), checked in Rust (src-tauri/src/store/anim.rs) and handed
 * over without strip addresses or hashes; the strips themselves come checked from `api.storeCapeStrip`.
 *
 * - A frame is the cape region of Minecraft's 64×32 cape texture (the 22×17 atlas) at `scale` pixels per unit. Previews draw
 *   it at the top left of a 64×32-per-unit texture, so the cape's UVs (normalized to 64×32) stay right at any scale.
 * - Timing is the wall clock's, exactly as in the game (game-runtime `CapeAnimation.frameAt`): frame `f` shows for
 *   `durationsMs[f]`, the loop starts at `epochMs % durationMs`, so the launcher and every game show the same frame.
 *
 * Pure: no DOM, so the Node tests run it.
 */

/** As `store_inventory` hands it over (camelCase; no strip addresses or hashes). */
export type CapeAnimation = {
  /** Pixels per atlas unit: 4, 8, 16 or 32 (HD). */
  scale: number;
  /** One frame: 22 × scale by 17 × scale pixels. */
  width: number;
  height: number;
  frameCount: number;
  durationsMs: number[];
  /** One loop: the durations' sum. */
  durationMs: number;
  framesPerStrip: number;
  strips: { frames: number }[];
  /**
   * The Store's lighter copy: the same frames and timing at a smaller scale (an HD cape's ~28 MB of strips are ~3 MB
   * there). Its strips come with `preview: true`. Absent when the Store made none.
   */
  preview?: CapeAnimation | null;
};

/**
 * The Store's 16 px-per-unit copy of an HD animation (owner round 13, Store 1.0.5): what a preview draws anyway (previews
 * never draw more than 16 px per unit: HD strips were decoded and halved), for about a quarter of the bytes. Only exactly
 * 16 (older copies at 8 are too small for YOUR PLAYER: owner round 8), with every frame; else null (the full strips).
 */
export function stagePreviewOf(a: CapeAnimation): CapeAnimation | null {
  const p = previewOf(a);
  return p && p.scale === MAX_PREVIEW_SCALE && a.scale > MAX_PREVIEW_SCALE ? p : null;
}

/** The animation's lighter copy, when it has a playable one. */
export function previewOf(a: CapeAnimation): CapeAnimation | null {
  const p = a.preview;
  return p && p.scale < a.scale && isPlayable(p) && p.frameCount === a.frameCount ? p : null;
}

export const ATLAS = { width: 22, height: 17 } as const;
/** Previews never draw more than 16 px per unit (a 1024×512 texture): HD frames are halved, as the Store's pages do. */
export const MAX_PREVIEW_SCALE = 16;

/** Whether `a` is a manifest this player can play: the Rust side checked it; this only guards the shapes the code relies on. */
export function isPlayable(a: CapeAnimation | null | undefined): a is CapeAnimation {
  if (!a || ![4, 8, 16, 32].includes(a.scale) || a.width !== ATLAS.width * a.scale || a.height !== ATLAS.height * a.scale) return false;
  if (!Array.isArray(a.durationsMs) || a.durationsMs.length !== a.frameCount || a.frameCount < 2) return false;
  if (!a.durationsMs.every((d) => Number.isInteger(d) && d > 0) || a.durationsMs.reduce((s, d) => s + d, 0) !== a.durationMs) return false;
  if (!(a.framesPerStrip >= 1) || !Array.isArray(a.strips) || a.strips.length !== Math.ceil(a.frameCount / a.framesPerStrip)) return false;
  return a.strips.every((s, i) => s.frames === Math.min(a.framesPerStrip, a.frameCount - i * a.framesPerStrip));
}

/** `ends[f]`: when frame `f` ends, in ms from the loop's start (exclusive); the last is the loop. Cached per manifest. */
const endsCache = new WeakMap<CapeAnimation, number[]>();
function ends(a: CapeAnimation): number[] {
  let e = endsCache.get(a);
  if (!e) {
    let sum = 0;
    e = a.durationsMs.map((d) => (sum += d));
    endsCache.set(a, e);
  }
  return e;
}

const floorMod = (x: number, m: number) => ((x % m) + m) % m;

/** The frame shown at `epochMs` (wall clock): a binary search over the frames' end times. */
export function frameAt(a: CapeAnimation, epochMs: number): number {
  const e = ends(a);
  const t = floorMod(Math.floor(epochMs), a.durationMs);
  let lo = 0;
  let hi = e.length - 1;
  while (lo < hi) {
    const mid = (lo + hi) >>> 1;
    if (e[mid] > t) hi = mid;
    else lo = mid + 1;
  }
  return lo;
}

/** Milliseconds from `epochMs` until the frame changes (at least 1). */
export function untilNextFrame(a: CapeAnimation, epochMs: number): number {
  const e = ends(a);
  const t = floorMod(Math.floor(epochMs), a.durationMs);
  return Math.max(1, e[frameAt(a, epochMs)] - t);
}

/** Where frame `f` is: strip `strip`, rows `y`..`y + height` of it (in the strip's own pixels). */
export function framePlace(a: CapeAnimation, f: number): { strip: number; y: number } {
  return { strip: Math.floor(f / a.framesPerStrip), y: (f % a.framesPerStrip) * a.height };
}

/** Pixels per unit a preview draws at: the animation's, at most 16. */
export const previewScale = (a: Pick<CapeAnimation, "scale">) => Math.min(a.scale, MAX_PREVIEW_SCALE);

/** The cape texture a preview draws frames into: 64×32 per unit (at most 1024×512); the atlas sits at its top left. */
export function textureSize(a: Pick<CapeAnimation, "scale">): { width: number; height: number } {
  const s = previewScale(a);
  return { width: 64 * s, height: 32 * s };
}

/** Whether strips are decoded at half size (HD, 32 px per unit): an HD 120-frame cape is then ~46 MB as RGBA, not 184. */
export const decodesHalved = (a: Pick<CapeAnimation, "scale">) => a.scale > MAX_PREVIEW_SCALE;

/**
 * Whether YOUR PLAYER (the big stage) plays this animation's full strips too, at their own 32 px per unit, once they are all in
 * (bug 8, 1.0.9: its 16 px-per-unit copy, magnified two to three times on the stage's canvas, was the soft cape the owner saw).
 * The 16 px set plays first (a quarter of the bytes, shared with the tiles), then the sharp one takes over. Development builds
 * with VITE_QA_HALF_STAGE=1 keep 1.0.8's half-resolution stage, for QA's before/after.
 */
export function playsSharp(a: Pick<CapeAnimation, "scale">): boolean {
  if ((import.meta as { env?: Record<string, string | undefined> }).env?.VITE_QA_HALF_STAGE === "1") return false;
  return a.scale > MAX_PREVIEW_SCALE;
}

/** Pixels per unit a set of strips draws at: the animation's, or half of it for strips decoded halved (`stripWidth`: a strip's). */
export const drawnScale = (a: Pick<CapeAnimation, "scale" | "width">, stripWidth: number) => (a.scale * stripWidth) / a.width;

/**
 * Device pixels per model unit (one texel of a 64×32 cape texture) that a camera of vertical field of view `fovDegrees` draws
 * at `distance`, on a canvas `deviceHeight` device pixels tall (a skinview3d viewer: the player stands at the origin).
 */
export function pixelsPerUnit(deviceHeight: number, fovDegrees: number, distance: number): number {
  if (!(deviceHeight > 0 && fovDegrees > 0 && distance > 0)) return 0;
  return deviceHeight / (2 * Math.tan((fovDegrees * Math.PI) / 360) * distance);
}

/**
 * Whether a launcher preview drawing a cape at `pxPerUnit` device pixels per unit plays an HD cape's full set (bug 8, 1.0.9):
 * once the Store's 16 px-per-unit copy would be magnified past one device pixel per texel. Home's character on a tall
 * window, the Skins page zoomed in (lib/capeTexture.ts `createCapeDriver`'s `onSharpWanted`); YOUR PLAYER always.
 */
export const wantsSharpSet = (pxPerUnit: number) => pxPerUnit > MAX_PREVIEW_SCALE;

/**
 * Points `t` (a strip of `n` frames) at its frame `local`: the cape's UV (u, v) over the 64×32 texture, the 22×17 atlas at
 * its top left (v = 1 at the top), lands on that frame of the strip (v' = 0 at the strip's top, as it isn't flipped).
 */
export function aimStrip(t: { offset: { set(x: number, y: number): void }; repeat: { set(x: number, y: number): void } }, local: number, n: number) {
  t.repeat.set(64 / 22, -32 / (17 * n));
  t.offset.set(0, (17 * local + 32) / (17 * n));
}

// ---------- streaming: frames shown while the rest still load (owner round 13) ----------

/** How far ahead of the wall clock a strip load starts: about one strip's fetch and decode, so it is in when its frames are due. */
export const LOAD_LEAD_MS = 250;

/**
 * The order strips load in (owner round 13: a cape moves within a second): from the strip the wall clock will show `leadMs` from
 * `epochMs` onwards, wrapping around, so the frames come in the order they are played and the first strip in is the one due.
 */
export function playOrder(a: Pick<CapeAnimation, "durationsMs" | "durationMs" | "framesPerStrip" | "strips">, epochMs: number, leadMs = LOAD_LEAD_MS): number[] {
  const n = a.strips.length;
  const first = Math.floor(frameAt(a as CapeAnimation, epochMs + leadMs) / a.framesPerStrip) % n;
  return Array.from({ length: n }, (_, k) => (first + k) % n);
}

/**
 * The frame to show for frame `f` while only some are in (`has(g)`): `f` itself, else the nearest one before it in loop order
 * (wrapping), so a cape still loading holds its latest frame rather than jumping; -1 when none is in.
 */
export function heldFrame(frameCount: number, f: number, has: (g: number) => boolean): number {
  for (let k = 0; k < frameCount; k++) {
    const g = (((f - k) % frameCount) + frameCount) % frameCount;
    if (has(g)) return g;
  }
  return -1;
}

/**
 * A strip's image type from its first bytes: the Store's lossless WebP strips (Store 1.0.5+, fetched first when it lists
 * them: src-tauri store/anim.rs) or its PNG ones. WebView2 decodes both.
 */
export function stripType(bytes: ArrayBuffer): "image/webp" | "image/png" {
  const head = new Uint8Array(bytes, 0, Math.min(12, bytes.byteLength));
  const ascii = (from: number, text: string) => [...text].every((c, i) => head[from + i] === c.charCodeAt(0));
  return head.length >= 12 && ascii(0, "RIFF") && ascii(8, "WEBP") ? "image/webp" : "image/png";
}
