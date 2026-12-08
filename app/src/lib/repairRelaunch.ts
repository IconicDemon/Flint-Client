import type { RepairResult } from "./api";

/**
 * Whether Fix-it starts the game again by itself once Repair is done (repair.rs): only when it changed something and
 * nothing it found is left, so the player never presses Play twice, and a failure Repair couldn't fix is never retried in
 * a loop (the next Fix-it reads the new failure instead).
 */
export function relaunchAfter(result: Pick<RepairResult, "fixed" | "remaining"> | null): boolean {
  return !!result && result.fixed.length > 0 && result.remaining.length === 0;
}
