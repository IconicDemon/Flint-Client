/**
 * Start-up safety net, app side. public/boot-guard.js (a plain script that runs before the app) shows recovery
 * choices on the start-up screen if the app never appears; `markBootMounted` tells it the app is on screen. The
 * root error boundary in main.tsx offers the same choices when the interface crashes while drawing.
 *
 * "Reset interface data" clears sessionStorage and only the localStorage keys below, which cache what the interface
 * showed last. Accounts, sign-in, settings, profiles and worlds are the backend's files and are never touched; outfits,
 * favourites and trusted link hosts are the player's own choices and are kept too. public/boot-guard.js has the same
 * lists (bootGuard.test.ts keeps them equal).
 */

export const UI_CACHE_KEYS: readonly string[] = ["flint-library-view", "flint.servers.icons.v1"];
export const UI_CACHE_PREFIXES: readonly string[] = ["flint.store.kept.v1:"];

/** The longest error message shown on a recovery screen. */
export const MAX_ERROR_MESSAGE = 300;

type BootGuard = { markMounted?: () => void };
type BootWindow = { __flintMounted?: boolean; __flintBootGuard?: BootGuard };

export function isUiCacheKey(key: string | null): boolean {
  if (typeof key !== "string") return false;
  return UI_CACHE_KEYS.includes(key) || UI_CACHE_PREFIXES.some((prefix) => key.startsWith(prefix));
}

type LocalStore = Pick<Storage, "length" | "key" | "removeItem">;

/** Clears `session` and the interface caches in `local`; returns the localStorage keys removed. Never throws. */
export function resetUiData(local: LocalStore | null | undefined, session: Pick<Storage, "clear"> | null | undefined): string[] {
  const removed: string[] = [];
  try {
    session?.clear();
  } catch {
    // Storage unavailable.
  }
  try {
    if (local) {
      for (let i = 0; i < local.length; i++) {
        const key = local.key(i);
        if (key !== null && isUiCacheKey(key)) removed.push(key);
      }
      for (const key of removed) local.removeItem(key);
    }
  } catch {
    // Storage unavailable.
  }
  return removed;
}

/** A one-line description of what was thrown, short enough for a recovery screen. */
export function shortErrorMessage(error: unknown): string {
  let text: string;
  try {
    text = error instanceof Error ? `${error.name}: ${error.message}` : String(error);
  } catch {
    text = "Unknown error";
  }
  const line = text.split("\n")[0];
  return line.length > MAX_ERROR_MESSAGE ? `${line.slice(0, MAX_ERROR_MESSAGE - 1)}…` : line;
}

/** Tells the start-up watchdog the app is on screen, so it never replaces it. */
export function markBootMounted(win: BootWindow | undefined = typeof window === "undefined" ? undefined : (window as BootWindow)) {
  if (!win) return;
  win.__flintMounted = true;
  try {
    win.__flintBootGuard?.markMounted?.();
  } catch {
    // The watchdog is optional; the flag alone stops it.
  }
}
