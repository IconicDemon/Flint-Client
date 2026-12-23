/**
 * Store textures for the Store page, and an owned item as a cape the stage can show.
 *
 * The cape an account wears comes from the launcher-wide `useDisplayedCape(uuid)` (lib/displayedCape.ts: the worn Flint
 * Store cape, else the Minecraft cape, else none). This file adds what only the Store page shows: an item pointed at, or
 * being put on, as a `ShownCape` for the same driver (lib/capeTexture.ts `createCapeDriver`).
 */
import { useEffect, useMemo, useState } from "react";
import { api, errorText } from "../../lib/api";
import { isPlayable, previewOf } from "../../lib/capeAnimation";
import type { PlayableAnimation, ShownCape } from "../../lib/capeSource";
import type { StoreItem } from "../../lib/storeSync";
import { framesComplete, holdFrames, knownFrames, previewFrames, sharpStageSource, stageSource, type AnimationSource } from "./capeFrames";
import { stripsDone } from "../../lib/capeStrips";

// ---------- Store textures ----------

/** Verified textures (data URLs), least recently used first; kept within 400 and 48 MB of text (a poster is up to 2 MiB). */
const textures = new Map<string, { url: Promise<string>; size: number; done: string | null }>();
const TEXTURES_KEPT = { count: 400, chars: 48 * 1024 * 1024 };

/**
 * The item's texture cache key: per account, item and approved texture version. A reward listed in the community catalog
 * (`listed`, not owned) has public art, the same for every account.
 */
export const textureKey = (uuid: string, item: StoreItem) =>
  item.asset ? `${item.shop ? "shop" : item.listed ? "community" : uuid}:${item.cosmeticId}:${item.asset.id}:${item.asset.version}` : null;

/** A texture already loaded (a data URL), so a preview shows it in the same render; null while it loads. */
const loadedTexture = (key: string | null) => (key ? (textures.get(key)?.done ?? null) : null);

function texture(uuid: string, item: StoreItem, key: string): Promise<string> {
  const known = textures.get(key);
  if (known) {
    textures.delete(key);
    textures.set(key, known);
    return known.url;
  }
  const url = item.shop ? api.storeShopAsset(item.cosmeticId) : item.listed ? api.storeRewardAsset(item.cosmeticId) : api.storeAsset(uuid, item.cosmeticId);
  const entry: { url: Promise<string>; size: number; done: string | null } = { url, size: 0, done: null };
  textures.set(key, entry);
  entry.url.then(
    (url) => {
      entry.size = url.length;
      entry.done = url;
      let chars = 0;
      textures.forEach((e) => (chars += e.size));
      for (const [k, e] of textures) {
        if (textures.size <= TEXTURES_KEPT.count && chars <= TEXTURES_KEPT.chars) break;
        if (k === key) continue;
        textures.delete(k);
        chars -= e.size;
      }
    },
    () => textures.delete(key),
  );
  return entry.url;
}

/** An owned item's verified texture (a data URL); null while it loads, or for an item without one. Never another item's. */
export function useStoreTexture(uuid: string, item: StoreItem | null): { url: string | null; error: string | null } {
  const key = item ? textureKey(uuid, item) : null;
  const [state, setState] = useState<{ key: string | null; url: string | null; error: string | null }>({ key: null, url: null, error: null });
  useEffect(() => {
    if (!key || !item) return;
    let cancelled = false;
    texture(uuid, item, key).then(
      (url) => !cancelled && setState({ key, url, error: null }),
      (e) => !cancelled && setState({ key, url: null, error: errorText(e) }),
    );
    return () => {
      cancelled = true;
    };
    // `key` names the item and its texture version; the item object itself changes with every answer.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [uuid, key]);
  return state.key === key ? { url: state.url, error: state.error } : { url: loadedTexture(key), error: null };
}

/**
 * An animated cape's strips, checked by Flint (`store_cape_strip` for an owned one, `store_reward_strip` for a listed
 * reward); null for an item that isn't one Flint plays.
 */
export function storeAnimation(uuid: string, item: StoreItem | null): AnimationSource | null {
  const anim = item?.asset?.animation;
  const key = item ? textureKey(uuid, item) : null;
  if (!item || !key || !isPlayable(anim)) return null;
  const id = item.cosmeticId;
  const strips = (preview: boolean) =>
    item.shop
      ? (index: number) => api.storeShopStrip(id, index, preview)
      : item.listed
        ? (index: number) => api.storeRewardStrip(id, index, preview)
        : (index: number) => api.storeCapeStrip(uuid, id, index, preview);
  const light = previewOf(anim);
  const warm = (index: number, preview: boolean) =>
    item.shop ? api.storeShopStrip(id, index, preview, true) : item.listed ? api.storeRewardStrip(id, index, preview, true) : api.storeCapeStrip(uuid, id, index, preview, true);
  return { key, manifest: anim, strip: strips(false), preview: light ? { manifest: light, strip: strips(true) } : undefined, warm };
}

/**
 * The stage's frames: always the full strips (owner round 8). The Store's lighter copy is its cards' (an HD cape's is 8 px
 * per unit): played on YOUR PLAYER first, it was the smeared, half-resolution cape on hover and on the equipped preview
 * for seconds. The poster (frame 0, 16 px per unit) shows until the frames are decoded, which starts at once.
 */
function stageSet(source: AnimationSource): { key: string; source: AnimationSource } {
  const set = stageSource(source);
  return { key: set.key, source: set };
}

/** The stage's frames already decoded, for the first render: the sharp set when it is whole (bug 8), else the stage set. */
function knownStage(source: AnimationSource | null): PlayableAnimation<ImageBitmap> | null {
  if (!source) return null;
  const sharp = sharpStageSource(source);
  return (sharp && framesComplete(sharp.key) ? knownFrames(sharp.key) : null) ?? knownFrames(stageSet(source).key);
}

// ---------- an item as a cape to show ----------

/**
 * An owned cape item as the stage shows it: its poster at once (once loaded), then, with `motion`, its frames. Null for
 * no item, an item that isn't a cape, or while its poster loads (the stage keeps what it shows meanwhile).
 */
export function useItemCape(uuid: string, item: StoreItem | null, motion: boolean): ShownCape<ImageBitmap> | null {
  const cape = item?.kind === "cape" ? item : null;
  const key = cape ? textureKey(uuid, cape) : null;
  const { url } = useStoreTexture(uuid, cape);
  const source = useMemo(() => storeAnimation(uuid, cape), [uuid, key]); // eslint-disable-line react-hooks/exhaustive-deps
  const [frames, setFrames] = useState<{ key: string; set: string; animation: PlayableAnimation<ImageBitmap> } | null>(null);
  // The set shown is kept while it is (see capeFrames.ts holdFrames).
  useEffect(() => (frames ? holdFrames(frames.set) : undefined), [frames?.set]); // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => {
    if (!source || !motion) return;
    let cancelled = false;
    const set = stageSet(source);
    const sharp = sharpStageSource(source);
    // Already whole (shown before): the sharp set at once.
    if (sharp && framesComplete(sharp.key)) {
      previewFrames(sharp).then((animation) => !cancelled && setFrames({ key: source.key, set: sharp.key, animation }), () => {});
      return () => {
        cancelled = true;
      };
    }
    previewFrames(set.source).then(
      (animation) => {
        if (cancelled) return;
        setFrames({ key: source.key, set: set.key, animation });
        if (!sharp) return;
        // Bug 8 (1.0.9): an HD cape's 16 px-per-unit set plays first (a quarter of the bytes), then its full strips at 32 px
        // per unit take over once every one is in (never mid-loop on a held frame): sharp on YOUR PLAYER, as in game.
        previewFrames(sharp).then(
          (full) =>
            stripsDone(full.strips).then(
              () => !cancelled && setFrames({ key: source.key, set: sharp.key, animation: full }),
              () => {},
            ),
          () => {},
        );
      },
      () => {},
    );
    return () => {
      cancelled = true;
    };
  }, [source, motion]);
  const animation = frames && frames.key === key ? frames.animation : motion ? knownStage(source) : null;
  return useMemo(
    () => (cape && key && url ? { source: "flint", url, cosmeticId: cape.cosmeticId, key, animation } : null),
    [key, url, animation], // eslint-disable-line react-hooks/exhaustive-deps
  );
}

