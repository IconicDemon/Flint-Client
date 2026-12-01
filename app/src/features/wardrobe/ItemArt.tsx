import { useEffect, useMemo, useRef, useState } from "react";
import { Icon } from "../../ui/Icon";
import { dropLight, onThumbnailTick, prefetchAnimation, PREFETCH_AFTER_MS, previewFrames, stageSource, startsLight, thumbnailFrame, thumbnailFrames, type AnimationSource, type Thumbnail } from "../store/capeFrames";
import { storeAnimation, textureKey, useStoreTexture } from "../store/storeCape";
import { kindOf } from "../../lib/cosmeticTypes";
import type { StoreItem } from "../../lib/storeSync";
import { playPet } from "./petTiles";
import { hasThumbnail, useLoadoutModels, useThumbnail } from "./useModels";

/** A cape texture at least 16 px per unit (1024 wide): more texels than a tile shows, so it is area-averaged, not every n-th. */
const HD_POSTER_WIDTH = 1024;

/**
 * An item's picture. A cape shows its front, pixel for pixel (always its texture, so every cape follows one size rule);
 * an animated cape plays there while `play` (the tile is hovered or selected) and it is on screen, its poster otherwise.
 * A 3D cosmetic shows its 512×512 thumbnail (a pet comes alive over it while motion is on); other items show their
 * texture whole.
 */
export function ItemArt({ uuid, item, motion, small = false, play = true }: { uuid: string; item: StoreItem; motion: boolean; small?: boolean; play?: boolean }) {
  const thumbnail = hasThumbnail(item) && !(item.kind === "cape" && item.asset?.hasTexture !== false);
  const flat = useStoreTexture(uuid, thumbnail || item.asset?.hasTexture === false ? null : item);
  const thumb = useThumbnail(uuid, thumbnail ? item : null);
  const { url, error } = thumbnail ? thumb : flat;
  const key = textureKey(uuid, item);
  // Keyed on the texture, not the item object (every answer from the Store brings new objects for the same items).
  const source = useMemo(() => (motion && !small ? storeAnimation(uuid, item) : null), [key, motion, small]); // eslint-disable-line react-hooks/exhaustive-deps
  const playing = !!source && play;
  const capeBox = useRef<HTMLSpanElement>(null);
  usePrefetch(capeBox, url ? source : null);
  if (!url) return <span className={`store-art ${small ? "is-small" : ""} is-missing`}>{error ? <Icon name="alert" size={16} /> : null}</span>;
  if (thumbnail && motion && !small && kindOf(item.kind) === "pet" && item.asset?.model?.geometry) return <LivePet uuid={uuid} item={item} poster={url} />;
  if (thumbnail) return <img className={`store-art store-art-thumb ${small ? "is-small" : ""}`} src={url} alt="" draggable={false} />;
  if (item.kind !== "cape") return <img className={`store-art store-art-whole ${small ? "is-small" : ""}`} src={url} alt="" />;
  return (
    <span ref={capeBox} className={`store-art store-art-cape ${small ? "is-small" : ""} ${(item.asset?.width ?? 0) >= HD_POSTER_WIDTH ? "is-hd" : ""}`} style={{ backgroundImage: `url(${url})` }}>
      {playing && <AnimatedFront source={source} />}
    </span>
  );
}

/**
 * An animated cape's tile on screen for a moment has the strips a hover plays first fetched into the disk cache (owner round
 * 13: a hover moves the cape within a second, even the first time). Scrolling past fetches nothing.
 */
function usePrefetch(ref: React.RefObject<HTMLSpanElement | null>, source: AnimationSource | null) {
  useEffect(() => {
    const el = ref.current;
    if (!el || !source || typeof IntersectionObserver === "undefined") return;
    let timer = 0;
    let cancel = () => {};
    const observer = new IntersectionObserver(([entry]) => {
      window.clearTimeout(timer);
      if (entry.isIntersecting) timer = window.setTimeout(() => (cancel = prefetchAnimation(source)), PREFETCH_AFTER_MS);
      else cancel();
    });
    observer.observe(el);
    return () => {
      observer.disconnect();
      window.clearTimeout(timer);
      cancel();
    };
  }, [ref, source]);
}

