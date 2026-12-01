// Content added while Minecraft runs (src-tauri/src/content/livepacks.rs): resource packs, shader packs and data packs go
// into the running game at once; a new mod goes into the profile and applies the next time it starts (owner, 1.0.5).
import type { ContentKind } from "./api";

/** Iris, the shader loader: a mod, so a shader pack that brings it works from the next start. */
export const IRIS_PROJECT = "YL57xq9U";

/**
 * What an install means for the profile's game: `closed` when it isn't running (as always); `live` while it runs (`packs`:
 * resource and shader packs the game can turn on now, `datapack`: data packs, which load at the next /reload, `nextStart`:
 * mods in the install, which apply the next time the profile starts: `iris` when that is only the shader loader a shader
 * pack brings).
 */
export type LiveInstall = { state: "closed" } | { state: "live"; packs: number; datapack: boolean; nextStart: null | "mods" | "iris" };

export function liveInstall(running: boolean, items: readonly { kind: ContentKind; projectId: string }[]): LiveInstall {
  if (!running) return { state: "closed" };
  const mods = items.filter((i) => i.kind === "mod");
  const iris = mods.length > 0 && mods.every((m) => m.projectId === IRIS_PROJECT) && items.some((i) => i.kind === "shader");
  return {
    state: "live",
    packs: items.filter((i) => i.kind === "resourcepack" || i.kind === "shader").length,
    datapack: items.some((i) => i.kind === "datapack"),
    nextStart: mods.length === 0 ? null : iris ? "iris" : "mods",
  };
}

/** Whether an installed item can be removed while the game runs (packs can; mods need a restart). */
export const removableWhileRunning = (kind: ContentKind) => kind !== "mod";

/**
 * An install job's result when it went into a running game (content.rs `commit_staged`); `applies`: the game turns packs on by
 * itself (Flint's runtime is in it).
 */
export type LiveResult = { installed?: string[]; live?: { enable: boolean; datapack: boolean; applies?: boolean; restart?: boolean } | null };

/**
 * Which message the finished job's toast gives for a live install, or null for an ordinary one. `nextStart`: a mod went in,
 * which applies the next time the profile starts.
 */
export function liveOutcome(result: unknown): "on" | "listed" | "datapack" | "nextStart" | null {
  const live = (result as LiveResult | null | undefined)?.live;
  if (!live || typeof live !== "object") return null;
  if (live.restart === true) return "nextStart";
  if (live.datapack && !live.enable) return "datapack";
  return live.enable && live.applies !== false ? "on" : "listed";
}
