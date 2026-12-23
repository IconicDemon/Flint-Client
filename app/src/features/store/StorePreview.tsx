import { memo, useEffect, useRef, useState, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { IdleAnimation, SkinViewer, type PlayerObject } from "skinview3d";
import { Box3, Group, type Euler, type Object3D, type Vector3 } from "three";
import { poseAt, type BedrockAnimation } from "../../lib/bedrockAnimation";
import { EmotePose, emoteWeight, PARTS, previewSeconds, restPose, STRIDE, type EmoteClip } from "../../lib/emotePose";
import { EmoteRig } from "../../lib/emoteRig";
import { footprint, petSeat, type Box, type Seat } from "../../lib/petSeat";
import { buildFree, buildModel, frameDurations, modelTexture, partFor, showFrame, type BuiltModel } from "../../lib/bedrockModel";
import type { ShownCape } from "../../lib/capeSource";
import { createCapeDriver, type CapeDriver } from "../../lib/capeTexture";
import { useT } from "../../lib/i18n";
import { approach, createRenderLoop, motionWanted, smoothstep, type Next } from "../../lib/renderLoop";
import { applyTrueColor } from "../../lib/trueColor";
import { onWindowFocus } from "../../lib/windowFocus";
import { Icon } from "../../ui/Icon";

/** The character turned to show its back three-quarters, where a cape is; "front" faces the camera. */
const VIEWS = { back: Math.PI - 0.55, front: 0.42 } as const;
const TURN_MS = 420;
const SETTLE_S = 0.6;
const REST = { arm: Math.PI * 0.02, cape: Math.PI * 0.06 };
/** A zoomable stage's zoom buttons: steps around the framed view (1 = the player fills the stage). */
const FIT = { min: 0.6, max: 2.4, step: 0.15 };
const FOV = 30;
/** A zoomable stage stands the player this far below the stage's centre (world units): room over the head for a hat. */
const LIFT = -2;
/**
 * A pet sits ON TOP OF THE RIGHT SHOULDER like a vanilla parrot (the shared PET SEAT spec, lib/petSeat.ts, the game's
 * numbers): feet on the sleeve's top, over the arm, in the player's body space (it turns with the body; the depth buffer
 * sorts it against the head, a cape or wings), never within the head's column. It faces where the player faces and plays
 * its own idle animation (the item's Bedrock animation) in place.
 */
type Floater = {
  holder: Group;
  seat: Seat;
  /** The item's idle animation on its bones, with their rest pose; null without one. */
  anim: { clip: BedrockAnimation; bones: { group: Object3D; rotation: Euler; position: Vector3; scale: Vector3 }[] } | null;
};

/** Sits the pet on the shoulder, in its idle pose at `now` (its rest pose while the stage rests). */
function seatPet(p: Floater, now: number, moving: boolean) {
  const { seat } = p;
  p.holder.position.set(seat.position[0], seat.position[1], seat.position[2]);
  p.holder.scale.setScalar(seat.scale);
  if (!p.anim) return;
  const pose = moving ? poseAt(p.anim.clip, now) : null;
  for (const b of p.anim.bones) {
    const at = pose?.get(b.group.name);
    // Bedrock adds the animation's angles to the bone's own (degrees; y and z turn the other way in three).
    const r = at?.rotation ?? [0, 0, 0];
    b.group.rotation.set(b.rotation.x + r[0] * DEG, b.rotation.y - r[1] * DEG, b.rotation.z - r[2] * DEG, "ZYX");
    const t = at?.position ?? [0, 0, 0];
    b.group.position.set(b.position.x + t[0], b.position.y + t[1], b.position.z - t[2]);
    const k = at?.scale ?? [1, 1, 1];
    b.group.scale.set(b.scale.x * k[0], b.scale.y * k[1], b.scale.z * k[2]);
  }
}
const DEG = Math.PI / 180;

/**
 * The camera zoom at which the player fills a stage of this `aspect` (width / height): head to feet with a small margin
 * (32 units tall plus a hat, framed in 48, a little lower than centre), unless the stage is too narrow for it turned three-quarters (about 30 units wide, 36 with
 * wings or other worn models, wider with a pet beside it), when the width decides. skinview3d puts the camera at 4.5 + 16.5 / tan(fov / 2) / zoom.
 */
function fitZoom(aspect: number, width: number): number {
  const height = Math.max(FIT_HEIGHT, width / Math.max(0.2, aspect));
  return 16.5 / (height / 2 - 4.5 * TAN);
}

const TAN = Math.tan(((FOV / 2) * Math.PI) / 180);
/** The frame a zoomable stage fits: the player (32 units) fills about 75% of the stage height. */
const FIT_HEIGHT = 43;

/**
 * Where the floor shadow goes, from the camera: the feet's height on the stage (% from the top) and the shadow's width
 * (% of the stage), so it always sits under the feet whatever the stage's shape or the zoom. skinview3d looks at the
 * origin from 4.5 + 16.5 / tan(fov / 2) / zoom, so the visible half height at the player is 4.5 tan + 16.5 / zoom.
 */
export function floorAt(zoom: number, aspect: number, lift: number): { top: number; width: number } {
  const half = 4.5 * TAN + 16.5 / Math.max(0.05, zoom);
  const feet = lift - 16;
  return { top: 50 - (feet / half) * 50, width: Math.min(90, (18 / (half * Math.max(0.2, aspect))) * 50) };
}

/**
 * The stage draws at twice the screen's pixels (at most 3 per CSS pixel), then the browser averages that down: smooth model
 * edges without FXAA, and a cape's texels area-averaged to the screen as the reference for a sharp preview is.
 */
export const stagePixelRatio = (dpr: number) => Math.min(3, Math.max(2, 2 * dpr));

/** The zoom the controls step through (the page scrolls under the wheel, so zoom is buttons only). */
const ZOOM = { min: 0.4, max: 1.25, step: 0.12, initial: 0.7 };

/** A 3D cosmetic worn on the preview (features/wardrobe/useModels.ts loads and checks it). */
export type PreviewModel = {
  key: string;
  geometry: import("../../lib/bedrockModel").ParsedGeometry;
  image: HTMLImageElement | null;
  frames: number;
  frameMs: number[];
  anchor: import("../../lib/cosmeticTypes").Anchor;
  mirror: boolean;
  hidesCape: boolean;
  /** Gloves: narrowed to a slim (3 px) arm, as the game does. */
  gloves?: boolean;
  /** A pet: seated on top of the player's right shoulder (lib/petSeat.ts). */
  pet?: boolean;
  /** A pet's own idle animation (its Bedrock animation file), played in place; null without one. */
  animation?: BedrockAnimation | null;
};
const NO_MODELS: PreviewModel[] = [];

/**
 * Models are made on Steve's 4 px arms. On a slim (3 px) arm the game narrows gloves to it from the arm's inner side and moves
 * anything else on an arm (a shield) in to its middle; the preview does the same, so they sit on the arm here too.
 */
function fitSlimArm(root: Group, anchor: string, gloves: boolean) {
  const side = anchor === "anchor_right_arm" ? 1 : anchor === "anchor_left_arm" ? -1 : 0;
  if (!side) return;
  if (gloves) {
    root.scale.x *= 0.75;
    root.position.x += 0.25 * side;
  } else {
    root.position.x += 0.5 * side;
  }
}

/** Blends the joints the idle pose moves toward rest: `s` = 1 keeps the pose, 0 is rest (as on the Skins page). */
function blendToRest(player: PlayerObject, s: number) {
  if (s >= 1) return;
  const { head, leftArm, rightArm, leftLeg, rightLeg } = player.skin;
  head.rotation.x *= s;
  head.rotation.y *= s;
  leftArm.rotation.x *= s;
  rightArm.rotation.x *= s;
  leftLeg.rotation.x *= s;
  rightLeg.rotation.x *= s;
  leftArm.rotation.z = REST.arm + (leftArm.rotation.z - REST.arm) * s;
  rightArm.rotation.z = -REST.arm + (rightArm.rotation.z + REST.arm) * s;
  player.cape.rotation.x = REST.cape + (player.cape.rotation.x - REST.cape) * s;
}

function decode(url: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.crossOrigin = "anonymous";
    img.onload = () => resolve(img);
    img.onerror = reject;
    img.src = url;
  });
}

