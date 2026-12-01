/** What Home's launch panel started with its own click (Play, Install/Resume or Stop). */
export type LaunchAction = { kind: "install" | "launch" | "stop"; seq: number; profileId: string; at: number };

/**
 * The panel's in-flight action as seen by `profileId`. The panel stays mounted when the player
 * switches profiles, so an install or launch still running on profile A must not show "Starting"
 * on profile B or swallow B's Play click.
 */
export function actionFor(action: LaunchAction | null, profileId: string | undefined): LaunchAction | null {
  return action && action.profileId === profileId ? action : null;
}

/** How long after the panel's own Play click a second click counts as part of a double-click. */
export const DOUBLE_CLICK_MS = 1500;

/**
 * Whether a click on the primary button pauses the running check or download. A launch shows its
 * file check as "Starting" (not "Pause"), so a second click right after Play (a double-click) is
 * ignored instead of silently cancelling the launch it just started; a launch that stays stuck on
 * a slow network can still be stopped by clicking again later.
 */
export function mayPause(liveState: string, action: LaunchAction | null, now: number): boolean {
  if (liveState !== "downloading" && liveState !== "checking") return false;
  if (action?.kind === "launch" && liveState === "checking" && now - action.at < DOUBLE_CLICK_MS) return false;
  return true;
}