/**
 * A pet alive in its tile: its thumbnail first, then the pet itself (its model and texture frames) hovering and swaying
 * while the tile is on screen, drawn by the one shared pet renderer (petTiles.ts). Centred in the same box as every picture.
 */
function LivePet({ uuid, item, poster }: { uuid: string; item: StoreItem; poster: string }) {
  const ref = useRef<HTMLCanvasElement>(null);
  const [model] = useLoadoutModels(uuid, useMemo(() => [item], [textureKey(uuid, item)])); // eslint-disable-line react-hooks/exhaustive-deps
  const [ready, setReady] = useState(false);
  useEffect(() => {
    const el = ref.current;
    if (!el || !model) return;
    setReady(false);
    return playPet(el, model, () => setReady(true));
  }, [model]);
  return (
    <span className={`store-art store-art-thumb store-art-pet ${ready ? "is-live" : ""}`}>
      <img src={poster} alt="" draggable={false} />
      <canvas ref={ref} aria-hidden />
    </span>
  );
}

/** An animated cape's front, drawn when its frame changes while on screen. Hidden until its frames are ready. */
function AnimatedFront({ source }: { source: AnimationSource }) {
  const ref = useRef<HTMLCanvasElement>(null);
  const [visible, setVisible] = useState(false);
  const [ready, setReady] = useState(false);

  useEffect(() => {
    const el = ref.current;
    if (!el || typeof IntersectionObserver === "undefined") return;
    const observer = new IntersectionObserver(([entry]) => setVisible(entry.isIntersecting), { rootMargin: "120px" });
    observer.observe(el);
    return () => observer.disconnect();
  }, []);

  useEffect(() => {
    const el = ref.current;
    if (!visible || !el) return;
    let stop = () => {};
    let cancelled = false;
    // The pointer leaving before the frames are ready stops cutting them (unless another tile wants the same).
    const abort = new AbortController();
    // The tile's cape box in device pixels: the frames are cut to exactly that, so they show pixel for pixel.
    const box = (el.parentElement ?? el).getBoundingClientRect();
    const dpr = window.devicePixelRatio || 1;
    const want = { width: box.width * dpr, height: box.height * dpr };
    let sharp = false;
    const play = (frames: Thumbnail) => {
      stop();
      el.width = frames.width;
      el.height = frames.height;
      const ctx = el.getContext("2d")!;
      let shown = -1;
      const draw = (now: number) => {
        const index = thumbnailFrame(frames, now);
        if (index === shown) return;
        frames.draw(ctx, index);
        shown = index;
      };
      // This moment's frame at once (the clock may be paused: window behind, nobody using it), then each change.
      draw(Date.now());
      stop = onThumbnailTick(draw);
      setReady(true);
    };
    const light = startsLight(source, want);
    // YOUR PLAYER's frames for this cape, decoded while the pointer rests here (after the tile's own), so a click plays at
    // once; leaving the tile stops it unless the stage asked meanwhile.
    previewFrames(stageSource(source), abort.signal).catch(() => {});
    thumbnailFrames(source, want, abort.signal).then(
      (frames) => {
        if (cancelled) return;
        sharp = true;
        play(frames);
        // Development only: the QA probe times the sharp frames (scripts/cosmetics-preview-qa.cjs).
        if (import.meta.env.DEV) el.dataset.sharp = "1";
        dropLight(source, want);
      },
      () => {},
    );
    // An HD cape's lighter copy starts it moving at once (asked last, so cut first); the sharp frames replace it on the same
    // clock, seamlessly.
    if (light)
      thumbnailFrames(source, want, abort.signal, true).then(
        (frames) => !cancelled && !sharp && play(frames),
        () => {},
      );
    return () => {
      cancelled = true;
      abort.abort();
      stop();
    };
  }, [visible, source]);

  return <canvas ref={ref} className={`store-art-frames ${ready ? "is-ready" : ""}`} aria-hidden />;
}
