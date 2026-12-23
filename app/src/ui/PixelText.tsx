import { useLayoutEffect, useRef, useState } from "react";
import { PIXEL_ADVANCE, PIXEL_EM, parseColor, partialPixels, sampleDots, thresholdAlpha, wrapWords } from "../lib/pixelText";

/** Canvas pixels a dot while the text is set: enough that each dot's centre is far from any blended edge. */
const SET = 8;

/**
 * Text in Monocraft with hard edges at any zoom: set once on an offscreen canvas at the font's own size (one pixel per
 * dot), every pixel made ink or nothing (lib/pixelText.ts), then drawn `scale` whole device pixels a dot, without
 * smoothing, on a canvas sized in device pixels and nudged onto the device-pixel grid. The box is the one the text had
 * (letters 6 dots wide, lines `lineDots` tall), so nothing around it moves. Words wrap to `maxLines`; a scale that doesn't
 * fit steps down a pixel at a time. Text the font has no letters for (another script) stays ordinary text.
 */
export function PixelText({ text, scale, lineDots, maxLines = 1, className }: { text: string; scale: number; lineDots: number; maxLines?: number; className: string }) {
  const host = useRef<HTMLSpanElement>(null);
  const canvas = useRef<HTMLCanvasElement>(null);
  const [asText, setAsText] = useState(false);

  useLayoutEffect(() => {
    const box = host.current;
    const view = canvas.current;
    if (!box || !view || asText) return;
    let alive = true;
    // Nothing is measured until Monocraft has loaded (an observer's first call comes before that).
    let ready = false;
    let drawnKey = "";
    let shown: { off: HTMLCanvasElement; w: number; h: number; k: number } | null = null;

    const paint = (deviceW: number, deviceH: number) => {
      if (!shown) return;
      if (view.width !== deviceW || view.height !== deviceH) {
        view.width = deviceW;
        view.height = deviceH;
      }
      const g = view.getContext("2d");
      if (!g) return;
      g.imageSmoothingEnabled = false;
      g.clearRect(0, 0, view.width, view.height);
      g.drawImage(shown.off, 0, 0, shown.w * shown.k, shown.h * shown.k);
    };

    const snap = () => {
      const dpr = window.devicePixelRatio || 1;
      view.style.translate = "";
      const r = view.getBoundingClientRect();
      const dx = (Math.round(r.left * dpr) - r.left * dpr) / dpr;
      const dy = (Math.round(r.top * dpr) - r.top * dpr) / dpr;
      view.style.translate = dx || dy ? `${dx}px ${dy}px` : "";
    };

    const layout = () => {
      if (!alive || !ready) return;
      const dpr = window.devicePixelRatio || 1;
      const color = getComputedStyle(box).color;
      const room = maxLines > 1 ? box.clientWidth : Infinity;
      const key = `${text}|${dpr}|${color}|${room}`;
      if (key === drawnKey) return snap();
      drawnKey = key;

      const measure = document.createElement("canvas").getContext("2d");
      if (!measure) return setAsText(true);
      measure.font = `${PIXEL_EM}px Monocraft`;
      // Every letter Monocraft has is 6 dots wide: anything else came from another font.
      if (Math.round(measure.measureText(text).width) !== PIXEL_ADVANCE * [...text].length) return setAsText(true);

      let k = Math.max(1, Math.floor(scale * dpr));
      let lines: string[] | null = null;
      for (; k >= 1; k--) {
        const maxChars = room === Infinity ? Infinity : Math.floor((Math.floor(room * dpr) / k + 1) / PIXEL_ADVANCE);
        lines = wrapWords(text, maxChars, maxLines);
        if (lines) break;
      }
      if (!lines) return setAsText(true);

      const w = PIXEL_ADVANCE * Math.max(...lines.map((l) => [...l].length));
      const h = lineDots * lines.length;
      // Set large (SET pixels a dot), then read one pixel per dot at the dot's centre: the native-size text, one pixel
      // per font dot, with nothing taken from the blended edges.
      const big = document.createElement("canvas");
      big.width = Math.max(1, w * SET);
      big.height = Math.max(1, h * SET);
      const gb = big.getContext("2d", { willReadFrequently: true });
      const off = document.createElement("canvas");
      off.width = Math.max(1, w);
      off.height = Math.max(1, h);
      const g = off.getContext("2d");
      if (!gb || !g) return setAsText(true);
      // The baseline on a whole dot: half the line, plus half of (ascent 10 dots - descent 2 dots).
      const draw = (shift: number) => {
        gb.clearRect(0, 0, big.width, big.height);
        gb.font = `${PIXEL_EM * SET}px Monocraft`;
        gb.fillStyle = "#fff";
        gb.textBaseline = "alphabetic";
        lines!.forEach((line, i) => gb.fillText(line, shift, (i * lineDots + lineDots / 2 + 4) * SET));
        return sampleDots(gb.getImageData(0, 0, big.width, big.height).data, big.width, SET, off.width, off.height);
      };
      // Monocraft centres each letter in its cell; take the placement whose dots read clean (the fewest half-inked).
      const at0 = draw(0);
      const atHalf = draw(SET / 2);
      const dots = partialPixels(atHalf) < partialPixels(at0) ? atHalf : at0;
      thresholdAlpha(dots, parseColor(color));
      g.putImageData(new ImageData(dots as Uint8ClampedArray<ArrayBuffer>, off.width, off.height), 0, 0);

      shown = { off, w, h, k };
      view.style.width = `${(w * k) / dpr}px`;
      view.style.height = `${(h * k) / dpr}px`;
      paint(w * k, h * k);
      snap();
    };

    const start = () => {
      ready = true;
      layout();
    };
    void document.fonts.load(`${PIXEL_EM}px Monocraft`).then(start, start);

    // The canvas's exact size in device pixels (rounding at odd zooms), so its bitmap maps one to one.
    let deviceBox: ResizeObserver | null = null;
    try {
      deviceBox = new ResizeObserver((entries) => {
        const size = entries[0]?.devicePixelContentBoxSize?.[0];
        if (!size || !shown) return;
        // The box is w·k by h·k device pixels by construction; a size off by a pixel (rounding) is used as it is. Any
        // other size means the display scale changed (the window moved to another monitor): set it again for the new one
        // (layout() redraws only when the scale really differs, so this can't loop).
        const want = [shown.w * shown.k, shown.h * shown.k];
        if (Math.abs(size.inlineSize - want[0]) <= 1 && Math.abs(size.blockSize - want[1]) <= 1) paint(size.inlineSize, size.blockSize);
        else layout();
      });
      deviceBox.observe(view, { box: "device-pixel-content-box" });
    } catch {
      deviceBox = null; // Not offered (older WebKit): the size set in layout() stands.
    }
    const room = new ResizeObserver(() => layout());
    room.observe(box);
    if (box.parentElement) room.observe(box.parentElement);
    // A theme or zoom change: new ink colour or a new scale.
    const theme = new MutationObserver(() => layout());
    theme.observe(document.documentElement, { attributes: true });
    // A query matches one scale and fires only on leaving it: after each change, watch the new scale (100% → 150% →
    // 125% all redraw).
    let zoom: MediaQueryList | null = null;
    const onZoom = () => {
      watchZoom();
      layout();
    };
    const watchZoom = () => {
      zoom?.removeEventListener("change", onZoom);
      zoom = matchMedia(`(resolution: ${window.devicePixelRatio || 1}dppx)`);
      zoom.addEventListener("change", onZoom);
    };
    watchZoom();
    return () => {
      alive = false;
      deviceBox?.disconnect();
      room.disconnect();
      theme.disconnect();
      zoom?.removeEventListener("change", onZoom);
    };
  }, [text, scale, lineDots, maxLines, asText]);

  return (
    <span ref={host} className={`${className} ${asText ? "" : "is-pixel"}`}>
      {asText ? text : <canvas ref={canvas} className="pixel-text" aria-hidden />}
    </span>
  );
}
