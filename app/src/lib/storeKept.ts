/*
 * The Store page's answers kept across launcher runs (localStorage), so the page opened after a restart shows the last
 * catalog, Store Home, creators and the account's inventory at once and asks again quietly (stale-while-revalidate, as
 * within a run: lib/storeCache.ts). Nothing secret: the same answers the page shows. A kept answer is only ever a first
 * frame; the page always asks the Store again and the newer answer replaces it.
 *
 * Every read and write is guarded: a private window, a full or blocked storage, or a damaged entry just means no kept
 * answer (the page then loads as before).
 */

const PREFIX = "flint.store.kept.v1:";
/** A larger answer isn't kept (localStorage is about 5 MB for the whole launcher). */
const MAX_CHARS = 1_500_000;

/** The answer kept for `name`, or undefined. */
export function loadKept<T>(name: string): T | undefined {
  try {
    const text = globalThis.localStorage?.getItem(PREFIX + name);
    return text ? (JSON.parse(text) as T) : undefined;
  } catch {
    return undefined;
  }
}

/** Keeps `value` for `name` (or forgets it, for undefined/null). */
export function keep(name: string, value: unknown): void {
  try {
    const storage = globalThis.localStorage;
    if (!storage) return;
    if (value === undefined || value === null) {
      storage.removeItem(PREFIX + name);
      return;
    }
    const text = JSON.stringify(value);
    if (text.length > MAX_CHARS) storage.removeItem(PREFIX + name);
    else storage.setItem(PREFIX + name, text);
  } catch {
    // Full or blocked: nothing kept, which is only slower.
  }
}

/** The Store page's last answer per account (its inventory view), kept across runs. */
export type Kept<V> = {
  get(uuid: string): V | undefined;
  has(uuid: string): boolean;
  /** Whether the view is this run's answer (not only the one kept from an earlier run). */
  ofThisRun(uuid: string): boolean;
  set(uuid: string, view: V): void;
  delete(uuid: string): void;
};

/** `seen` hears every view this gives out (kept from an earlier run or set in this one). */
export function keptViews<V>(name: string, seen: (uuid: string, view: V) => void = () => {}): Kept<V> {
  const views = new Map<string, V>();
  const thisRun = new Set<string>();
  const key = (uuid: string) => `${name}:${uuid.toLowerCase()}`;
  const get = (uuid: string) => {
    if (!views.has(uuid)) {
      const kept = loadKept<V>(key(uuid));
      if (kept !== undefined) {
        views.set(uuid, kept);
        seen(uuid, kept);
      }
    }
    return views.get(uuid);
  };
  return {
    get,
    has: (uuid) => get(uuid) !== undefined,
    ofThisRun: (uuid) => thisRun.has(uuid),
    set(uuid, view) {
      views.set(uuid, view);
      seen(uuid, view);
      thisRun.add(uuid);
      keep(key(uuid), view);
    },
    delete(uuid) {
      views.delete(uuid);
      thisRun.delete(uuid);
      keep(key(uuid), undefined);
    },
  };
}
