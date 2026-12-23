/**
 * A skinview3d viewer's cape, as a launcher preview shows it ({@link createCapeDriver}): no cape, a Minecraft cape, a Flint
 * cape, or an animated Flint cape played frame by frame at the Store's own timings, on the wall clock as the game plays it
 * (lib/capeAnimation.ts). Browser only.
 *
 * Animated capes: every strip becomes a GPU texture once (uploaded a couple at a time ahead of use, never again), and a frame
 * is shown by pointing the cape at its strip and moving the texture's UV transform to it: nothing is drawn or uploaded per
 * frame. The cape's UVs are normalized to Minecraft's 64×32 cape texture with the 22×17 atlas at its top left, so the
 * transform maps that atlas onto frame `f` of its strip. The frame follows the wall clock at every render (`prepare`), and
 * a timer asks for a render when the frame changes while nothing else does; nothing runs while the preview is hidden, the
 * window minimized or motion is off. The poster (frame 0, drawn once) stays on the elytra.
 */
import { ClampToEdgeWrapping, LinearFilter, LinearMipmapLinearFilter, NearestFilter, Texture, type Material, type WebGLRenderer } from "three";
import type { SkinViewer } from "skinview3d";
import { ATLAS, aimStrip, drawnScale, frameAt, framePlace, heldFrame, pixelsPerUnit, previewScale, untilNextFrame, wantsSharpSet } from "./capeAnimation";
import { sameCape, type PlayableAnimation, type ShownCape } from "./capeSource";
import { onWindowMinimized } from "./windowFocus";
import { smoothSource } from "./capeSampling";

export { decodeStrip, loadStrips, releaseStrips } from "./capeStrips";

/** Pixels per unit `anim`'s strips draw at: 16 for an HD set decoded halved, 32 for the stage's sharp set (bug 8). */
export function setScale(anim: PlayableAnimation<ImageBitmap>): number {
  const strip = anim.strips.find((s) => s && s.width > 0);
  return strip ? drawnScale(anim.manifest, strip.width) : previewScale(anim.manifest);
}

/** Draws frame `f` into `canvas` (64×32 per unit at the set's scale): the atlas only; the rest stays transparent. */
export function drawFrame(canvas: HTMLCanvasElement, anim: PlayableAnimation<ImageBitmap>, f: number) {
  const { manifest, strips } = anim;
  const { strip, y } = framePlace(manifest, f);
  const source = strips[strip];
  // 1, or ½ for a strip decoded at half size.
  const k = source.width / manifest.width;
  const s = manifest.scale * k;
  const g = canvas.getContext("2d")!;
  g.imageSmoothingEnabled = false;
  g.clearRect(0, 0, ATLAS.width * s, ATLAS.height * s);
  g.drawImage(source, 0, y * k, manifest.width * k, manifest.height * k, 0, 0, ATLAS.width * s, ATLAS.height * s);
}

/** Images decoded once per URL (Minecraft capes and Flint posters are data URLs), a few kept. */
const images = new Map<string, Promise<HTMLImageElement>>();
function decodeImage(url: string): Promise<HTMLImageElement> {
  let image = images.get(url);
  if (!image) {
    image = new Promise<HTMLImageElement>((resolve, reject) => {
      const img = new Image();
      img.crossOrigin = "anonymous";
      img.onload = () => resolve(img);
      img.onerror = reject;
      img.src = url;
    });
    images.set(url, image);
    image.catch(() => images.delete(url));
    if (images.size > 16) images.delete(images.keys().next().value!);
  }
  return image;
}

export type CapeDriver = {
  /** Shows `cape` (a no-op when it is what's shown). */
  show(cape: ShownCape<ImageBitmap>): void;
  /** Before a render: the animated cape shows the wall clock's frame (cheap; a no-op without one). */
  prepare(): void;
  /** Whether an animated cape may play (the preview is on screen and motion is allowed); paused, it holds its frame. */
  setPlaying(playing: boolean): void;
  dispose(): void;
};

/** A timer never fires more often than this (a display frame); the wall clock picks the frame. */
const MIN_STEP_MS = 16;
/** Strip textures uploaded per animation step ahead of their frames, so the first loop never stalls on an upload. */
const UPLOADS_PER_STEP = 2;

/** The viewer's own cape texture (the poster), which skinview3d keeps private. */
const posterOf = (viewer: SkinViewer) => (viewer as unknown as { capeTexture: Texture | null }).capeTexture;

/**
 * A cape texture sampled as sharp as its art allows at any size: texels drawn as they are when the cape is near (nearest,
 * so pixel art stays crisp) and area-averaged through mipmaps when it is smaller than its texels (trilinear, anisotropic
 * at a slant), never every n-th texel (which broke an HD cape's fine lines into a shimmering smear on the small preview).
 * `smooth` (HD artwork, lib/capeSampling.ts): magnified linearly too, so its fine lines are smooth up close instead of jagged
 * steps (owner round 20); pixel art keeps nearest.
 */
