/** How long a freshly opened chat stays on its newest message while pictures decode and late rows arrive, unless the player acts. */
const SETTLE_MS = 4000;

/**
 * Opens a chat on its newest message, like any messenger: the list scrolled to the bottom, no extra space under it. A tall
 * picture higher up simply sits partly under the list's top fade. Keeps the list on the newest for a moment while pictures
 * load or rows arrive late (they change the heights), and stops as soon as the player scrolls, clicks or types. `el` is
 * the scrolling message list; its rows are its children. Returns the stop.
 */
export function openAtNewest(el: HTMLElement): () => void {
  const toNewest = () => {
    el.scrollTop = el.scrollHeight;
  };
  toNewest();
  let stopped = false;
  const watch = new ResizeObserver(() => {
    if (!stopped) toNewest();
  });
  const track = () => {
    for (const row of Array.from(el.children)) watch.observe(row);
  };
  track();
  const added = new MutationObserver(track);
  added.observe(el, { childList: true });
  const stop = () => {
    if (stopped) return;
    stopped = true;
    watch.disconnect();
    added.disconnect();
    el.removeEventListener("wheel", stop);
    el.removeEventListener("pointerdown", stop);
    el.removeEventListener("keydown", stop);
    clearTimeout(timer);
  };
  el.addEventListener("wheel", stop, { passive: true });
  el.addEventListener("pointerdown", stop);
  el.addEventListener("keydown", stop);
  const timer = setTimeout(stop, SETTLE_MS);
  return stop;
}
