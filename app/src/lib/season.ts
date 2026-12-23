// Flint's seasonal looks (winter, Christmas, New Year), decided on the player's local clock. The shared contract
// (FlintQA/winter-26/theme/SEASON-CONTRACT.md) is followed by this file, src-tauri/src/season.rs and the game runtime, so
// all three agree with no update: the same windows, the same JSON, the same preview variable.

export type SeasonId = "off" | "winter" | "christmas" | "newyear";
export type WindowId = Exclude<SeasonId, "off">;
export type SeasonWindow = { id: WindowId; from: string; until: string };
export type SeasonConfig = { v: 1; enabled: boolean; windows: SeasonWindow[] };

/** The built-in dates: exactly the contract's default JSON. */
export const DEFAULT_SEASON_CONFIG: SeasonConfig = {
  v: 1,
  enabled: true,
  windows: [
    { id: "winter", from: "12-01T00:00", until: "01-02T00:00" },
    { id: "christmas", from: "12-24T00:00", until: "12-27T00:00" },
    { id: "newyear", from: "12-31T00:00", until: "01-02T00:00" },
  ],
};

const WINDOW_IDS: readonly WindowId[] = ["winter", "christmas", "newyear"];
const DAYS_IN_MONTH = [31, 29, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31];

export type Stamp = { month: number; day: number; hour: number; minute: number; second: number };

/** `MM-DDTHH:mm` (the contract), or with `:ss` (previews only). Null when it is not a real day and time. */
export function parseStamp(text: string, withSeconds = false): Stamp | null {
  const m = (withSeconds ? /^(\d\d)-(\d\d)T(\d\d):(\d\d)(?::(\d\d))?$/ : /^(\d\d)-(\d\d)T(\d\d):(\d\d)$/).exec(text);
  if (!m) return null;
  const [month, day, hour, minute, second] = [m[1], m[2], m[3], m[4], m[5] ?? "0"].map(Number);
  if (month < 1 || month > 12 || day < 1 || day > DAYS_IN_MONTH[month - 1] || hour > 23 || minute > 59 || second > 59) return null;
  return { month, day, hour, minute, second };
}

/** A year-free position in the calendar, in seconds; only ever compared with another. */
const key = (s: Stamp) => ((((s.month * 32 + s.day) * 24 + s.hour) * 60 + s.minute) * 60) + s.second;
const keyOf = (d: Date) => key({ month: d.getMonth() + 1, day: d.getDate(), hour: d.getHours(), minute: d.getMinutes(), second: d.getSeconds() });

/** A config of the contract's shape, checked field by field; anything else is null (the caller keeps its fallback). */
export function parseConfig(raw: unknown): SeasonConfig | null {
  if (!raw || typeof raw !== "object") return null;
  const c = raw as Record<string, unknown>;
  if (c.v !== 1 || typeof c.enabled !== "boolean" || !Array.isArray(c.windows) || c.windows.length > 16) return null;
  const windows: SeasonWindow[] = [];
  for (const w of c.windows as unknown[]) {
    if (!w || typeof w !== "object") return null;
    const { id, from, until } = w as Record<string, unknown>;
    if (typeof id !== "string" || !WINDOW_IDS.includes(id as WindowId)) return null;
    if (typeof from !== "string" || typeof until !== "string" || !parseStamp(from) || !parseStamp(until) || from === until) return null;
    windows.push({ id: id as WindowId, from, until });
  }
  return { v: 1, enabled: c.enabled, windows };
}

/** Whether local time `now` is inside the window; a window whose end is earlier in the year wraps over New Year. */
export function inWindow(now: Date, w: SeasonWindow): boolean {
  const from = parseStamp(w.from);
  const until = parseStamp(w.until);
  if (!from || !until) return false;
  const k = keyOf(now);
  const a = key(from);
  const b = key(until);
  return a < b ? k >= a && k < b : k >= a || k < b;
}

/** The season at local time `now`: Christmas and New Year over winter, winter over off. */
export function seasonAt(now: Date, config: SeasonConfig): SeasonId {
  if (!config.enabled) return "off";
  const active = new Set(config.windows.filter((w) => inWindow(now, w)).map((w) => w.id));
  if (active.has("christmas")) return "christmas";
  if (active.has("newyear")) return "newyear";
  return active.has("winter") ? "winter" : "off";
}

/** Whether a window is open now or opens within `days`: only then is the remote copy asked for (off costs no network). */
export function seasonNear(now: Date, config: SeasonConfig, days = 7): boolean {
  if (!config.enabled) return false;
  if (seasonAt(now, config) !== "off") return true;
  const ahead = new Date(now.getTime() + days * 86_400_000);
  return config.windows.some((w) => {
    const from = parseStamp(w.from);
    if (!from) return false;
    const k = key(from);
    const a = keyOf(now);
    const b = keyOf(ahead);
    return a < b ? k > a && k <= b : k > a || k <= b;
  });
}

