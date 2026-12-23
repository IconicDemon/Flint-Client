/** A row or a list on screen, top and bottom in the same coordinates. */
export type Span = { top: number; bottom: number };

/** Within this of the end of the list, the list is at its newest message. */
export const AT_BOTTOM = 8;

/**
 * Where the newest message is against the list that shows it. `below` is how far the list can still scroll down.
 * - `inView`: it counts as seen. The list is at its end, or the message's bottom edge is in view and either its top is in
 *   view too or it is about as tall as the list or taller (a big picture, a long paragraph): all of it a player can see at once.
 * - `out`: none of it is in view, and the list is not at its end.
 */
export function newestInView(row: Span | null, view: Span, below: number): { inView: boolean; out: boolean } {
  if (!row) return { inView: true, out: false };
  const atBottom = below < AT_BOTTOM;
  const tall = row.bottom - row.top >= view.bottom - view.top - 16;
  const bottomIn = row.bottom <= view.bottom + 1 && row.bottom > view.top;
  const inView = atBottom || (bottomIn && (row.top >= view.top - 1 || tall));
  const out = !atBottom && (row.top >= view.bottom - 1 || row.bottom <= view.top + 1);
  return { inView, out };
}
