import { createContext, useContext, useEffect, useRef, useState, type CSSProperties, type ReactNode } from "react";
import { studioShot, type ShotKind } from "../../lib/studioShot";
import { useStoreTexture } from "../store/storeCape";
import type { StoreItem } from "../../lib/storeSync";
import { ItemArt } from "./ItemArt";
import "../../styles/studio.css";

/**
 * The studio stage (1.0.9 v2, redesign-109 store-cosmetics-v2.md section 1): ONE backdrop for every player and product
 * render: one flat neutral surface and a plain contact shadow under the feet (owner rule 12-20: no glows, colour washes,
 * vignettes or patterns behind anything). Never a screenshot or a scene behind a character.
 */
export function StudioStage({ variant, children, className = "", style }: { variant: "card" | "slab" | "hero" | "stage" | "well"; children?: ReactNode; className?: string; style?: CSSProperties }) {
  return (
    <span className={`st-stage is-${variant} ${className}`} style={style}>
      <span className="st-shadow" aria-hidden />
      <span className="st-render">{children}</span>
    </span>
  );
}

/**
 * The signed-in player's own skin for every worn shot under it (owner, 12-20: one picture per item, the player wearing it;
 * the neutral figure only when there is no skin). Wardrobe and Store provide it.
 */
const PlayerSkin = createContext<{ skin: string | null; slim: boolean }>({ skin: null, slim: false });

export function PlayerSkinProvider({ skin, slim, children }: { skin: string | null; slim: boolean; children: ReactNode }) {
  const [value, setValue] = useState({ skin, slim });
  useEffect(() => setValue((v) => (v.skin === skin && v.slim === slim ? v : { skin, slim })), [skin, slim]);
  return <PlayerSkin.Provider value={value}>{children}</PlayerSkin.Provider>;
}

/** Whether an element is on screen (or within 200 px of it); once seen, stays true. */
function useSeen(ref: React.RefObject<HTMLElement | null>): boolean {
  const [seen, setSeen] = useState(false);
  useEffect(() => {
    const el = ref.current;
    if (!el || seen) return;
    if (typeof IntersectionObserver === "undefined") {
      setSeen(true);
      return;
    }
    const observer = new IntersectionObserver(([entry]) => entry.isIntersecting && setSeen(true), { rootMargin: "200px" });
    observer.observe(el);
    return () => observer.disconnect();
  }, [ref, seen]);
  return seen;
}

/** An element's size in CSS pixels, following it. */
function useBox(ref: React.RefObject<HTMLElement | null>): { width: number; height: number } {
  const [box, setBox] = useState({ width: 0, height: 0 });
  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    const measure = () => {
      const r = el.getBoundingClientRect();
      // Whole-number steps of 8 px, so a grid resizing by a pixel doesn't redraw every shot.
      const width = Math.round(r.width / 8) * 8;
      const height = Math.round(r.height / 8) * 8;
      setBox((b) => (b.width === width && b.height === height ? b : { width, height }));
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(el);
    return () => observer.disconnect();
  }, [ref]);
  return box;
}

/**
 * A still shot of `cape` (or nothing on the back) as `kind` frames it, drawn once its box first comes on screen, at the
 * box's own size in device pixels: the box's ref and the shot (null until drawn).
 */
function useShot(kind: ShotKind, cape: string | null, ready: boolean, skin: string | null, slim: boolean) {
  const box = useRef<HTMLSpanElement>(null);
  const seen = useSeen(box);
  const size = useBox(box);
  const [shot, setShot] = useState<{ key: string; src: string; cape: string | null } | null>(null);
  const dpr = Math.min(2, Math.max(1, window.devicePixelRatio || 1));
  const key = ready && size.width && size.height ? `${kind}|${size.width}x${size.height}|${cape ? `${cape.length}|${cape.slice(-32)}` : "none"}|${skin ? `${skin.length}|${skin.slice(-32)}` : "m"}|${slim}` : null;
  useEffect(() => {
    if (!seen || !key) return;
    let live = true;
    const left = new AbortController();
    studioShot(kind, cape, size.width * dpr, size.height * dpr, skin, slim, left.signal).then(
      (src) => live && setShot({ key, src, cape }),
      () => {},
    );
    return () => {
      live = false;
      left.abort();
    };
    // `key` names the textures, the framing and the size.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [seen, key]);
  // The last shot of the same cape stays up while a new one draws (a resize, the skin arriving, a re-render after a theme
  // change or a selection): a tile never flashes empty. Another cape never shows the previous one's shot.
  return { box, src: shot && ready && shot.cape === cape ? shot.src : null };
}

/**
 * A cape item as a still 3D shot on the studio stage: worn by the player from behind (`card`, `hero`; their own skin from
 * PlayerSkinProvider, the neutral figure without one), or the cape alone as a slab (`slab`, no longer used by the Store or
 * Wardrobe). Drawn when it first comes on screen, at its own size in device pixels; until then the stage shows
 * alone. Any other item (wings, hats, pets…) shows its own art centred on the same stage.
 */
export function StudioArt({ uuid, item, kind, motion, play = false, variant, skin: skinProp, slim: slimProp }: { uuid: string; item: StoreItem; kind: ShotKind; motion: boolean; play?: boolean; variant?: "card" | "slab" | "hero" | "well"; skin?: string | null; slim?: boolean }) {
  const player = useContext(PlayerSkin);
  const skin = kind === "slab" ? null : skinProp !== undefined ? skinProp : player.skin;
  const slim = kind === "slab" ? false : (slimProp ?? player.slim);
  const wanted = item.kind === "cape" && item.asset?.hasTexture !== false ? item : null;
  const { url, error } = useStoreTexture(uuid, wanted);
  // A cape whose texture can't be had (removed, offline) keeps the item's own art instead of an empty stage.
  const cape = error ? null : wanted;
  const { box, src } = useShot(kind, url, !!cape && !!url, skin, slim);
  return (
    <StudioStage variant={variant ?? kind} className={cape ? "has-shot" : "has-art"}>
      <span ref={box} className="st-shot-box">
        {cape ? src && <img className="st-shot" src={src} alt="" draggable={false} /> : <ItemArt uuid={uuid} item={item} motion={motion} play={play} />}
      </span>
    </StudioStage>
  );
}

/** The player with nothing on the back (the wardrobe's "No cape" tile), on the studio stage. */
export function PlayerStudio({ skin, slim }: { skin: string | null; slim: boolean }) {
  const { box, src } = useShot("card", null, !!skin, skin, slim);
  return (
    <StudioStage variant="card" className="has-shot">
      <span ref={box} className="st-shot-box">
        {src && <img className="st-shot" src={src} alt="" draggable={false} />}
      </span>
    </StudioStage>
  );
}

/**
 * The featured hero's art: one picture, the player wearing the cape (owner, 12-20: never the flat cape beside the worn
 * one), centred in the stage's right side on its contact shadow. The page's text sits over the stage's left side.
 */
export function CapeHeroArt({ uuid, item, children }: { uuid: string; item: StoreItem; children?: ReactNode }) {
  const { url } = useStoreTexture(uuid, item);
  const player = useContext(PlayerSkin);
  const worn = useShot("hero", url, !!url, player.skin, player.slim);
  return (
    <StudioStage variant="hero" className="st-hero">
      <span className="st-hero-worn">
        <span className="st-hero-shadow" aria-hidden />
        <span ref={worn.box} className="st-shot-box">
          {worn.src && <img className="st-shot" src={worn.src} alt="" draggable={false} />}
        </span>
      </span>
      {children}
    </StudioStage>
  );
}
