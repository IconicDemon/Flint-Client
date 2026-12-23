import { useEffect, useState } from "react";
import star23 from "../assets/brand/merit-star-23.png";
import star46 from "../assets/brand/merit-star-46.png";
import star69 from "../assets/brand/merit-star-69.png";
import star92 from "../assets/brand/merit-star-92.png";
import star115 from "../assets/brand/merit-star-115.png";
import star138 from "../assets/brand/merit-star-138.png";

/** The owner's Merit star at 1× to 6× (23 to 138 px), the same files as the Flint Store website (public/brand/merit). */
const STARS = [star23, star46, star69, star92, star115, star138];

/** The screen's pixels per CSS pixel, kept current when the window moves to another monitor or the zoom changes. */
function useDevicePixelRatio(): number {
  const [dpr, setDpr] = useState(() => window.devicePixelRatio || 1);
  useEffect(() => {
    const media = window.matchMedia(`(resolution: ${dpr}dppx)`);
    const changed = () => setDpr(window.devicePixelRatio || 1);
    media.addEventListener("change", changed);
    return () => media.removeEventListener("change", changed);
  }, [dpr]);
  return dpr;
}

/**
 * The Merit mark: the owner's pixel compass star (the website's MeritIcon). It is only ever drawn at a whole multiple of its
 * 23 px sprite in SCREEN pixels, one sprite file per multiple, so no pixel is ever resampled, smoothed or blurred: at 150 %
 * Windows scaling the 1× star is 15.33 CSS px and shows as exactly 23 screen pixels. `size` is the height it may take in the
 * line; a star taller than that overhangs above and below (its arms are thin) and never makes the line taller.
 */
export function MeritIcon({ size = 16 }: { size?: number }) {
  const dpr = useDevicePixelRatio();
  // The multiple nearest the wanted size (a tie goes to the smaller star), at least 1×; small sizes use the 23 px sprite.
  const wanted = (Math.max(size, 23) * dpr) / 23;
  const k = Math.min(STARS.length, Math.max(1, Math.ceil(wanted - 0.5)));
  const css = (23 * k) / dpr;
  const pull = Math.min(0, (size - css) / 2);
  return (
    <img
      className="fc-merit-icon"
      src={STARS[k - 1]}
      width={css}
      height={css}
      style={pull ? { marginBlock: pull } : undefined}
      alt=""
      draggable={false}
    />
  );
}
