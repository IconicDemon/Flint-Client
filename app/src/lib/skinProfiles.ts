// The Skins page's capes panel: the account's last Minecraft profile this run. A visit shows it at once and checks again
// quietly; before (R13), every visit showed a spinner while the profile was fetched from Minecraft again (~0.5 s). The
// active account's profile is also fetched once after start-up (never asking for the saved sign-in: `interactive`
// false), so the first visit has it too.
import type { SkinProfile, SkinProfileResult } from "./api.ts";

export const shownProfiles = new Map<string, SkinProfile>();
const asked = new Set<string>();

/** Fetches `uuid`'s profile ahead into the panel's memory, once per account per run; a failure or "locked" keeps nothing. */
export function prefetchSkinProfile(uuid: string | null, qa: boolean, fetch: (uuid: string, interactive: boolean) => Promise<SkinProfileResult>, cache = shownProfiles, once = asked) {
  if (!uuid || qa || cache.has(uuid) || once.has(uuid)) return Promise.resolve();
  once.add(uuid);
  return fetch(uuid, false)
    .then((result) => {
      if (!("locked" in result) && !cache.has(uuid)) cache.set(uuid, result);
    })
    .catch(() => {});
}
