/**
 * Pixel's marks, derived from the brand's vector (ui/Logo.tsx) by rule rather than drawn by hand, so they can be made again
 * for any grid. The mark's box is stretched over the grid (Classic's footprint at the size the grid is used), each cell is
 * sampled 32 × 32, and the outline is the evenly stepped pixel diamond that best matches the vector's own raster:
 *
 * - a one-cell apex and a one-cell, one-row tip (no stem);
 * - widening by one cell a side every `up` rows (1 or 2, the same all the way) to the widest width, held as many rows as a
 *   step on one side of it (no shelf), then narrowing by one cell a side every `down` rows (1 or 2) to the tip;
 * - left/right symmetric about the apex's column.
 *
 * Of those outlines the one with the best intersection over union with the cells the vector covers at least half of is the
 * mark. Each cell takes the face (dark, light, core) covering most of it: the faces' boundaries follow the vector's
 * diagonals as a staircase. appIcons.ts `PIXEL_MASTERS` (and appicon.rs's copy) are this file's output; its test checks.
 */

const DIAMOND = [[256, 60], [351, 228], [256, 312], [161, 228]] as const;
const LIGHT = [[256, 60], [351, 228], [256, 186]] as const;
const CORE = [[239, 172], [318, 284], [239, 410], [194, 284]] as const;

type Kind = "d" | "l" | "c" | ".";

function inside(points: readonly (readonly [number, number])[], x: number, y: number): boolean {
  let hit = false;
  for (let i = 0, j = points.length - 1; i < points.length; j = i++) {
    const [xi, yi] = points[i];
    const [xj, yj] = points[j];
    if (yi > y !== yj > y && x < ((xj - xi) * (y - yi)) / (yj - yi) + xi) hit = !hit;
  }
  return hit;
}

const kindAt = (x: number, y: number): Kind => (inside(CORE, x, y) ? "c" : inside(LIGHT, x, y) ? "l" : inside(DIAMOND, x, y) ? "d" : ".");

/** How much of each cell each face covers (0..1), the mark's box (x 161–351, y 60–410) stretched over `rows` × `cols`. */
export function pixelCoverage(rows: number, cols: number): Record<Kind, number>[][] {
  const S = 32;
  const ux = 190 / cols;
  const uy = 350 / rows;
  const cells: Record<Kind, number>[][] = [];
  for (let r = 0; r < rows; r++) {
    const line: Record<Kind, number>[] = [];
    for (let c = 0; c < cols; c++) {
      const n: Record<Kind, number> = { d: 0, l: 0, c: 0, ".": 0 };
      for (let i = 0; i < S; i++) for (let j = 0; j < S; j++) n[kindAt(161 + (c + (i + 0.5) / S) * ux, 60 + (r + (j + 0.5) / S) * uy)] += 1 / (S * S);
      line.push(n);
    }
    cells.push(line);
  }
  return cells;
}

/** Every evenly stepped diamond `rows` tall and `cols` wide, as half-widths per row (0: the one-cell column). */
export function pixelDiamonds(rows: number, cols: number): number[][] {
  const mid = (cols - 1) / 2;
  const out: number[][] = [];
  for (let top = 1; top <= mid; top++)
    for (const up of [1, 2])
      for (const wide of [1, 2])
        for (const down of [1, 2]) {
          if (wide !== up && wide !== down) continue;
          const half = [0];
          for (let h = 1; h < top; h++) for (let k = 0; k < up; k++) half.push(h);
          for (let k = 0; k < wide; k++) half.push(top);
          for (let h = top - 1; h >= 1; h--) for (let k = 0; k < down; k++) half.push(h);
          half.push(0);
          if (half.length === rows) out.push(half);
        }
  return out;
}

/** A grid's cells against the vector's own raster (cells it covers at least half of): intersection over union. */
export function pixelIou(grid: readonly string[]): number {
  const cells = pixelCoverage(grid.length, grid[0].length);
  let both = 0;
  let any = 0;
  grid.forEach((line, r) =>
    [...line].forEach((kind, c) => {
      const on = kind !== ".";
      const hit = 1 - cells[r][c]["."] >= 0.5;
      if (on && hit) both++;
      if (on || hit) any++;
    }),
  );
  return both / any;
}

/** The Pixel mark `rows` tall and `cols` (odd) wide. */
export function derivePixelMark(rows: number, cols: number): string[] {
  const cells = pixelCoverage(rows, cols);
  const mid = (cols - 1) / 2;
  const score = (half: number[]) => {
    let both = 0;
    let any = 0;
    let soft = 0;
    let softAny = 0;
    for (let r = 0; r < rows; r++)
      for (let c = 0; c < cols; c++) {
        const on = Math.abs(c - mid) <= half[r] ? 1 : 0;
        const cover = 1 - cells[r][c]["."];
        both += on && cover >= 0.5 ? 1 : 0;
        any += on || cover >= 0.5 ? 1 : 0;
        soft += Math.min(on, cover);
        softAny += Math.max(on, cover);
      }
    // Ties go to the outline closer to the coverage itself.
    return both / any + 1e-6 * (soft / softAny);
  };
  const outlines = pixelDiamonds(rows, cols);
  if (!outlines.length) throw new Error(`no evenly stepped diamond is ${rows} rows tall and ${cols} wide`);
  const half = outlines.map((o) => ({ o, s: score(o) })).sort((a, b) => b.s - a.s)[0].o;
  return Array.from({ length: rows }, (_, r) => {
    let line = "";
    for (let c = 0; c < cols; c++) {
      if (Math.abs(c - mid) > half[r]) {
        line += ".";
        continue;
      }
      // The face covering most of the cell; a cell the outline filled where the vector barely reaches takes its neighbours'.
      const n = { d: 0, l: 0, c: 0 };
      for (let rr = r - 1; rr <= r + 1; rr++)
        for (let cc = c - 1; cc <= c + 1; cc++) {
          const cell = cells[rr]?.[cc];
          if (!cell) continue;
          const weight = rr === r && cc === c ? 1000 : 1;
          for (const k of ["d", "l", "c"] as const) n[k] += cell[k] * weight;
        }
      line += (["c", "l", "d"] as const).slice().sort((a, b) => n[b] - n[a])[0];
    }
    return line;
  });
}
