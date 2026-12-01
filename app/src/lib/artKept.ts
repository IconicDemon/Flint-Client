/*
 * Store pictures (verified textures as data URLs) kept across launcher runs in IndexedDB, so a restarted launcher shows
 * the Store's cards at once instead of asking the backend for each picture again (a disk read, a SHA-256 and a base64
 * copy per picture there, or a download when the backend's own cache doesn't have it).
 *
 * The key is features/store/storeCape.ts's `textureKey`: account (or shop/community), item, approved asset id and
 * version. A new approved texture is a new key, so a kept picture is never an outdated one. At most KEPT pictures; the
 * least recently written go first. Every failure (no IndexedDB, blocked storage, a damaged database) only means "not
 * kept": the caller asks the backend as before.
 */

const DB = "flint-store-art";
const STORE = "art";
const KEPT = 300;
/** A larger picture isn't kept (an HD animated cape's poster is up to 2 MiB as a PNG). */
const MAX_CHARS = 3 * 1024 * 1024;

let opened: Promise<IDBDatabase | null> | null = null;

function open(): Promise<IDBDatabase | null> {
  if (!opened) {
    opened = new Promise((resolve) => {
      try {
        const idb = globalThis.indexedDB;
        if (!idb) return resolve(null);
        const req = idb.open(DB, 1);
        req.onupgradeneeded = () => {
          const store = req.result.createObjectStore(STORE);
          store.createIndex("at", "at");
        };
        req.onsuccess = () => resolve(req.result);
        req.onerror = () => resolve(null);
        req.onblocked = () => resolve(null);
      } catch {
        resolve(null);
      }
    });
  }
  return opened;
}

/** The kept picture for `key`, or null. */
export async function keptArt(key: string): Promise<string | null> {
  const db = await open();
  if (!db) return null;
  return new Promise((resolve) => {
    try {
      const req = db.transaction(STORE, "readonly").objectStore(STORE).get(key);
      req.onsuccess = () => resolve(typeof req.result?.url === "string" ? req.result.url : null);
      req.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
}

let writes = 0;

/** Keeps `url` (a verified picture) for `key`; now and then drops the oldest beyond KEPT. */
export async function keepArt(key: string, url: string): Promise<void> {
  if (url.length > MAX_CHARS) return;
  const db = await open();
  if (!db) return;
  try {
    const tx = db.transaction(STORE, "readwrite");
    const store = tx.objectStore(STORE);
    store.put({ url, at: Date.now() }, key);
    if (++writes % 25 === 0) {
      const count = store.count();
      count.onsuccess = () => {
        let extra = count.result - KEPT;
        if (extra <= 0) return;
        const cursor = store.index("at").openKeyCursor();
        cursor.onsuccess = () => {
          const c = cursor.result;
          if (!c || extra-- <= 0) return;
          store.delete(c.primaryKey);
          c.continue();
        };
      };
    }
  } catch {
    // Not kept: only slower next run.
  }
}

// ---------- the Store's picture calls (lib/api.ts storeAsset, storeShopAsset) ----------

/** Approved texture versions (`assetId:version`) by scope (`shop`, or an account's uuid) and item, from the latest answers. */
const versions = new Map<string, string>();
/** Pictures being fetched, so a prefetch and the page never ask twice at once. */
const pending = new Map<string, Promise<string>>();

type Versioned = { cosmeticId: string; asset?: { id: string; version: number } | null };

/** Records the approved texture version of each item in a Store answer (the catalog for `shop`, an inventory for a uuid). */
export function noteVersions(scope: string, items: readonly Versioned[] | null | undefined): void {
  for (const item of items ?? []) {
    if (item.asset) versions.set(`${scope.toLowerCase()}:${item.cosmeticId}`, `${item.asset.id}:${item.asset.version}`);
  }
}

/**
 * The picture of `cosmeticId` in `scope`: kept from an earlier run when its approved version is known and was kept, else
 * `ask`ed for (and kept). Without a known version it is simply asked for, as before.
 */
export function keptPicture(scope: string, cosmeticId: string, ask: () => Promise<string>): Promise<string> {
  const version = versions.get(`${scope.toLowerCase()}:${cosmeticId}`);
  if (!version) return ask();
  const key = `${scope.toLowerCase()}:${cosmeticId}:${version}`;
  const known = pending.get(key);
  if (known) return known;
  const picture = keptArt(key).then(
    (kept) =>
      kept ??
      ask().then((url) => {
        void keepArt(key, url);
        return url;
      }),
  );
  pending.set(key, picture);
  const done = () => void pending.delete(key);
  picture.then(done, done);
  return picture;
}