export function crispCape(t: Texture, renderer: Pick<WebGLRenderer, "capabilities"> | null, smooth = false) {
  t.magFilter = smooth ? LinearFilter : NearestFilter;
  t.minFilter = LinearMipmapLinearFilter;
  t.generateMipmaps = true;
  t.anisotropy = Math.min(8, renderer?.capabilities.getMaxAnisotropy() ?? 1);
  t.needsUpdate = true;
}

/** Strip `i`'s texture: the decoded strip as it is (one upload, then only UV moves). */
function stripTexture(bitmap: ImageBitmap, renderer: WebGLRenderer, smooth: boolean): Texture {
  const t = new Texture(bitmap as unknown as HTMLImageElement);
  t.flipY = false; // ImageBitmaps aren't flipped on upload; the UV transform below accounts for it.
  crispCape(t, renderer, smooth);
  t.wrapS = t.wrapT = ClampToEdgeWrapping;
  t.matrixAutoUpdate = true;
  t.needsUpdate = true;
  return t;
}


/** Device pixels per cape texel (at 1 px per unit) the viewer draws its player at now. */
export function capePixelsPerUnit(viewer: SkinViewer): number {
  const camera = viewer.camera;
  return pixelsPerUnit(viewer.renderer.domElement.height, camera.fov, camera.position.length()) * (camera.zoom || 1);
}

/**
 * `onSharpWanted` (bug 8, 1.0.9): told whenever it changes whether the preview plays and draws its cape big enough for an HD
 * cape's full set (lib/capeAnimation.ts `wantsSharpSet`); checked as the cape steps and before each render, so a zoom, a
 * resize or a pixel ratio change counts (features/store/storeCape.ts `useSharpCape` swaps the set).
 */
