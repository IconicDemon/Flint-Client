/**
 * Still 3D shots for the Cosmetics tiles (1.0.9 v2, redesign-109 store-cosmetics-v2.md section 2): a cape on the studio
 * mannequin seen from behind (Store cards), the cape alone as a thick slab at three-quarters (wardrobe tiles, outfit
 * wells), drawn by skinview3d, the same renderer as YOUR PLAYER, never the CSS skin renderer.
 *
 * One shared, off-screen viewer draws every shot in turn (a page never holds more WebGL contexts than YOUR PLAYER's, the
 * pet tiles' and this one); each shot is kept as an object URL by its texture and framing, so a grid scrolled back or
 * opened again shows at once. Shots are made one at a time, newest request first, so the tiles on screen fill first.
 * Browser only.
 */
import { SkinViewer } from "skinview3d";
import { applyTrueColor } from "./trueColor";

export type ShotKind = "card" | "slab" | "hero";

/**
 * Camera per shot (yaw: 0 = facing you, 180 = back to you; elevation in degrees; skinview3d zoom). The spec's values, with
 * the body hidden and the cape hanging straight for the slab.
 */
const CAMERA: Record<ShotKind, { yaw: number; elev: number; zoom: number; slab?: boolean; lookY?: number }> = {
  card: { yaw: 152, elev: 10, zoom: 1.05 },
  hero: { yaw: 150, elev: 9, zoom: 1.0 },
  slab: { yaw: 145, elev: 12, zoom: 1.62, slab: true, lookY: -1 },
};
const FOV = 30;

/**
 * The studio mannequin (store-v2-assets/studio-mannequin-64.png): Flint's own neutral skin for Store shots, never Steve's.
 * Warm-grey head and hands, a charcoal suit with a lighter collar and cuffs, dark shoes, two small eyes and no mouth, with
 * a quiet per-pixel texture. Made here (64×64, classic arms), the same every time.
 */
export function mannequinSkin(): HTMLCanvasElement {
  const c = document.createElement("canvas");
  c.width = 64;
  c.height = 64;
  const g = c.getContext("2d")!;
  let seed = 7;
  const rnd = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
  const px = (x: number, y: number, hex: string, j = 0.022) => {
    const n = 1 + (rnd() - 0.5) * 2 * j;
    const r = parseInt(hex.slice(1, 3), 16);
    const gg = parseInt(hex.slice(3, 5), 16);
    const b = parseInt(hex.slice(5, 7), 16);
    g.fillStyle = `rgb(${Math.min(255, r * n) | 0},${Math.min(255, gg * n) | 0},${Math.min(255, b * n) | 0})`;
    g.fillRect(x, y, 1, 1);
  };
  // A box's six faces in Minecraft's skin layout: (u, v) its corner, w × h its front, d its depth.
  const fillBox = (u: number, v: number, w: number, h: number, d: number, f: (x: number, y: number, ry: number) => string) => {
    for (let y = v; y < v + d + h; y++)
      for (let x = u; x < u + 2 * (w + d); x++) {
        if (y < v + d && (x < u + d || x >= u + d + 2 * w)) continue;
        px(x, y, f(x - u, y - v, y >= v + d ? y - v - d : -1));
      }
  };
  const SKIN = "#8a8a93";
  const SUIT = "#4a4a52";
  const SUIT2 = "#404047";
  const SHOE = "#2b2b30";
  const TRIM = "#5c5c65";
  fillBox(0, 0, 8, 8, 8, () => SKIN);
  for (const [x, y] of [
    [9, 12],
    [10, 12],
    [13, 12],
    [14, 12],
  ])
    px(x, y, "#26262b", 0.01);
  fillBox(16, 16, 8, 12, 4, (_x, _y, ry) => (ry === 0 ? TRIM : ry > 9 ? SUIT2 : SUIT));
  const arm = (x: number, _y: number, ry: number) => (ry >= 9 ? SKIN : ry === 8 ? TRIM : ry === -1 ? (x >= 8 ? SKIN : SUIT) : SUIT);
  fillBox(40, 16, 4, 12, 4, arm);
  fillBox(32, 48, 4, 12, 4, arm);
  const leg = (x: number, _y: number, ry: number) => (ry >= 10 ? SHOE : ry === -1 ? (x >= 8 ? SHOE : SUIT2) : SUIT2);
  fillBox(0, 16, 4, 12, 4, leg);
  fillBox(16, 48, 4, 12, 4, leg);
  return c;
}