// ---------- the worn cape, sharp on a big preview ----------

/**
 * The sharp set of a worn HD cape as `useDisplayedCape` shows it: its full strips (`store_cape_strip`), keyed as the Store
 * page's stage keys the same item ({@link textureKey}), so Home, the Skins page and YOUR PLAYER share one decode. Null for
 * anything else (no Flint cape, still art, art that is already its own size).
 */
function wornSharpSource(uuid: string | null | undefined, cape: ShownCape<ImageBitmap>): AnimationSource | null {
  if (!uuid || cape.source !== "flint" || !cape.full || !isPlayable(cape.full)) return null;
  const { cosmeticId } = cape;
  return sharpStageSource({ key: `${uuid}:${cape.key}`, manifest: cape.full, strip: (index) => api.storeCapeStrip(uuid, cosmeticId, index, false) });
}

/**
 * Bug 8 (1.0.9): `cape` (from `useDisplayedCape`: an HD cape plays the Store's 16 px-per-unit copy) with its full 32 px-per-unit
 * strips instead while `wanted` (the preview plays and draws the cape past one device pixel per texel of that copy:
 * lib/capeTexture.ts `createCapeDriver`'s `onSharpWanted`): the same swap as YOUR PLAYER's. The light set plays until every
 * full strip is in, never a held frame mid-loop. The sets live with the stage's (capeFrames.ts): one is held while a preview
 * shows it, and all previews together keep at most one sharp set that none shows. Returns `cape` itself otherwise.
 */
export function useSharpCape(uuid: string | null | undefined, cape: ShownCape<ImageBitmap>, wanted: boolean): ShownCape<ImageBitmap> {
  const full = cape.source === "flint" ? cape.full : undefined;
  const flintKey = cape.source === "flint" ? cape.key : null;
  const sharp = useMemo(() => wornSharpSource(uuid, cape), [uuid, flintKey, full]); // eslint-disable-line react-hooks/exhaustive-deps
  const on = wanted && !!sharp && cape.source === "flint" && !!cape.animation;
  const [done, setDone] = useState<string | null>(null);
  useEffect(() => {
    if (!on || !sharp) return;
    let cancelled = false;
    previewFrames(sharp).then(
      (set) =>
        stripsDone(set.strips).then(
          () => !cancelled && setDone(sharp.key),
          () => {},
        ),
      () => {},
    );
    return () => {
      cancelled = true;
    };
  }, [on, sharp]);
  // Only a whole set still kept (never one freed meanwhile, whose strips are closed).
  const set = on && sharp && (done === sharp.key || framesComplete(sharp.key)) ? knownFrames(sharp.key) : null;
  // The set shown is held while it is (capeFrames.ts holdFrames); let go, it is one a preview may keep.
  useEffect(() => (set && sharp ? holdFrames(sharp.key) : undefined), [set, sharp]);
  return useMemo(() => (set && cape.source === "flint" ? { ...cape, animation: set } : cape), [cape, set]);
}
