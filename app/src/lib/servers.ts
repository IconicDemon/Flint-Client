/*
 * The Servers page's data (src-tauri/src/servers): Flint's list of popular public Java servers, the servers in the
 * player's own Multiplayer lists and the ones they added here, each with its live status from this computer (the game's
 * own server-list ping), ranked by players online. Pure helpers here (the commands: lib/serversApi.ts); the page is
 * features/servers.
 */
export type MotdSpan = {
  text: string;
  color?: string;
  bold?: boolean;
  italic?: boolean;
  underlined?: boolean;
  strikethrough?: boolean;
  obfuscated?: boolean;
};

export type ServerStatus = {
  online: boolean;
  playersOnline: number | null;
  playersMax: number | null;
  version: string | null;
  protocol: number | null;
  motd: MotdSpan[];
  favicon: string | null;
  pingMs: number | null;
  legacy: boolean;
  error: string | null;
  checkedAt: number;
};

export type ServerSource = "catalog" | "yours" | "added";

export type ServerEntry = {
  id: string;
  name: string;
  address: string;
  source: ServerSource;
  tags: string[];
  blurb: string | null;
  /** A version, or "latest". */
  prefers: string | null;
  /** "up to 1.8.9, 1.21.4+"; null: any version. */
  versions: string | null;
  profiles: string[];
  icon: string | null;
  favorite: boolean;
  lastPlayed: number | null;
};

export type ServerList = {
  entries: ServerEntry[];
  tags: string[];
  community: boolean;
};

export type ProfileFit = {
  id: string;
  name: string;
  version: string;
  fits: boolean;
  running: boolean;
};
export type PlayPlan = {
  profiles: ProfileFit[];
  pick: string | null;
  versions: string | null;
  suggest: string | null;
};
export type PlayListing = {
  address: string;
  added: boolean;
  alreadyListed: boolean;
  problem: string | null;
};

export type CommunityPoint = { at: number; players: number };
export type Community = {
  rating: number | null;
  ratings: number;
  mine: number | null;
  history: CommunityPoint[];
};

export type View = "all" | "favorites" | "yours" | `tag:${string}`;
export type Sort = "players" | "ping" | "name";

/** The entries a view shows, matching `query` (name, address, tags, the message of the day), in `sort` order. */
export function visible(entries: ServerEntry[], statuses: Record<string, ServerStatus | undefined>, view: View, query: string, sort: Sort): ServerEntry[] {
  const q = query.trim().toLowerCase();
  const inView = (e: ServerEntry) =>
    view === "all"
      ? e.source === "catalog"
      : view === "favorites"
        ? e.favorite
        : view === "yours"
          ? e.source !== "catalog" || e.profiles.length > 0
          : e.tags.includes(view.slice(4));
  const matches = (e: ServerEntry) => {
    if (!q) return true;
    const motd = statuses[e.id]?.motd.map((s) => s.text).join("") ?? "";
    return [e.name, e.address, e.blurb ?? "", ...e.tags, motd].some((s) => s.toLowerCase().includes(q));
  };
  return entries.filter((e) => inView(e) && matches(e)).sort(compare(statuses, sort));
}

/** Online servers first; then by players (most first), ping (fastest first) or name; ties by name. */
export function compare(statuses: Record<string, ServerStatus | undefined>, sort: Sort) {
  return (a: ServerEntry, b: ServerEntry) => {
    const sa = statuses[a.id];
    const sb = statuses[b.id];
    const up = (s?: ServerStatus) => (s ? (s.online ? 0 : 2) : 1);
    if (sort !== "name" && up(sa) !== up(sb)) return up(sa) - up(sb);
    if (sort === "players") {
      const d = (sb?.playersOnline ?? -1) - (sa?.playersOnline ?? -1);
      if (d) return d;
    }
    if (sort === "ping") {
      const d = (sa?.pingMs ?? Infinity) - (sb?.pingMs ?? Infinity);
      if (d && Number.isFinite(d)) return d;
      if ((sa?.pingMs == null) !== (sb?.pingMs == null)) return sa?.pingMs == null ? 1 : -1;
    }
    return a.name.localeCompare(b.name);
  };
}

/** Signal bars for a ping, as the game's server list shows them: 5 under 150 ms ... 1 at 1 s and over; 0 offline. */
export function pingBars(ms: number | null | undefined): 0 | 1 | 2 | 3 | 4 | 5 {
  if (ms == null || ms < 0) return 0;
  if (ms < 150) return 5;
  if (ms < 300) return 4;
  if (ms < 600) return 3;
  if (ms < 1000) return 2;
  return 1;
}