export function createCapeDriver(viewer: SkinViewer, requestRender: () => void, onSharpWanted?: (wanted: boolean) => void): CapeDriver {
  let shown: ShownCape<ImageBitmap> | null = null;
  let token = 0;
  /** The cape shown is HD art (lib/capeSampling.ts): its poster and strips are magnified smoothly. */
  let smooth = false;
  /** `frame`: the wall clock's frame last applied; `shown`: the frame on screen (the latest one in while the strips stream). */
  let anim: { data: PlayableAnimation<ImageBitmap>; frame: number; shown: number; textures: (Texture | null)[]; inited: boolean[] } | null = null;
  let timer = 0;
  let wanted = true;
  let minimized = false;
  let disposed = false;
  const playing = () => wanted && !minimized && !document.hidden && !disposed;
  let sharpWanted = false;
  const checkScale = () => {
    if (!onSharpWanted) return;
    const next = playing() && !viewer.disposed && wantsSharpSet(capePixelsPerUnit(viewer));
    if (next === sharpWanted) return;
    sharpWanted = next;
    onSharpWanted(next);
  };

  const stop = () => {
    if (timer) window.clearTimeout(timer);
    timer = 0;
  };
  const textureOf = (a: NonNullable<typeof anim>, strip: number): Texture | null => {
    const known = a.textures[strip];
    if (known) return known;
    const bitmap = a.data.strips[strip];
    // Freed meanwhile (the cape was taken off): none.
    if (!bitmap || bitmap.width === 0) return null;
    return (a.textures[strip] = stripTexture(bitmap, viewer.renderer, smooth));
  };
  const freeTextures = (a: typeof anim) => a?.textures.forEach((t) => t?.dispose());
  /**
   * Shows frame `f`: the cape's material on its strip, the transform on the frame. While the strips still stream in (owner
   * round 13), a frame whose strip isn't in yet holds the latest one that is. False if its strip is gone (freed).
   */
  const showFrame = (a: NonNullable<typeof anim>, f: number): boolean => {
    const m = a.data.manifest;
    const strips = a.data.strips;
    const g = heldFrame(m.frameCount, f, (h) => !!strips[Math.floor(h / m.framesPerStrip)]);
    a.frame = f;
    // Nothing in yet (a set is handed over with a strip in, so never): the poster holds.
    if (g < 0) return true;
    if (g === a.shown) return true;
    const { strip, y } = framePlace(m, g);
    const t = textureOf(a, strip);
    if (!t) return false;
    aimStrip(t, y / a.data.manifest.height, a.data.manifest.strips[strip].frames);
    // skinview3d keeps the material private; swapping one map for another keeps the shader (no needsUpdate, no recompile).
    const material = (viewer.playerObject.cape as unknown as { material: Material & { map: Texture | null } }).material;
    if (material.map !== t) material.map = t;
    a.shown = g;
    return true;
  };
  /** Uploads a couple of strips the loop will need, so none waits for its upload on screen. */
  const uploadAhead = (a: NonNullable<typeof anim>) => {
    const count = a.data.strips.length;
    const from = Math.floor(Math.max(0, a.frame) / a.data.manifest.framesPerStrip);
    // The strips played next first (they stream in, in that order).
    for (let k = 0, n = 0; k < count && n < UPLOADS_PER_STEP; k++) {
      const i = (from + k) % count;
      if (a.inited[i] || !a.data.strips[i]) continue;
      const t = textureOf(a, i);
      a.inited[i] = true;
      if (!t) continue;
      try {
        viewer.renderer.initTexture(t);
      } catch {
        // Lost context: it uploads with its first frame instead.
      }
      n++;
    }
  };
  const apply = (): boolean => {
    if (!anim || !playing()) return false;
    const f = frameAt(anim.data.manifest, Date.now());
    // The same frame, shown as it is (not held for a strip still on its way): nothing to do.
    if (f === anim.frame && anim.shown === f) return false;
    const was = anim.shown;
    if (!showFrame(anim, f)) {
      // Its frames were freed: hold the poster.
      viewer.playerObject.cape.map = posterOf(viewer);
      freeTextures(anim);
      anim = null;
      return false;
    }
    return anim.shown !== was;
  };
  const tick = () => {
    timer = 0;
    if (!anim || !playing()) return;
    checkScale();
    if (apply()) requestRender();
    if (!anim) return;
    uploadAhead(anim);
    timer = window.setTimeout(tick, Math.max(MIN_STEP_MS, untilNextFrame(anim.data.manifest, Date.now())));
  };
  const sync = () => {
    checkScale();
    if (playing() && anim) {
      if (!timer) tick();
    } else stop();
  };

  const startAnimation = (data: PlayableAnimation<ImageBitmap>, posterUrl: string, mine: number) => {
    const a = { data, frame: -1, shown: -1, textures: new Array<Texture | null>(data.strips.length).fill(null), inited: new Array<boolean>(data.strips.length).fill(false) };
    // Until its poster is read (lib/capeSampling.ts): the Store's painted animations are 16 px per unit or more.
    smooth = data.manifest.scale >= 16;
    if (data.strips[0]) {
      const s = setScale(data);
      const { width, height } = { width: 64 * s, height: 32 * s };
      const poster = document.createElement("canvas");
      poster.width = width;
      poster.height = height;
      // The cape (and elytra) texture from the first frame, once: the elytra keeps it, the cape moves to its strips.
      drawFrame(poster, data, 0);
      loadCrisp(poster);
    } else {
      // Streaming from a later strip (the one the wall clock is on): the Store's poster (frame 0) on the elytra, then the
      // cape back on its frame (loading a cape texture puts the cape on it).
      decodeImage(posterUrl).then(
        (img) => {
          if (mine !== token || disposed || viewer.disposed || anim !== a) return;
          try {
            loadCrisp(img);
          } catch {
            return;
          }
          const f = a.frame;
          a.shown = -1;
          if (!showFrame(a, f < 0 ? 0 : f)) return;
          requestRender();
        },
        () => {},
      );
    }
    anim = a;
    // Paused (motion off, or not on screen yet): the first frame, as the poster shows it.
    if (!showFrame(a, playing() ? frameAt(data.manifest, Date.now()) : 0)) throw new Error("strips freed");
    requestRender();
    sync();
  };

  /** skinview3d's cape texture (nearest only, no mipmaps), sampled like the strips. */
  const loadCrisp = (source: HTMLImageElement | HTMLCanvasElement) => {
    viewer.loadCape(source);
    // HD art or pixel art, decided once per picture; an animation's strips follow its poster.
    smooth = smoothSource(source);
    const poster = posterOf(viewer);
    if (poster) crispCape(poster, viewer.renderer, smooth);
  };

  const offMinimized = onWindowMinimized((now) => {
    minimized = now;
    sync();
  });
  const onVisibility = () => sync();
  document.addEventListener("visibilitychange", onVisibility);

  return {
    show(cape) {
      if (disposed || sameCape(shown, cape)) return;
      shown = cape;
      const mine = ++token;
      stop();
      // Off its strips, back on its own texture, before the strips go.
      if (anim) viewer.playerObject.cape.map = posterOf(viewer);
      freeTextures(anim);
      anim = null;
      if (cape.source === "none") {
        viewer.resetCape();
        requestRender();
        return;
      }
      if (cape.source === "flint" && cape.animation) {
        try {
          startAnimation(cape.animation, cape.url, mine);
          return;
        } catch {
          // Its frames are gone: the poster below.
          freeTextures(anim);
          anim = null;
        }
      }
      decodeImage(cape.url).then(
        (img) => {
          if (mine !== token || disposed || viewer.disposed) return;
          try {
            loadCrisp(img);
          } catch {
            // Not a cape texture's size: nothing rather than a broken cape.
            viewer.resetCape();
          }
          requestRender();
        },
        () => {
          if (mine !== token || disposed || viewer.disposed) return;
          viewer.resetCape();
          requestRender();
        },
      );
    },
    prepare() {
      checkScale();
      apply();
    },
    setPlaying(next) {
      wanted = next;
      sync();
    },
    dispose() {
      disposed = true;
      stop();
      freeTextures(anim);
      anim = null;
      offMinimized();
      document.removeEventListener("visibilitychange", onVisibility);
    },
  };
}
