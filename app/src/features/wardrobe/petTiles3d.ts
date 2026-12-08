/**
 * Pets alive in their tiles. One shared, off-screen three.js renderer draws every pet tile on screen in turn (a page
 * never holds more WebGL contexts than YOUR PLAYER's and this one): the pet hovers, sways a little and plays its own
 * texture frames on the wall clock, about 30 times a second, on the thumbnails' clock (capeFrames.ts `onThumbnailTick`),
 * so it stops with the window hidden, behind another or idle for a minute. A tile off screen isn't drawn.
 */
import { AmbientLight, DirectionalLight, Group, PerspectiveCamera, Scene, Vector2, WebGLRenderer, type Texture } from "three";
import { buildFree, frameDurations, modelTexture, showFrame, type FreeModel } from "../../lib/bedrockModel";
import { onThumbnailTick } from "../store/capeFrames";
import type { PreviewModel } from "../store/StorePreview";

const FOV = 30;
/** The pet turned three-quarters toward the camera, swaying this far either way over one sway. */
const YAW = 0.5;
const SWAY = { amp: 0.42, ms: 7000 };
/** Its hover: a share of its height up and down, over one bob. */
const BOB = { amp: 0.05, ms: 2400 };
const FRAME_MS = 1000 / 30;
/** The largest tile drawn (device pixels a side): enough for a 4K tile, cheap to draw. */
const MAX_SIDE = 512;

type Built = { model: PreviewModel; pivot: Group; free: FreeModel; texture: Texture | null; durations: number[]; loop: number; half: { x: number; y: number }; users: number };
type Tile = { canvas: HTMLCanvasElement; ctx: CanvasRenderingContext2D | null; built: Built; phase: number; visible: boolean; ready: () => void; shown: boolean };

let gl: { renderer: WebGLRenderer; scene: Scene; camera: PerspectiveCamera; stage: Group } | null = null;
let failed = false;
const builts = new Map<string, Built>();
const tiles = new Set<Tile>();
let stopTick: (() => void) | null = null;
let lastAt = 0;
let idleTimer = 0;

function context() {
  if (gl || failed) return gl;
  try {
    const renderer = new WebGLRenderer({ alpha: true, antialias: true, powerPreference: "low-power" });
    // No per-shader error read-back (it waits on each compile; see lib/trueColor.ts).
    renderer.debug.checkShaderErrors = false;
    // The same colour rules as the 3D preview (lib/trueColor.ts): textures exactly as painted.
    renderer.outputColorSpace = "srgb-linear" as typeof renderer.outputColorSpace;
    renderer.setClearColor(0x000000, 0);
    const scene = new Scene();
    const ambient = new AmbientLight(0xffffff, Math.PI * 0.85);
    const key = new DirectionalLight(0xffffff, (Math.PI * 0.15) / 0.87);
    key.position.set(-0.35, 0.45, 1);
    const camera = new PerspectiveCamera(FOV, 1, 1, 400);
    camera.position.set(0, 0, 60);
    camera.lookAt(0, 0, 0);
    const stage = new Group();
    scene.add(ambient, key, stage);
    gl = { renderer, scene, camera, stage };
  } catch {
    failed = true;
  }
  return gl;
}

function acquire(model: PreviewModel): Built {
  let b = builts.get(model.key);
  if (!b) {
    const texture = model.image ? modelTexture(model.image, model.frames) : null;
    const free = buildFree(model.geometry, texture, model.anchor, model.mirror);
    const { min, max } = free.box;
    // Turned about its own centre.
    free.group.position.set(-(min[0] + max[0]) / 2, -(min[1] + max[1]) / 2, -(min[2] + max[2]) / 2);
    const pivot = new Group();
    pivot.add(free.group);
    const durations = frameDurations(model.frames, model.frameMs);
    b = {
      model,
      pivot,
      free,
      texture,
      durations,
      loop: durations.reduce((s, d) => s + d, 0),
      // Its widest reach as it turns (the box's half diagonal across), and half its height.
      half: { x: Math.hypot(max[0] - min[0], max[2] - min[2]) / 2, y: (max[1] - min[1]) / 2 },
      users: 0,
    };
    builts.set(model.key, b);
  }
  b.users++;
  return b;
}