/** A player count as people read it: 812, 4.3K, 33.2K, 1.2M (the page's language decides the separators). */
export function compactCount(n: number, locale?: string): string {
  return new Intl.NumberFormat(locale, {
    notation: n >= 10_000 ? "compact" : "standard",
    maximumFractionDigits: 1,
  }).format(n);
}

/** Whether every answer so far failed the same way a computer without internet does (nothing reachable at all). */
export function looksOffline(statuses: (ServerStatus | undefined)[]): boolean {
  const done = statuses.filter((s): s is ServerStatus => !!s);
  return (
    done.length >= 3 &&
    done.every((s) => !s.online) &&
    (typeof navigator === "undefined" || navigator.onLine === false || done.every((s) => /reach|lead/.test(s.error ?? "")))
  );
}

/** One sample per listed server that answered, for the Store's hourly history (only when that feature is on). */
export function samples(entries: ServerEntry[], statuses: Record<string, ServerStatus | undefined>): [string, number][] {
  return entries.flatMap((e) => {
    const s = statuses[e.id];
    return e.source === "catalog" && s?.online && s.playersOnline != null ? [[e.id, s.playersOnline] as [string, number]] : [];
  });
}

/** History averaged `hours` points at a time (oldest first), so a week reads as its days, not each hour's jitter. */
export function smoothed(history: CommunityPoint[], hours: number): CommunityPoint[] {
  const out: CommunityPoint[] = [];
  for (let i = 0; i < history.length; i += hours) {
    const run = history.slice(i, i + hours);
    out.push({ at: run[run.length - 1].at, players: Math.round(run.reduce((sum, p) => sum + p.players, 0) / run.length) });
  }
  return out;
}

/**
 * The message of the day's visible lines, each a list of runs. Obfuscated runs are left out: the game draws them as
 * ever-changing noise, and as plain text they read as broken characters ("??????"). Each line loses the blank space at
 * its ends, and lines left empty go.
 */
export function motdLines(spans: MotdSpan[]): MotdSpan[][] {
  const lines: MotdSpan[][] = [[]];
  for (const s of spans) {
    if (s.obfuscated) continue;
    s.text.split("\n").forEach((part, i) => {
      if (i > 0) lines.push([]);
      if (part) lines[lines.length - 1].push({ ...s, text: part });
    });
  }
  return lines.map(trimmed).filter((line) => line.length > 0);
}

function trimmed(line: MotdSpan[]): MotdSpan[] {
  let start = 0;
  let end = line.length;
  while (start < end && !line[start].text.trim()) start++;
  while (end > start && !line[end - 1].text.trim()) end--;
  const runs = line.slice(start, end).map((r) => ({ ...r }));
  if (runs.length) {
    runs[0].text = runs[0].text.trimStart();
    runs[runs.length - 1].text = runs[runs.length - 1].text.trimEnd();
  }
  return runs;
}

// ---------- each server's last picture, kept on this computer ----------

/** Server id → the last picture (data URL) it sent, so a server that's down keeps its own icon (lib/bootGuard.ts lists it). */
export const ICONS_KEY = "flint.servers.icons.v1";
/** A larger picture isn't kept (the game's server icons are 64 x 64 PNGs of a few KB). */
const MAX_ICON_CHARS = 48_000;
/** At most this many servers' pictures (the newest kept); the list holds a few dozen. */
const MAX_ICONS = 120;

const isPicture = (v: unknown): v is string => typeof v === "string" && v.startsWith("data:image/") && v.length <= MAX_ICON_CHARS;

/** The kept pictures; a private window, a blocked storage or a damaged entry just means none. */
export function keptIcons(): Record<string, string> {
  try {
    const kept: unknown = JSON.parse(globalThis.localStorage?.getItem(ICONS_KEY) ?? "{}");
    if (!kept || typeof kept !== "object" || Array.isArray(kept)) return {};
    return Object.fromEntries(Object.entries(kept).filter(([, v]) => isPicture(v)));
  } catch {
    return {};
  }
}

/** `kept` with the pictures in `got` (a new picture wins and counts as newest); `kept` itself when nothing changed. */
export function withIcons(kept: Record<string, string>, got: Record<string, ServerStatus | undefined>): Record<string, string> {
  let next = kept;
  for (const [id, s] of Object.entries(got)) {
    const picture = s?.favicon;
    if (!isPicture(picture) || kept[id] === picture) continue;
    if (next === kept) next = { ...kept };
    delete next[id];
    next[id] = picture;
  }
  if (next === kept) return kept;
  const ids = Object.keys(next);
  for (const id of ids.slice(0, Math.max(0, ids.length - MAX_ICONS))) delete next[id];
  return next;
}

export function keepIcons(icons: Record<string, string>): void {
  try {
    globalThis.localStorage?.setItem(ICONS_KEY, JSON.stringify(icons));
  } catch {
    // A full or blocked storage: the pictures just aren't kept.
  }
}
