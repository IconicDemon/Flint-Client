import { useEffect, useLayoutEffect, useRef, useState } from "react";
import meritStar from "../../../assets/brand/merit-star-23.png";

/** The screen's device-pixel ratio, kept current when the window moves to another screen or the zoom changes. */
function useDevicePixelRatio(): number {
  const [dpr, setDpr] = useState(() => window.devicePixelRatio || 1);
  useEffect(() => {
    let query: MediaQueryList | null = null;
    const update = () => {
      const now = window.devicePixelRatio || 1;
      setDpr(now);
      query?.removeEventListener("change", update);
      query = window.matchMedia(`(resolution: ${now}dppx)`);
      query.addEventListener("change", update);
    };
    update();
    window.addEventListener("resize", update);
    return () => {
      window.removeEventListener("resize", update);
      query?.removeEventListener("change", update);
    };
  }, []);
  return dpr;
}

/**
 * The owner's gold pixel Merit star, as drawn: never recoloured, and only ever shown at a whole multiple of its 23 px art
 * in screen pixels (CSS px × DPR), so every art pixel is a whole block of screen pixels. `near` is the CSS size it should
 * be close to; the multiple nearest it wins (at least 1).
 */
export function MeritStar({ near = 18 }: { near?: number }) {
  const dpr = useDevicePixelRatio();
  const scale = Math.max(1, Math.round((near * dpr) / 23));
  const size = (23 * scale) / dpr;
  const img = useRef<HTMLImageElement>(null);
  // Its top-left corner on a whole screen pixel too (layout can land it on 0.4 of one at 125 %): nudge it by the
  // remainder, measured again whenever the row around it changes size or the pane scrolls.
  useLayoutEffect(() => {
    const el = img.current;
    const row = el?.parentElement;
    if (!el || !row) return;
    const snap = () => {
      el.style.translate = "";
      const r = el.getBoundingClientRect();
      const dx = (Math.round(r.left * dpr) - r.left * dpr) / dpr;
      const dy = (Math.round(r.top * dpr) - r.top * dpr) / dpr;
      if (Math.abs(dx) > 0.001 || Math.abs(dy) > 0.001) el.style.translate = `${dx}px ${dy}px`;
    };
    snap();
    // Its row, its card and everything above it in the pane (recent chats arriving, a font loading) can move it
    // without the row itself changing size: watch those too, and look again once fonts and late rows have settled.
    const watch = new ResizeObserver(snap);
    watch.observe(row);
    const card = el.closest("section");
    if (card) watch.observe(card);
    const content = el.closest(".scroll")?.firstElementChild;
    if (content) watch.observe(content);
    const later = [60, 400, 1200].map((ms) => setTimeout(snap, ms));
    void document.fonts?.ready.then(snap);
    window.addEventListener("resize", snap);
    // A scroll of the pane moves it by whole CSS px, which at 125 % are not whole screen pixels.
    window.addEventListener("scroll", snap, { capture: true, passive: true });
    return () => {
      later.forEach(clearTimeout);
      watch.disconnect();
      window.removeEventListener("resize", snap);
      window.removeEventListener("scroll", snap, { capture: true });
    };
  }, [dpr, size]);
  return <img ref={img} className="merit-pixel" src={meritStar} style={{ width: size, height: size }} alt="" aria-hidden draggable={false} />;
}