/** How React reaches the viewer (inert until it exists). */
type Stage = { wake(): void; turnTo(yaw: number): void; driver: CapeDriver | null };
const INERT: Stage = { wake() {}, turnTo() {}, driver: null };

type Props = {
  skin: string | null;
  model: "classic" | "slim";
  /** What `useDisplayedCape` returns, or an item the player points at (storeCape.ts `useItemCape`). */
  cape: ShownCape<ImageBitmap>;
  /** Ambient motion and automatic playback (Settings → Animations; off under reduced motion). */
  motion: boolean;
  label: string;
  /** Over the character while it shows something other than what the account wears (an item pointed at); null otherwise. */
  tag: ReactNode;
  /** 3D cosmetics worn (wings, headwear… one per slot), drawn on the player's parts. */
  models?: PreviewModel[];
  /** Offers zoom buttons beside the turn controls. */
  zoomable?: boolean;
  /** Which way the character faces first. */
  initialView?: "back" | "front";
  /** The camera's first zoom (not zoomable stages; a zoomable one frames the player itself). */
  initialZoom?: number;
  /** Turns the character to face this way whenever it changes (the wardrobe: the back for capes and wings). */
  facing?: "back" | "front";
  /** An emote played on the player, looped while it is shown (a one-shot replays after a short rest); null: none. */
  emote?: EmoteClip | null;
  /** Where the view controls go (a bar under the stage, 1.0.9 v2); over the stage's corner without one. */
  toolsHost?: HTMLElement | null;
};

