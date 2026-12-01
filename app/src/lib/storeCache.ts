/*
 * The Cosmetics/Store page's answers kept between visits (stale-while-revalidate): a page opened again shows the last
 * answer at once and asks again quietly; a new answer that says the same thing changes nothing (no re-render, no remount).
 * One request at a time per key, so the page and its preload never ask twice. Pure apart from the timers: Node tests run it.
 */

type Entry<T> = { value: T | undefined; sig: string | null; at: number; loading: Promise<T> | null; listeners: Set<(value: T) => void> };

const entries = new Map<string, Entry<unknown>>();
/** An answer younger than this is shown without asking again. */
export const FRESH_MS = 30_000;

function entry<T>(key: string): Entry<T> {
  let e = entries.get(key) as Entry<T> | undefined;
  if (!e) {
    e = { value: undefined, sig: null, at: 0, loading: null, listeners: new Set() };
    entries.set(key, e as Entry<unknown>);
  }
  return e;
}

const signature = (value: unknown) => {
  try {
    return JSON.stringify(value);
  } catch {
    return null;
  }
};

/** The answer kept for `key`, or undefined before the first one. */
export const cached = <T>(key: string): T | undefined => entry<T>(key).value;

/**
 * Starts `key` with an answer kept from an earlier run (lib/storeKept.ts): shown at once, but never fresh (the next
 * revalidate asks again). Does nothing once the key has an answer of this run.
 */
export function hydrate<T>(key: string, value: T | undefined): void {
  const e = entry<T>(key);
  if (value === undefined || e.value !== undefined) return;
  e.value = value;
  e.sig = signature(value);
  e.at = 0;
}

/** Keeps `value` for `key` (as an answer would), telling the page only when it changed. */
export function remember<T>(key: string, value: T, now = Date.now()): void {
  const e = entry<T>(key);
  e.at = now;
  const sig = signature(value);
  if (e.value !== undefined && sig !== null && sig === e.sig) return;
  e.value = value;
  e.sig = sig;
  e.listeners.forEach((l) => l(value));
}

/**
 * Asks `load` for `key` unless a request is under way or (without `force`) the kept answer is fresh. Resolves with the
 * answer kept afterwards (the previous one when the request fails and there is one).
 */
export function revalidate<T>(key: string, load: () => Promise<T>, { force = false, now = Date.now() }: { force?: boolean; now?: number } = {}): Promise<T | undefined> {
  const e = entry<T>(key);
  if (e.loading) return e.loading;
  if (!force && e.value !== undefined && now - e.at < FRESH_MS) return Promise.resolve(e.value);
  const loading = load().then(
    (value) => {
      remember(key, value);
      return value;
    },
    (error) => {
      if (e.value !== undefined) return e.value;
      throw error;
    },
  );
  e.loading = loading;
  const done = () => {
    if (e.loading === loading) e.loading = null;
  };
  loading.then(done, done);
  return loading;
}

/** Calls `listener` with each changed answer for `key`; returns the way to stop. */
export function subscribe<T>(key: string, listener: (value: T) => void): () => void {
  const e = entry<T>(key);
  e.listeners.add(listener);
  return () => void e.listeners.delete(listener);
}

/** Forgets everything (tests; a signed-out account). */
export function forgetAll(prefix = ""): void {
  for (const key of [...entries.keys()]) if (key.startsWith(prefix)) entries.delete(key);
}
