import type { PlaySession } from "./playStats";

/**
 * What the sessions store holds: the list (null until a load ends), whether loading it has given up, and whether that is
 * because a newer Flint saved it (`newer`: no retry can help; its sessions are kept until that Flint is back).
 */
export type SessionsState = { sessions: PlaySession[] | null; failed: boolean; newer: boolean };

/** How playstats.rs's error for a list from a newer Flint starts (NEWER_ERROR). */
export const NEWER_ERROR = "newer-flint:";
const isNewer = (error: unknown) => String(error instanceof Error ? error.message : error).startsWith(NEWER_ERROR);

/** Tries after the first failure: 2 s, 4 s and 6 s later. */
export const SESSION_RETRIES = 3;
const NONE = Symbol("none");

/**
 * The play sessions, loaded for a key and shared. A newer key reloads them once the current load ends. A failed load
 * keeps what was shown and tries again a few times; then it stops (`failed`) until the key changes or `retry()` is
 * called (Playtime's Try again), so a list that can't be read never turns into a loop of reads.
 */
export function sessionStore(fetch: () => Promise<PlaySession[]>, later: (run: () => void, ms: number) => void, onLoaded?: (sessions: PlaySession[]) => void) {
  let state: SessionsState = { sessions: null, failed: false, newer: false };
  let loading = false;
  let loadedKey: unknown = undefined;
  let wantedKey: unknown = undefined;
  let failures = 0;
  let gaveUpFor: unknown = NONE;
  const listeners = new Set<() => void>();
  const set = (next: SessionsState) => {
    state = next;
    for (const l of listeners) l();
  };

  function load(key: unknown, force = false) {
    wantedKey = key;
    if (loading) return;
    if (!force && Object.is(key, gaveUpFor)) return;
    if (!force && state.sessions && Object.is(key, loadedKey)) return;
    if (gaveUpFor !== NONE) {
      // A new key or Try again: a fresh round of tries.
      gaveUpFor = NONE;
      failures = 0;
      if (state.failed) set({ ...state, failed: false, newer: false });
    }
    loading = true;
    loadedKey = key;
    fetch()
      .then(
        (sessions) => {
          failures = 0;
          set({ sessions, failed: false, newer: false });
          onLoaded?.(sessions);
        },
        (error) => {
          loadedKey = undefined;
          failures++;
          // A newer Flint's list reads the same every time: stop at once (a new key, after a game, tries again).
          const newer = isNewer(error);
          if (newer || failures > SESSION_RETRIES) {
            gaveUpFor = key;
            set({ ...state, failed: true, newer });
          }
        },
      )
      .finally(() => {
        loading = false;
        if (loadedKey !== undefined) {
          // A newer key came in while this load ran: load again for it.
          if (!Object.is(wantedKey, loadedKey)) load(wantedKey);
        } else if (gaveUpFor === NONE) {
          later(() => load(wantedKey), 2000 * failures);
        } else if (!Object.is(wantedKey, gaveUpFor)) {
          load(wantedKey);
        }
      });
  }

  return {
    load,
    /** Try again after giving up (or at any time): one fresh round for the current key. */
    retry: () => load(wantedKey, true),
    get: () => state,
    subscribe: (l: () => void) => {
      listeners.add(l);
      return () => {
        listeners.delete(l);
      };
    },
  };
}
