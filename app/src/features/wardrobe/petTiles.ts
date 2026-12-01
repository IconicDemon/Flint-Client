/**
 * Pets alive in their tiles (petTiles3d.ts), with three.js loaded only when a pet tile first shows: the Store and the
 * wardrobe open without the 3D engine (~520 KB of script), and a pet's tile shows its picture until the engine is in.
 */
import type { PreviewModel } from "../store/StorePreview";

let engine: Promise<typeof import("./petTiles3d")> | null = null;

/** As petTiles3d's playPet: starts the pet in `canvas`; `ready` once it's drawn; the returned function stops it. */
export function playPet(canvas: HTMLCanvasElement, model: PreviewModel, ready: () => void): () => void {
  let stop: (() => void) | null = null;
  let stopped = false;
  engine ??= import("./petTiles3d");
  engine
    .then((m) => {
      if (!stopped) stop = m.playPet(canvas, model, ready);
    })
    .catch(() => {
      engine = null; // a failed load is tried again by the next tile
    });
  return () => {
    stopped = true;
    stop?.();
  };
}
