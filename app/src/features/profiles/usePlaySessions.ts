import { useEffect, useSyncExternalStore } from "react";
import { api } from "../../lib/api";
import { sessionStore, type SessionsState } from "../../lib/playSessionsStore";
import type { PlaySession } from "../../lib/playStats";

/*
 * The recorded play sessions, loaded once and shared: the profile card and the Playtime dialog read the same list (and
 * so, through profilePlay(), the same numbers). `refreshKey` reloads them when it changes, for example when a profile's
 * last launch moves after a game closes. A list that can't be read is tried a few times, then waits for Try again
 * (lib/playSessionsStore.ts).
 */
const store = sessionStore(
  () => api.playSessions(),
  (run, ms) => void window.setTimeout(run, ms),
  (s) => savePlayHint({ play: s.some((x) => x.seconds > 0) }),
);
const sessionsOnly = () => store.get().sessions;

/** The recorded sessions (null until the first load ends). */
export function usePlaySessions(refreshKey: unknown, enabled = true): PlaySession[] | null {
  const value = useSyncExternalStore(store.subscribe, sessionsOnly);
  useEffect(() => {
    if (enabled) store.load(refreshKey);
  }, [refreshKey, enabled]);
  return value;
}

/** The sessions, whether loading them gave up, and Try again (for Playtime's error state). */
export function usePlaySessionsState(refreshKey: unknown, enabled = true): SessionsState & { retry: () => void } {
  const value = useSyncExternalStore(store.subscribe, store.get);
  useEffect(() => {
    if (enabled) store.load(refreshKey);
  }, [refreshKey, enabled]);
  return { ...value, retry: store.retry };
}

/** A key that changes whenever any profile's play changes (a launch or a closed game), to reload the sessions then. */
export function playKey(profiles: { lastPlayed?: number | null; playSeconds?: number }[]): string {
  let last = 0;
  let total = 0;
  for (const p of profiles) {
    last = Math.max(last, p.lastPlayed ?? 0);
    total += p.playSeconds ?? 0;
  }
  return `${last}:${total}`;
}

/**
 * What the last loaded play looked like: whether there was any, and how many ranked rows and whether a "before 1.0.9"
 * row the Playtime dialog showed for all profiles. Kept between starts so the header's Playtime button is there from the
 * first paint and the dialog's loading shape matches what arrives. Only a hint: the loaded list always decides.
 */
export type PlayShape = { play: boolean; rows: number; earlier: boolean };
const HINT_KEY = "flint-play-shape";

export function playHint(): Partial<PlayShape> {
  try {
    const v = JSON.parse(localStorage.getItem(HINT_KEY) ?? "{}");
    return v && typeof v === "object" ? v : {};
  } catch {
    return {};
  }
}

export function savePlayHint(part: Partial<PlayShape>) {
  try {
    localStorage.setItem(HINT_KEY, JSON.stringify({ ...playHint(), ...part }));
  } catch {
    // No storage (a locked-down WebView): the hint is only a nicety.
  }
}

/** Has anything been played? The loaded list if there is one, else the last start's answer, else the profiles' own count. */
export function hasPlay(list: PlaySession[] | null, profiles: { playSeconds?: number }[]): boolean {
  if (list) return list.some((s) => s.seconds > 0);
  return playHint().play ?? profiles.some((p) => (p.playSeconds ?? 0) > 0);
}