type Job = { key: string; kind: ShotKind; cape: string | null; skin: string | null; slim: boolean; width: number; height: number; tries: number; resolve: (url: string) => void; reject: (e: unknown) => void; wanted: number };

/** A shot that failed (most often a lost WebGL context, which would otherwise give an empty picture) is drawn again this often. */
const RETRIES = 2;

let viewer: { v: SkinViewer; canvas: HTMLCanvasElement; skinKey: string | null; capeKey: string | null } | null = null;
let broken = false;
const done = new Map<string, Promise<string>>();
const DONE_KEPT = 240;
const queue: Job[] = [];
/** Queued jobs by key: a tile that asks again for a shot already waiting shares it. */
const waiting = new Map<string, Job>();
/** Decoded skins and capes: a cape on twelve tiles is decoded once, not twelve times (review v4, P2-11). */
const decoded = new Map<string, Promise<HTMLImageElement>>();
const DECODED_KEPT = 48;
let running = false;

/** The browser took the shot context back (too many contexts, a GPU reset): what it draws is empty, so it is made again. */
function isLost(ctx: NonNullable<typeof viewer>): boolean {
  try {
    return ctx.v.renderer.getContext().isContextLost();
  } catch {
    return true;
  }
}

function dropViewer() {
  const old = viewer;
  viewer = null;
  try {
    old?.v.dispose();
  } catch {
    // already gone with its context
  }
}

function context() {
  if (viewer && isLost(viewer)) dropViewer();
  if (viewer || broken) return viewer;
  try {
    const canvas = document.createElement("canvas");
    const v = new SkinViewer({ canvas, width: 256, height: 256, pixelRatio: 1, preserveDrawingBuffer: true, renderPaused: true, enableControls: false });
    applyTrueColor(v);
    v.fxaaPass.enabled = false;
    v.background = null;
    v.renderer.setClearColor(0x000000, 0);
    v.animation = null;
    v.fov = FOV;
    viewer = { v, canvas, skinKey: null, capeKey: null };
  } catch {
    broken = true;
  }
  return viewer;
}

function image(src: string): Promise<HTMLImageElement> {
  const known = decoded.get(src);
  if (known) return known;
  const loading = loadImage(src);
  decoded.set(src, loading);
  loading.catch(() => decoded.delete(src));
  while (decoded.size > DECODED_KEPT) decoded.delete(decoded.keys().next().value as string);
  return loading;
}

function loadImage(src: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.crossOrigin = "anonymous";
    img.onload = () => resolve(img);
    img.onerror = () => reject(new Error("image"));
    img.src = src;
  });
}

async function draw(job: Job): Promise<string> {
  const ctx = context();
  if (!ctx) throw new Error("webgl");
  const { v, canvas } = ctx;
  const cam = CAMERA[job.kind];
  v.setSize(job.width, job.height);
  const skinKey = `${job.skin ?? "mannequin"}|${job.slim}`;
  if (ctx.skinKey !== skinKey) {
    await v.loadSkin(job.skin ? await image(job.skin) : mannequinSkin(), { model: job.slim ? "slim" : "default" });
    ctx.skinKey = skinKey;
  }
  // The same cape as the last shot (a row of one item's sizes) stays on the player: no second upload.
  const capeKey = job.cape ?? "none";
  if (ctx.capeKey !== capeKey) {
    if (job.cape) await v.loadCape(await image(job.cape), { backEquipment: "cape" });
    else v.loadCape(null);
    ctx.capeKey = capeKey;
  }
  v.zoom = cam.zoom;
  const p = v.playerObject;
  p.rotation.set(0, (cam.yaw * Math.PI) / 180, 0);
  p.skin.visible = !cam.slab;
  p.cape.rotation.x = cam.slab ? 0 : (10.8 * Math.PI) / 180;
  p.skin.leftArm.rotation.set(0, 0, 0.05);
  p.skin.rightArm.rotation.set(0, 0, -0.05);
  // Camera on a sphere around the player at skinview3d's own distance for this zoom, raised by the elevation.
  v.adjustCameraDistance();
  const d = v.camera.position.length();
  const el = (cam.elev * Math.PI) / 180;
  const ly = cam.lookY ?? 0;
  v.camera.position.set(0, Math.sin(el) * d + ly, Math.cos(el) * d);
  v.camera.lookAt(0, ly, 0);
  v.render();
  // A lost context renders nothing: never keep that empty picture as the item's shot.
  if (isLost(ctx)) {
    dropViewer();
    throw new Error("webgl lost");
  }
  const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, "image/png"));
  if (!blob) throw new Error("blob");
  return URL.createObjectURL(blob);
}

