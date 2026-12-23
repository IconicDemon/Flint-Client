/*
 * The Playtime view's numbers, from the one list of play Flint records (playstats.rs): game sessions, plus at most one
 * "earlier" entry per profile holding its play from before 1.0.9 (carried over once, so upgrading keeps every hour). Earlier
 * play counts in totals, never as a session or on a day. Days are local calendar days.
 */

export type PlaySession = { profileId: string; started: number; seconds: number; earlier?: boolean };
export type ProfileTime = { id: string; name: string; playSeconds?: number; gameVersion?: string; lastPlayed?: number | null };

export type PlayStats = {
  /** All play: the sessions and the earlier play from before 1.0.9. */
  totalSeconds: number;
  /** The part of the total from before 1.0.9 (no sessions or days of its own). */
  earlierSeconds: number;
  sessions: number;
  daysPlayed: number;
  /** Days in a row up to today (or up to yesterday, while today has no play yet). */
  streak: number;
  bestStreak: number;
  longestSession: number;
  averageSession: number;
  /** The last `days` days, oldest first: each day's start (Unix seconds) and its play. */
  recent: { day: number; seconds: number }[];
  /** Profiles by total play, most first, without unplayed ones. */
  byProfile: Breakdown[];
  /** The same by Minecraft version (a version's profiles added together). */
  byVersion: Breakdown[];
  /** When play last ended (Unix seconds): the newest session's end or a profile's last launch, whichever is later. */
  lastPlayed: number | null;
};

/** One profile's or one version's share: its total, its recorded sessions and when it was last played. */
export type Breakdown = { id: string; name: string; seconds: number; sessions: number; lastPlayed: number | null };

const DAY = 86_400;

/** The local calendar day of a Unix time, as a whole number (days since the epoch, in local time). */
function dayIndex(seconds: number): number {
  const d = new Date(seconds * 1000);
  return Math.floor(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / (DAY * 1000));
}

/** The local midnight starting `index`'s day, in Unix seconds. */
function dayStart(index: number): number {
  const utc = new Date(index * DAY * 1000);
  return Math.floor(new Date(utc.getUTCFullYear(), utc.getUTCMonth(), utc.getUTCDate()).getTime() / 1000);
}

export function playStats(sessions: PlaySession[], profiles: ProfileTime[], now = Date.now() / 1000, days = 14): PlayStats {
  const played = sessions.filter(isSession);
  const all = sessions.filter((s) => s.seconds > 0);
  const perDay = new Map<number, number>();
  for (const s of played) perDay.set(dayIndex(s.started), (perDay.get(dayIndex(s.started)) ?? 0) + s.seconds);

  const today = dayIndex(now);
  let streak = 0;
  for (let d = perDay.has(today) ? today : today - 1; perDay.has(d); d--) streak++;
  let bestStreak = 0;
  let run = 0;
  let previous: number | null = null;
  for (const d of [...perDay.keys()].sort((a, b) => a - b)) {
    run = previous !== null && d === previous + 1 ? run + 1 : 1;
    bestStreak = Math.max(bestStreak, run);
    previous = d;
  }

  const recorded = played.reduce((sum, s) => sum + s.seconds, 0);
  const recent = Array.from({ length: days }, (_, i) => {
    const d = today - (days - 1 - i);
    return { day: dayStart(d), seconds: perDay.get(d) ?? 0 };
  });
  const endOf = new Map<string, number>();
  for (const s of played) endOf.set(s.profileId, Math.max(endOf.get(s.profileId) ?? 0, s.started + s.seconds));
  const byProfile = profiles
    .map((p) => ({ id: p.id, name: p.name, ...profilePlay(p, all) }))
    .filter((p) => p.seconds > 0)
    .sort(byTime);
  // Sessions of a profile deleted since still count: the total is what is listed plus them, never a separate sum.
  const known = new Set(profiles.map((p) => p.id));
  const orphaned = all.reduce((sum, s) => (known.has(s.profileId) ? sum : sum + s.seconds), 0);
  const versions = new Map<string, Breakdown>();
  for (const p of byProfile) {
    const version = profiles.find((x) => x.id === p.id)?.gameVersion;
    if (!version) continue;
    const v = versions.get(version) ?? { id: version, name: version, seconds: 0, sessions: 0, lastPlayed: null };
    v.seconds += p.seconds;
    v.sessions += p.sessions;
    v.lastPlayed = Math.max(v.lastPlayed ?? 0, p.lastPlayed ?? 0) || null;
    versions.set(version, v);
  }
  const ends = [...endOf.values(), ...profiles.map((p) => p.lastPlayed ?? 0)];

  return {
    totalSeconds: byProfile.reduce((sum, p) => sum + p.seconds, 0) + orphaned,
    earlierSeconds: all.reduce((sum, s) => (s.earlier ? sum + s.seconds : sum), 0),
    sessions: played.length,
    daysPlayed: perDay.size,
    streak,
    bestStreak,
    longestSession: played.reduce((max, s) => Math.max(max, s.seconds), 0),
    averageSession: played.length ? Math.round(recorded / played.length) : 0,
    recent,
    byProfile,
    byVersion: [...versions.values()].sort(byTime),
    lastPlayed: Math.max(0, ...ends) || null,
  };
}