/** The emote the stage plays: its clip and how far into its loop the preview's clock is (ms, counted only while playing). */
type EmoteState = { clip: EmoteClip | null; clockMs: number; playing: boolean };

/**
 * The player in 3D wearing `cape`, drawn by the launcher's cape driver (lib/capeTexture.ts): a static texture as is, an
 * animated cape's poster and then its frames, each for its own duration on the wall clock as in game, paused while the
 * preview is hidden, the window minimized or the player paused it. The scene renders only when something changes; the idle
 * pose rests when the window is behind another or nobody has used it for a minute. Its few controls (turn, front and
 * back, pause) show while the pointer or keyboard focus is on it.
 */
export const StorePreview = memo(function StorePreview({ skin, model, cape, motion, label, tag, models = NO_MODELS, zoomable = false, initialView = "back", initialZoom = ZOOM.initial, facing, emote = null, toolsHost = null }: Props) {
  const t = useT();
  const host = useRef<HTMLDivElement>(null);
  const viewerRef = useRef<SkinViewer | null>(null);
  const stage = useRef<Stage>(INERT);
  // Whether a cape is shown at all: the models effect sets the cape mesh visible again only when one is.
  const capeOn = useRef(cape.source !== "none");
  capeOn.current = cape.source !== "none";
  /** Pets standing beside the player: they hop gently with the idle motion (and rest with it). */
  const floaters = useRef<Floater[]>([]);
  /** The player's offset from the stage's turning axis, so it and its pet turn around their middle (0 without one). */
  const pairShift = useRef(0);
  const emoteState = useRef<EmoteState>({ clip: null, clockMs: 0, playing: true });
  const [failed, setFailed] = useState(false);
  const [view, setView] = useState<"back" | "front">(initialView);
  const [zoom, setZoom] = useState(zoomable ? 1 : initialZoom);
  // A zoomable stage zooms under the wheel (the page doesn't scroll there); double click frames the player again.
  useEffect(() => {
    const el = host.current;
    if (!el || !zoomable) return;
    const onWheel = (e: WheelEvent) => {
      e.preventDefault();
      const by = Math.max(-1, Math.min(1, -e.deltaY / 120)) * FIT.step;
      setZoom((z) => Math.min(FIT.max, Math.max(FIT.min, z + by)));
    };
    const onDouble = () => setZoom(1);
    el.addEventListener("wheel", onWheel, { passive: false });
    el.addEventListener("dblclick", onDouble);
    return () => {
      el.removeEventListener("wheel", onWheel);
      el.removeEventListener("dblclick", onDouble);
    };
  }, [zoomable]);
  // The width the stage must fit turned three-quarters: the player, with worn models (a pet rides the shoulder, inside the
  // silhouette, so it needs no extra width).
  const wide = models.length > 0 ? 44 : 34;
  /** Width over height of the stage: a tall, narrow stage zooms out so wide cosmetics (wings, auras) still fit. */
  const [aspect, setAspect] = useState(1);
  /** The floor shadow under the feet (floorAt). */
  const [floor, setFloor] = useState<{ top: number; width: number } | null>(null);
  /** Extra turns from the arrow buttons, added to the view's angle. */
  const [turn, setTurn] = useState(0);
  /** Playing unless the player paused it; reduced motion starts paused. */
  const [paused, setPaused] = useState<boolean | null>(null);
  const playing = paused === null ? motion : !paused;
  /** Play/pause also rests the idle sway (the button is always there, 1.0.9 v2). */
  const playingRef = useRef(playing);
  playingRef.current = playing;

  useEffect(() => {
    const el = host.current;
    if (!el) return;
    const canvas = document.createElement("canvas");
    el.appendChild(canvas);
    let viewer: SkinViewer;
    try {
      viewer = new SkinViewer({
        canvas,
        width: el.clientWidth || 360,
        height: el.clientHeight || 520,
        enableControls: true,
        renderPaused: true,
        pixelRatio: stagePixelRatio(window.devicePixelRatio || 1),
      });
    } catch {
      canvas.remove();
      setFailed(true);
      return;
    }
    viewer.fov = FOV;
    viewer.zoom = 0.7;
    applyTrueColor(viewer);
    // Never FXAA here: it smeared an HD cape's fine lines (and a pet's pixels) on 1x-1.25x screens. Edges are smoothed by
    // drawing at twice the screen's pixels instead, which the browser averages down.
    viewer.fxaaPass.enabled = false;
    viewer.controls.enablePan = false;
    // The page scrolls under the wheel; the character turns by dragging or with the buttons.
    viewer.controls.enableZoom = false;
    viewer.playerWrapper.rotation.y = VIEWS[initialView];
    // A little lower than the stage's centre: the label sits over its top, the floor's shadow under the feet.
    if (zoomable) viewer.playerWrapper.position.y = LIFT;
    viewer.animation = null;
    viewerRef.current = viewer;

    const player = viewer.playerObject;
    let focused = document.hasFocus();
    let visible = !document.hidden;
    let inputAt = performance.now();
    let amp = 0;
    let dragging = false;
    let inStep = false;
    let tween: { from: number; to: number; start: number } | null = null;
    /** Whether the stage is on screen (scrolled out of view, an emote stops drawing). */
    let inView = true;
    // The emote's pose, worked out each frame in these (nothing allocated per frame).
    const pose = new EmotePose();
    const parts = new Float64Array(PARTS * STRIDE);
    const rig = new EmoteRig(player);
    const wanted = (now: number) => motionWanted({ enabled: playingRef.current, visible, focused, now, inputAt });

    const step = (now: number, dt: number): Next => {
      if (tween) {
        const p = Math.min(1, Math.max(0, (now - tween.start) / TURN_MS));
        viewer.playerWrapper.rotation.y = tween.from + (tween.to - tween.from) * (1 - Math.pow(1 - p, 3));
        if (p >= 1) tween = null;
      }
      const want = wanted(now);
      const em = emoteState.current;
      // An emote drives the whole body (the idle sway rests under it); it plays on its own clock while shown and playing.
      const idle = em.clip ? null : viewer.animation;
      const emoting = !!em.clip && em.playing && visible && inView;
      if (em.clip) {
        if (emoting) em.clockMs += dt * 1000;
        const s = previewSeconds(em.clip, em.clockMs);
        restPose(parts);
        if (s >= 0) {
          pose.sample(em.clip, s);
          pose.apply(parts, emoteWeight(em.clip, s));
        }
        rig.pose(parts);
      } else if (rig.posing) rig.rest();
      if (idle) {
        amp = approach(amp, want ? 1 : 0, dt, SETTLE_S);
        if (amp > 0) idle.update(player, dt);
        blendToRest(player, smoothstep(amp));
      }
      try {
        inStep = true;
        viewer.controls.update();
      } finally {
        inStep = false;
      }
      // The player stays centred (set each render: skinview3d resets the player's position).
      player.position.x = pairShift.current;
      // A pet on the shoulder, in its own idle pose while the stage moves.
      for (const p of floaters.current) seatPet(p, Date.now(), amp > 0);
      // The cape on the wall clock's frame for this very render (no upload: its strips are textures already).
      driver.prepare();
      viewer.render();
      if (tween || dragging || emoting) return 0;
      // Ambient motion at the display's own rate (every frame, time-based), resting after a minute without input.
      return idle && (want || amp > 0) ? 0 : null;
    };
    const loop = createRenderLoop(step);
    // The cape's frames ask for a render when they change; the loop draws it.
    const driver = createCapeDriver(viewer, () => loop.request());
    // Development only: the QA script reads the scene (scripts/cosmetics-preview-qa.cjs).
    if (import.meta.env.DEV) (el as unknown as { __stage?: unknown }).__stage = { viewer, driver };

    const onInput = () => {
      inputAt = performance.now();
      if (!loop.running && wanted(inputAt)) loop.request();
    };
    const onActivate = () => {
      focused = true;
      onInput();
    };
    const setFocused = (next: boolean) => {
      focused = next;
      if (next) onInput();
      else dragging = false;
    };
    const onBlur = () => setFocused(false);
    const onFocus = () => setFocused(true);
    const onVisibility = () => {
      visible = !document.hidden;
      if (!visible) return loop.halt();
      inputAt = performance.now();
      loop.request();
    };
    const onChange = () => {
      if (!inStep) loop.request();
    };
    const onDragStart = () => {
      dragging = true;
      onInput();
      loop.request();
    };
    const onDragEnd = () => (dragging = false);
    const onRestored = () => loop.request();
    const resize = new ResizeObserver(([entry]) => {
      setAspect(entry.contentRect.height > 0 ? entry.contentRect.width / entry.contentRect.height : 1);
      viewer.setSize(Math.max(1, Math.round(entry.contentRect.width)), Math.max(1, Math.round(entry.contentRect.height)));
      viewer.render();
    });
    resize.observe(el);
    const seen =
      typeof IntersectionObserver === "undefined"
        ? null
        : new IntersectionObserver(([entry]) => {
            inView = entry.isIntersecting;
            if (inView) loop.request();
          });
    seen?.observe(el);
    viewer.controls.addEventListener("change", onChange);
    viewer.controls.addEventListener("start", onDragStart);
    viewer.controls.addEventListener("end", onDragEnd);
    canvas.addEventListener("webglcontextrestored", onRestored);
    window.addEventListener("pointermove", onInput, { passive: true });
    window.addEventListener("pointerdown", onActivate, { passive: true });
    window.addEventListener("wheel", onInput, { passive: true });
    window.addEventListener("keydown", onActivate);
    window.addEventListener("blur", onBlur);
    window.addEventListener("focus", onFocus);
    document.addEventListener("visibilitychange", onVisibility);
    const offFocus = onWindowFocus(setFocused);

    stage.current = {
      wake: () => {
        inputAt = performance.now();
        loop.request();
      },
      turnTo: (to) => {
        const from = viewer.playerWrapper.rotation.y;
        tween = Math.abs(to - from) < 1e-4 ? null : { from, to, start: performance.now() };
        if (!tween) viewer.playerWrapper.rotation.y = to;
        loop.request();
      },
      driver,
    };
    loop.request();

    return () => {
      stage.current = INERT;
      driver.dispose();
      loop.dispose();
      offFocus();
      viewer.controls.removeEventListener("change", onChange);
      viewer.controls.removeEventListener("start", onDragStart);
      viewer.controls.removeEventListener("end", onDragEnd);
      canvas.removeEventListener("webglcontextrestored", onRestored);
      window.removeEventListener("pointermove", onInput);
      window.removeEventListener("pointerdown", onActivate);
      window.removeEventListener("wheel", onInput);
      window.removeEventListener("keydown", onActivate);
      window.removeEventListener("blur", onBlur);
      window.removeEventListener("focus", onFocus);
      document.removeEventListener("visibilitychange", onVisibility);
      resize.disconnect();
      seen?.disconnect();
      rig.rest();
      // Give the WebGL context back at once: WebKit allows only a few, and Home's character keeps one.
      viewer.renderer.forceContextLoss();
      viewer.dispose();
      canvas.remove();
      viewerRef.current = null;
    };
  }, []);

  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer) return;
    if (!skin) {
      viewer.loadSkin(null);
      stage.current.wake();
      return;
    }
    let stale = false;
    decode(skin).then(
      (img) => {
        if (stale || viewer.disposed) return;
        viewer.loadSkin(img, { model: model === "slim" ? "slim" : "default" });
        stage.current.wake();
      },
      () => {},
    );
    return () => {
      stale = true;
    };
  }, [skin, model, failed]);

  // The emote: from its beginning whenever another one is shown; held where it is by the stage's pause button.
  useEffect(() => {
    const em = emoteState.current;
    if (em.clip !== emote) {
      em.clip = emote;
      em.clockMs = 0;
    }
    em.playing = playing;
    stage.current.wake();
  }, [emote, playing, failed]);

  // The driver leaves the texture alone while the cape is the same one.
  useEffect(() => stage.current.driver?.show(cape), [cape, failed]);
  useEffect(() => {
    stage.current.driver?.setPlaying(playing);
    stage.current.wake();
  }, [playing, failed]);

  useEffect(() => {
    stage.current.turnTo(VIEWS[view] + turn);
  }, [view, turn]);

  useEffect(() => {
    if (!facing) return;
    setTurn(0);
    setView(facing);
  }, [facing]);

  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer) return;
    viewer.zoom = zoomable ? fitZoom(aspect, wide) * zoom : zoom;
    setFloor(floorAt(viewer.zoom, aspect, zoomable ? LIFT : 0));
    stage.current.wake();
  }, [zoom, aspect, zoomable, wide, failed]);

  // The 3D cosmetics: built on the player's parts, their texture strips stepped on the wall clock while playing.
  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer || failed) return;
    const player = viewer.playerObject;
    const built: BuiltModel[] = [];
    const timers: { id: number }[] = [];
    const free: Group[] = [];
    const pets: Floater[] = [];
    const slimArms = model === "slim";
    for (const m of models) {
      const texture = m.image ? modelTexture(m.image, m.frames) : null;
      let model: BuiltModel;
      if (m.pet) {
        // On top of the RIGHT shoulder (lib/petSeat.ts), in the body's space: feet on the sleeve's top, over the arm.
        const pet = buildFree(m.geometry, texture, m.anchor, m.mirror);
        const cubes: Box[] = [];
        pet.group.traverse((o) => {
          if (!(o as { isMesh?: boolean }).isMesh) return;
          const b = new Box3().setFromObject(o);
          cubes.push({ min: [b.min.x, b.min.y, b.min.z], max: [b.max.x, b.max.y, b.max.z] });
        });
        const foot = footprint(cubes) ?? pet.box;
        const seat = petSeat(pet.box, foot);
        const holder = new Group();
        holder.add(pet.group);
        pet.group.position.set(...seat.offset);
        player.skin.add(holder);
        free.push(holder);
        const bones: NonNullable<Floater["anim"]>["bones"] = [];
        if (m.animation)
          pet.group.traverse((o) => {
            if (o.name && m.animation!.bones.has(o.name)) bones.push({ group: o, rotation: o.rotation.clone(), position: o.position.clone(), scale: o.scale.clone() });
          });
        const floater: Floater = { holder, seat, anim: m.animation && bones.length ? { clip: m.animation, bones } : null };
        seatPet(floater, Date.now(), false);
        pets.push(floater);
        model = pet.built;
      } else {
        model = buildModel(m.geometry, texture, m.anchor, m.mirror);
        for (const root of model.roots) {
          partFor(player, root.anchor).add(root.group);
          if (slimArms) fitSlimArm(root.group, root.anchor, !!m.gloves);
        }
      }
      built.push(model);
      if (texture && m.frames > 1 && playing) {
        // On the wall clock (as the game plays it), not by counting steps: a late timer never drifts the strip.
        const durations = frameDurations(m.frames, m.frameMs);
        const loop = durations.reduce((sum, d) => sum + d, 0);
        let shown = -1;
        const timer = { id: 0 };
        timers.push(timer);
        const step = () => {
          let t = Date.now() % loop;
          let f = 0;
          while (t >= durations[f]) t -= durations[f++];
          if (f !== shown) {
            showFrame(texture, f, m.frames);
            shown = f;
            stage.current.wake();
          }
          timer.id = window.setTimeout(step, Math.max(16, durations[f] - t));
        };
        step();
      }
    }
    // No cape shown ("No cape", or none at all): the cape mesh stays hidden, never a blank white slab.
    player.cape.visible = capeOn.current && !models.some((m) => m.hidesCape);
    // The player stays centred: the pet sits on its shoulder, inside the silhouette.
    pairShift.current = 0;
    floaters.current = [...floaters.current, ...pets];
    stage.current.wake();
    return () => {
      timers.forEach((timer) => window.clearTimeout(timer.id));
      built.forEach((b) => {
        b.material.map?.dispose();
        b.dispose();
      });
      floaters.current = floaters.current.filter((p) => !pets.includes(p));
      free.forEach((g) => g.removeFromParent());
      pairShift.current = 0;
      player.cape.visible = capeOn.current;
      stage.current.wake();
    };
  }, [models, playing, failed, model]);

  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer) return;
    viewer.animation = motion ? new IdleAnimation() : null;
    stage.current.wake();
  }, [motion, failed]);

  // The docked bar fits any language: its natural width first, then tighter padding ("is-snug"), then two rows of equal
  // halves ("is-tight": Back | Front over Turn | Pause). Never a label cut at either end.
  const toolsRef = useRef<HTMLDivElement | null>(null);
  const [fit, setFit] = useState<"" | "is-snug" | "is-tight">("");
  useEffect(() => {
    const bar = toolsRef.current;
    const box = toolsHost?.parentElement;
    if (!bar || !box) return;
    const measure = () => {
      const room = box.clientWidth;
      bar.classList.remove("is-snug", "is-tight");
      let next: "" | "is-snug" | "is-tight" = "";
      if (bar.scrollWidth > room + 0.5) {
        bar.classList.add("is-snug");
        next = bar.scrollWidth > room + 0.5 ? "is-tight" : "is-snug";
        bar.classList.remove("is-snug");
      }
      if (next) bar.classList.add(next);
      setFit(next);
    };
    measure();
    if (typeof ResizeObserver === "undefined") return;
    const watch = new ResizeObserver(measure);
    watch.observe(box);
    return () => watch.disconnect();
  }, [toolsHost, t, playing, failed]);

  if (failed)
    return (
      <div className="store-stage-fallback">
        <Icon name="shirt" size={22} />
        <strong>{t("store.preview.unavailableTitle")}</strong>
        <span className="faint">{t("store.preview.unavailableBody")}</span>
      </div>
    );
  return (
    <>
      {tag && (
        <div className="store-stage-tag" aria-hidden>
          {tag}
        </div>
      )}
      <div className="store-stage-floor" aria-hidden style={floor ? { top: `${floor.top.toFixed(2)}%`, width: `${floor.width.toFixed(2)}%` } : undefined} />
      <div ref={host} className="store-stage-canvas" role="img" aria-label={label} />
      {/* 1.0.9 v2: one glass bar: Back | Front, a quarter turn, and play/pause when something moves. The wheel zooms
          (zoomable stages) and a double click frames the player again. */}
      {(() => {
        const tools = (
      <div ref={toolsRef} className={`store-stage-tools ${toolsHost ? `is-docked ${fit}` : ""}`} role="toolbar" aria-label={t("store.preview.controls")}>
        <span className="store-stage-seg" role="group">
          <button
            type="button"
            className={`store-stage-segbtn ${view === "back" ? "is-on" : ""}`}
            aria-pressed={view === "back"}
            title={t("store.preview.showBack")}
            onClick={() => {
              setTurn(0);
              setView("back");
            }}
          >
            {t("store.preview.back")}
          </button>
          <button
            type="button"
            className={`store-stage-segbtn ${view === "front" ? "is-on" : ""}`}
            aria-pressed={view === "front"}
            title={t("store.preview.showFront")}
            onClick={() => {
              setTurn(0);
              setView("front");
            }}
          >
            {t("store.preview.front")}
          </button>
        </span>
        {/* Text, like Back | Front: no line glyphs beside Flint's own icons (owner checklist 12-20). */}
        <button type="button" className="store-stage-segbtn" title={t("store.preview.turnRight")} onClick={() => setTurn(turn + Math.PI / 4)}>
          {t("store.preview.turn")}
        </button>
        <button type="button" className="store-stage-segbtn is-play" title={playing ? t("store.preview.pause") : t("store.preview.play")} aria-pressed={playing} onClick={() => setPaused(playing)}>
          {playing ? t("store.preview.pauseShort") : t("store.preview.playShort")}
        </button>
      </div>
        );
        return toolsHost ? createPortal(tools, toolsHost) : tools;
      })()}
    </>
  );
});