function release(b: Built) {
  if (--b.users > 0) return;
  builts.delete(b.model.key);
  b.pivot.removeFromParent();
  b.texture?.dispose();
  b.free.built.dispose();
}

function frameAt(b: Built, now: number): number {
  let t = now % b.loop;
  let f = 0;
  while (f < b.durations.length - 1 && t >= b.durations[f]) t -= b.durations[f++];
  return f;
}

function draw(tile: Tile, now: number) {
  const g = context();
  if (!g || !tile.ctx) return;
  const { renderer, scene, camera, stage } = g;
  const { canvas, built: b } = tile;
  const w = canvas.width;
  const h = canvas.height;
  const size = renderer.getSize(scratch);
  if (size.x !== w || size.y !== h) renderer.setSize(w, h, false);
  stage.clear();
  stage.add(b.pivot);
  const t = now + tile.phase;
  b.pivot.rotation.y = YAW + Math.sin((t / SWAY.ms) * Math.PI * 2) * SWAY.amp;
  b.pivot.position.y = Math.sin((t / BOB.ms) * Math.PI * 2) * BOB.amp * b.half.y * 2;
  if (b.texture && b.model.frames > 1) showFrame(b.texture, frameAt(b, now), b.model.frames);
  // Framed whole however it turns and hovers, with a small margin.
  camera.aspect = w / h;
  const tan = Math.tan(((FOV / 2) * Math.PI) / 180);
  const reach = Math.max(b.half.y * (1 + BOB.amp * 2), b.half.x / camera.aspect) * 1.04;
  camera.position.set(0, 0, reach / tan + b.half.x * 0.6);
  camera.lookAt(0, 0, 0);
  camera.updateProjectionMatrix();
  renderer.render(scene, camera);
  tile.ctx.clearRect(0, 0, w, h);
  tile.ctx.drawImage(renderer.domElement, 0, 0, w, h);
  if (!tile.shown) {
    tile.shown = true;
    tile.ready();
  }
}
const scratch = new Vector2();

function tick(now: number) {
  if (now - lastAt < FRAME_MS - 2) return;
  lastAt = now;
  tiles.forEach((tile) => tile.visible && draw(tile, now));
}

/**
 * Plays `model` (a pet) in `canvas` while it is on screen; `ready` once its first frame is drawn (the tile then hides
 * its thumbnail). Returns the way to stop. Without WebGL nothing is drawn and the thumbnail stays.
 */
export function playPet(canvas: HTMLCanvasElement, model: PreviewModel, ready: () => void): () => void {
  if (!context()) return () => {};
  const tile: Tile = { canvas, ctx: canvas.getContext("2d"), built: acquire(model), phase: Math.random() * SWAY.ms, visible: false, ready, shown: false };
  const fit = () => {
    const r = canvas.getBoundingClientRect();
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const side = (n: number) => Math.max(16, Math.min(MAX_SIDE, Math.round(n * dpr)));
    if (r.width > 0 && r.height > 0 && (canvas.width !== side(r.width) || canvas.height !== side(r.height))) {
      canvas.width = side(r.width);
      canvas.height = side(r.height);
      if (tile.shown) draw(tile, Date.now());
    }
  };
  fit();
  const resize = typeof ResizeObserver === "undefined" ? null : new ResizeObserver(fit);
  resize?.observe(canvas);
  const seen =
    typeof IntersectionObserver === "undefined"
      ? null
      : new IntersectionObserver(([entry]) => {
          tile.visible = entry.isIntersecting;
          if (tile.visible && !tile.shown) draw(tile, Date.now());
        }, { rootMargin: "120px" });
  if (seen) seen.observe(canvas);
  else tile.visible = true;
  tiles.add(tile);
  if (!stopTick) stopTick = onThumbnailTick(tick);
  return () => {
    resize?.disconnect();
    seen?.disconnect();
    tiles.delete(tile);
    release(tile.built);
    if (!tiles.size) {
      stopTick?.();
      stopTick = null;
      // No pet tile left for a moment (not just a scroll or a re-render): give the WebGL context back (WebKit allows
      // only a few; YOUR PLAYER keeps its own).
      window.clearTimeout(idleTimer);
      idleTimer = window.setTimeout(() => {
        if (tiles.size || !gl) return;
        gl.renderer.forceContextLoss();
        gl.renderer.dispose();
        gl = null;
      }, 3000);
    }
  };
}