const byTime = (a: Breakdown, b: Breakdown) => b.seconds - a.seconds || a.name.localeCompare(b.name);

/** A real game session: it has a start and some play (an earlier entry is a total, not a session). */
const isSession = (s: PlaySession) => !s.earlier && s.seconds > 0 && s.started > 0;

/**
 * One profile's play, the single source for the profile card, the Playtime dialog and its By-version rows: everything the
 * list holds for it (its sessions and its earlier play), how many sessions, and when it was last played (its last launch
 * or its newest session's end, whichever is later). The profile's own `playSeconds` is never read: the list carries it.
 */
export function profilePlay(p: ProfileTime, sessions: PlaySession[]): { seconds: number; sessions: number; lastPlayed: number | null } {
  let recorded = 0;
  let count = 0;
  let end = 0;
  for (const s of sessions) {
    if (s.profileId !== p.id || s.seconds <= 0) continue;
    recorded += s.seconds;
    if (!isSession(s)) continue;
    count += 1;
    end = Math.max(end, s.started + s.seconds);
  }
  return { seconds: recorded, sessions: count, lastPlayed: Math.max(p.lastPlayed ?? 0, end) || null };
}

/** A week of play: its first day (Unix seconds, local midnight), its play and its sessions. */
export type PlayWeek = { start: number; seconds: number; sessions: number };

/**
 * Play per week: the last `weeks` weeks, oldest first, each starting on `firstDay` (0 Sunday, 1 Monday: Playtime always
 * starts on Monday). The last one is this week, up to today. A session counts in the week of the day it started.
 */
export function weeklyPlay(sessions: PlaySession[], now = Date.now() / 1000, weeks = 12, firstDay = 1): PlayWeek[] {
  const today = dayIndex(now);
  // Day 0 (1 January 1970) was a Thursday: weekday 4.
  const weekday = (d: number) => (((d + 4) % 7) + 7) % 7;
  const thisWeek = today - ((weekday(today) - firstDay + 7) % 7);
  const first = thisWeek - (weeks - 1) * 7;
  const out: PlayWeek[] = Array.from({ length: weeks }, (_, w) => ({ start: dayStart(first + w * 7), seconds: 0, sessions: 0 }));
  for (const s of sessions) {
    if (!isSession(s)) continue;
    const d = dayIndex(s.started);
    if (d < first || d > today) continue;
    const week = out[Math.floor((d - first) / 7)];
    week.seconds += s.seconds;
    week.sessions += 1;
  }
  return out;
}
