/** A colour measured for the cards, with the theme it was measured under. */
export type CardColour = { theme: string; colour: string };

/**
 * A card's colour as "#rrggbb": the theme's --surface-1 token (what every card but the active one has), read through a probe
 * without a transition inside `host`, so neither the active card's colour, a hover nor a card's colour fade can be measured.
 * Theme colours are OKLCH; a canvas turns the computed colour into sRGB.
 */
export function cardSurface(host: HTMLElement): string | null {
  const doc = host.ownerDocument;
  const probe = doc.createElement("span");
  probe.setAttribute("aria-hidden", "true");
  probe.style.cssText = "position:absolute;width:0;height:0;visibility:hidden;transition:none;background:var(--surface-1)";
  host.appendChild(probe);
  const background = doc.defaultView?.getComputedStyle(probe).backgroundColor ?? "";
  probe.remove();
  const paint = doc.createElement("canvas").getContext("2d", { willReadFrequently: true });
  if (!paint) return null;
  paint.fillStyle = background;
  paint.fillRect(0, 0, 1, 1);
  const [r, g, b] = paint.getImageData(0, 0, 1, 1).data;
  return `#${[r, g, b].map((v) => v.toString(16).padStart(2, "0")).join("")}`;
}

/**
 * Reads the cards' colour (`read`) now and again whenever `root`'s data-theme really changes, a frame later (`frame`), and
 * hands it on tagged with the theme it was read under. The theme lands after the picker renders (the settings provider applies
 * it in an effect, through a view transition), so reading on render would give the theme before. Returns the stop.
 */
export function watchCardSurface(
  root: HTMLElement,
  read: () => string | null,
  done: (measured: CardColour | null) => void,
  frame: { request: (run: () => void) => number; cancel: (id: number) => void } = {
    // Wrapped, not the bare functions: called as frame.request() they would get `frame` as `this` ("Illegal invocation").
    request: (run) => requestAnimationFrame(run),
    cancel: (id) => cancelAnimationFrame(id),
  },
): () => void {
  const measure = () => {
    const colour = read();
    done(colour ? { theme: root.dataset.theme ?? "", colour } : null);
  };
  measure();
  let pending = 0;
  const observer = new (root.ownerDocument.defaultView ?? window).MutationObserver(() => {
    frame.cancel(pending);
    pending = frame.request(measure);
  });
  observer.observe(root, { attributes: true, attributeFilter: ["data-theme"] });
  return () => {
    observer.disconnect();
    frame.cancel(pending);
  };
}

/** The measured colour, only when it was read under `theme` (during a theme change the old theme's colour would whiten or ink
 * the new theme's faces for a frame, which the cross-fade would show). */
export function cardFor(measured: CardColour | null, theme: string): string | null {
  return measured && measured.theme === theme ? measured.colour : null;
}