/** base64url (no padding) of the config's JSON: the game's `-Dflint.season.config`. */
export function encodeConfig(config: SeasonConfig): string {
  const bytes = new TextEncoder().encode(JSON.stringify(config));
  let bin = "";
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export function decodeConfig(text: string): SeasonConfig | null {
  try {
    const b64 = text.replace(/-/g, "+").replace(/_/g, "/");
    const bin = atob(b64 + "=".repeat((4 - (b64.length % 4)) % 4));
    return parseConfig(JSON.parse(new TextDecoder().decode(Uint8Array.from(bin, (c) => c.charCodeAt(0)))));
  } catch {
    return null;
  }
}

/** QA preview `FLINT_SEASON_PREVIEW=<id>[@MM-DDTHH:mm[:ss]]`. An id alone starts at a moment that shows that look. */
export type Preview = { id: SeasonId; start: Stamp | null };

const REPRESENTATIVE: Record<WindowId, Stamp> = {
  winter: { month: 12, day: 12, hour: 18, minute: 0, second: 0 },
  christmas: { month: 12, day: 25, hour: 10, minute: 0, second: 0 },
  newyear: { month: 12, day: 31, hour: 23, minute: 59, second: 30 },
};

export function parsePreview(raw: string | null | undefined): Preview | null {
  const text = raw?.trim();
  if (!text) return null;
  const [id, at, extra] = text.split("@");
  if (extra !== undefined || !(id === "off" || WINDOW_IDS.includes(id as WindowId))) return null;
  if (at === undefined) return { id: id as SeasonId, start: id === "off" ? null : REPRESENTATIVE[id as WindowId] };
  const start = parseStamp(at, true);
  return start ? { id: id as SeasonId, start } : null;
}

/** The previewed moment as a real date near `real` (December when it is January, and the other way round). */
export function previewDate(start: Stamp, real: Date): Date {
  let year = real.getFullYear();
  const realMonth = real.getMonth() + 1;
  if (start.month <= 6 && realMonth >= 7) year += 1;
  else if (start.month >= 7 && realMonth <= 6) year -= 1;
  return new Date(year, start.month - 1, start.day, start.hour, start.minute, start.second);
}

/** A clock: real time, or the previewed moment moving on at real speed from when Flint started. */
export function seasonClock(preview: Preview | null, realStart = new Date()): () => Date {
  if (!preview?.start) return () => new Date();
  const begin = previewDate(preview.start, realStart).getTime();
  const at = realStart.getTime();
  return () => new Date(begin + (Date.now() - at));
}

/** The season shown: a preview of `off` forces off; otherwise the (possibly previewed) clock decides. */
export function effectiveSeason(now: Date, config: SeasonConfig, preview: Preview | null): SeasonId {
  if (preview?.id === "off") return "off";
  return seasonAt(now, preview ? { ...config, enabled: true } : config);
}

/** Local midnight that starts the coming year (from Dec 31), the moment the countdown counts to. */
export const newYearMidnight = (now: Date) => new Date(now.getFullYear() + 1, 0, 1, 0, 0, 0, 0);

/** The year New Year celebrates: next year in December, this year in January. Never written into the code. */
export const celebratedYear = (now: Date) => (now.getMonth() === 0 ? now.getFullYear() : now.getFullYear() + 1);

/** Dec 31 (counting down) or Jan 1 (celebrating); null on the other days. */
export function newYearPhase(now: Date): "eve" | "day" | null {
  if (now.getMonth() === 11 && now.getDate() === 31) return "eve";
  if (now.getMonth() === 0 && now.getDate() === 1) return "day";
  return null;
}

export const isChristmasDay = (now: Date) => now.getMonth() === 11 && now.getDate() === 25;

/** "0:04:59"-style time left, never negative. */
export function countdownText(ms: number): string {
  const total = Math.max(0, Math.ceil(ms / 1000));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const pad = (n: number) => String(n).padStart(2, "0");
  return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${m}:${pad(s)}`;
}

/** How long until the next whole minute (the season is evaluated again then). */
export const msToNextMinute = (now: Date) => 60_000 - (now.getSeconds() * 1000 + now.getMilliseconds()) + 5;

export type LoopSize = "1080" | "720";

/** An animated wallpaper (features/home/LoopWallpaper): its loop files per size and format, installed beside Flint, and each size's first frame. */
export type LoopSource = {
  files: Record<LoopSize, { mp4: string; webm: string }>;
  posters: Record<LoopSize, string>;
};

/**
 * Home video variant: each platform installs one format only (src-tauri/tauri.<platform>.conf.json): VP9 WebM on Linux
 * (WebKitGTK may lack H.264), H.264 MP4 on Windows and macOS (hardware decoding). 720p when that is enough.
 */
export function videoPlan(
  platform: string,
  cssWidth: number,
  dpr: number,
  lowEnd: boolean,
  cssHeight = 0,
  cores = 8,
): { format: "webm" | "mp4"; size: "720" | "1080" } {
  const format = platform === "linux" ? "webm" : "mp4";
  const scale = Math.max(1, dpr);
  // A big window on a machine with few cores starts on 720p: scaled up under the shade it looks the same, decodes lighter.
  const heavy = cssWidth * cssHeight * scale * scale > 1_500_000 && cores <= 4;
  const size = lowEnd || heavy || cssWidth * scale <= 1366 ? "720" : "1080";
  return { format, size };
}

/** Lag guard: more than ~5% of frames dropped (after at least a second of frames). */
export const tooManyDropped = (total: number, dropped: number) => total >= 30 && dropped / total > 0.05;

/**
 * A game's window is up, so Home's animated wallpaper and snow pause (nothing behind the game should spend the GPU). While
 * Minecraft is still loading (Java started, its window not open yet: `windowOpen` false) the launcher is still what the player
 * looks at, so they play on, and pause as the window opens, when Flint steps aside (game.rs `game_window_shown`). A running
 * state that doesn't say (one from before `windowOpen`) counts as open.
 */
export function gameWindowUp(states: Record<string, { state: string; windowOpen?: boolean }>): boolean {
  return Object.values(states).some((p) => p.state === "running" && p.windowOpen !== false);
}

/**
 * A game is loading: Java started, its window not open yet. Home's loop plays on, but its lag guard doesn't judge the machine
 * meanwhile (the game's start-up takes the CPU for those seconds; a few dropped frames then say nothing about the machine).
 */
export function gameLoading(states: Record<string, { state: string; windowOpen?: boolean }>): boolean {
  return Object.values(states).some((p) => p.state === "running" && p.windowOpen === false);
}

/** A season label or Store title that names the winter holidays ("Winter 2026", "Christmas", "Holiday Sale", "New Year"). */
const WINTER_LABEL = /\b(winter|christmas|xmas|holidays?|festive|new year|advent)\b/i;

/**
 * Whether a Store item's season label and Seasonal badge still show at local time `now` (owner, 12-20: everything winter is
 * gone after January 1). The item itself always stays, owned or for sale; only the label goes.
 * - The Store's `season_until` (RFC 3339) decides when it has one: shown before it, gone from it.
 * - Without one, a winter label shows only while a season's dates are on by the player's own calendar (Dec 1 to the end of
 *   Jan 1), whatever their Seasonal effects setting; any other label ("Halloween 2026") is kept as the Store wrote it.
 */
export function seasonTagLive(
  tag: { seasonLabel?: string | null; seasonUntil?: string | null },
  now: Date = new Date(),
  config: SeasonConfig = DEFAULT_SEASON_CONFIG,
): boolean {
  const until = tag.seasonUntil ? seasonUntilMs(tag.seasonUntil) : NaN;
  if (Number.isFinite(until)) return now.getTime() < until;
  if (tag.seasonLabel && WINTER_LABEL.test(tag.seasonLabel)) return seasonAt(now, { ...config, enabled: true }) !== "off";
  return true;
}

/**
 * The Store's `season_until` in ms: "YYYY-MM-DDTHH:MM[:SS]" with no zone is the player's LOCAL wall clock (the Store's contract,
 * backend 0d280b8: the season ends at the same local time everywhere); a time with a zone or Z is that instant. NaN: not a time.
 */
export function seasonUntilMs(text: string): number {
  const m = /^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2}))?$/.exec(text.trim());
  if (m) {
    const [y, mo, d, h, mi, s] = m.slice(1).map((v) => Number(v ?? 0));
    if (mo < 1 || mo > 12 || d < 1 || d > 31 || h > 23 || mi > 59 || s > 59) return NaN;
    return new Date(y, mo - 1, d, h, mi, s).getTime();
  }
  return Date.parse(text);
}

/** A launcher Store item as shown at `now`: past its season (seasonTagLive) it is just an item, no Seasonal badge or label. */
export function withLiveSeason<T extends { seasonal: boolean; seasonLabel: string | null; seasonUntil?: string | null }>(item: T, now: Date = new Date()): T {
  if (!item.seasonal && !item.seasonLabel) return item;
  return seasonTagLive(item, now) ? item : { ...item, seasonal: false, seasonLabel: null };
}

/** Home's snow mask (features/season SnowZone): the whole zone shown, each UI box (padded, rounded) cut out, as a CSS url(). */
export function snowMask(width: number, height: number, boxes: readonly { x: number; y: number; w: number; h: number }[], pad = 10): string {
  const w = Math.max(1, Math.round(width));
  const h = Math.max(1, Math.round(height));
  const holes = boxes
    .filter((r) => r.w > 0 && r.h > 0 && r.x < w && r.y < h && r.x + r.w > 0 && r.y + r.h > 0)
    .map((r) => `<rect x="${Math.round(r.x - pad)}" y="${Math.round(r.y - pad)}" width="${Math.round(r.w + pad * 2)}" height="${Math.round(r.h + pad * 2)}" rx="${pad + 4}"/>`)
    .join("");
  // An alpha mask (CSS masks read alpha): opaque everywhere, the holes transparent, through an SVG <mask>.
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}" viewBox="0 0 ${w} ${h}"><defs><mask id="m"><rect width="${w}" height="${h}" fill="#fff"/><g fill="#000">${holes}</g></mask></defs><rect width="${w}" height="${h}" fill="#000" mask="url(#m)"/></svg>`;
  return `url("data:image/svg+xml,${encodeURIComponent(svg)}")`;
}