async function pump() {
  if (running) return;
  running = true;
  while (queue.length) {
    // Newest first: the tiles just scrolled into view.
    const job = queue.pop()!;
    waiting.delete(job.key);
    try {
      job.resolve(await draw(job));
    } catch (e) {
      // Drawn again after the others waiting (a new context by then), a couple of times, before the tile gives up.
      if (job.tries < RETRIES) {
        const again = { ...job, tries: job.tries + 1 };
        waiting.set(job.key, again);
        queue.unshift(again);
      } else job.reject(e);
    }
    // Lets the page breathe between shots.
    await new Promise((r) => setTimeout(r, 0));
  }
  running = false;
}

/**
 * A caller waits for a queued shot until its signal aborts (the tile left the page, or resized and asked for another
 * size). A shot nobody waits for any more is dropped before it is drawn: after a resize the queue draws the sizes the
 * tiles have now, not every size they passed through.
 */
function want(key: string, signal: AbortSignal | undefined) {
  const job = waiting.get(key);
  if (!job || !signal) {
    if (job) job.wanted = Infinity;
    return;
  }
  job.wanted += 1;
  signal.addEventListener(
    "abort",
    () => {
      job.wanted -= 1;
      if (job.wanted > 0 || waiting.get(key) !== job) return;
      waiting.delete(key);
      const at = queue.indexOf(job);
      if (at >= 0) queue.splice(at, 1);
      done.delete(key);
      job.reject(new DOMException("No longer wanted", "AbortError"));
    },
    { once: true },
  );
}

/**
 * A still shot of `cape` (a cape texture, Minecraft's 64×32 layout at any scale, as a data or blob URL) as `kind` frames it,
 * `width` × `height` device pixels, on a transparent background: an object URL, kept for the page's life (the newest 240).
 * `skin`: the player's own skin for try-on shots; null wears the studio mannequin (the Store). `cape` null: nothing on the back.
 */
export function studioShot(kind: ShotKind, cape: string | null, width: number, height: number, skin: string | null = null, slim = false, signal?: AbortSignal): Promise<string> {
  const w = Math.max(16, Math.round(width));
  const h = Math.max(16, Math.round(height));
  const key = `${kind}|${w}x${h}|${skin ? `${skin.length}:${skin.slice(-48)}` : "m"}|${slim}|${cape ? `${cape.length}:${cape.slice(-48)}:${cape.slice(0, 96)}` : "none"}`;
  const known = done.get(key);
  if (known) {
    done.delete(key);
    done.set(key, known);
    want(key, signal);
    return known;
  }
  const promise = new Promise<string>((resolve, reject) => {
    const job: Job = { key, kind, cape, skin, slim, width: w, height: h, tries: 0, resolve, reject, wanted: 0 };
    waiting.set(key, job);
    queue.push(job);
    void pump();
  });
  want(key, signal);
  done.set(key, promise);
  promise.catch(() => done.delete(key));
  while (done.size > DONE_KEPT) {
    const [oldKey, old] = done.entries().next().value as [string, Promise<string>];
    done.delete(oldKey);
    old.then((url) => URL.revokeObjectURL(url), () => {});
  }
  return promise;
}
