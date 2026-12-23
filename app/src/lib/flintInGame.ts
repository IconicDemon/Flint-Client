import type { Profile } from "./api";

/**
 * Whether Flint's in-game runtime goes into a profile's game (src-tauri/src/runtime.rs `wanted`):
 * - "on": Fabric, Settings → "Flint main menu in Minecraft" on and the profile's own choice on (the default);
 * - "off": the player chose "Launcher only" in Edit profile (their own mods only; Flint still starts the game);
 * - "allOff": Settings turns Flint's menu off for every profile;
 * - "none": not a Fabric profile, so Flint has nothing to put in the game and Edit profile offers no choice.
 */
export type FlintInGame = "on" | "off" | "allOff" | "none";

export function flintInGame(profile: Pick<Profile, "loader" | "flintInGame">, inGameMenu: boolean): FlintInGame {
  if (profile.loader !== "fabric") return "none";
  if (!inGameMenu) return "allOff";
  return profileWantsFlint(profile) ? "on" : "off";
}

/** The profile's own choice: on unless it was turned off (data.rs stores only an off). */
export function profileWantsFlint(profile: Pick<Profile, "flintInGame">): boolean {
  return profile.flintInGame !== false;
}
