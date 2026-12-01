/*
 * The Playtime view's numbers, from the play sessions Flint records (playstats.rs) and each profile's own total
 * (`playSeconds`, which also counts play from before sessions were recorded). Days are local calendar days.
 */

export type PlaySession = { profileId: string; started: number; seconds: number };
export type ProfileTime = { id: string; name: string; playSeconds?: number };

export type PlayStats = {
  /** Every profile's total, so play from before sessions were recorded counts too. */
  totalSeconds: number;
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
  byProfile: { id: string; name: string; seconds: number }[];
};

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
  const played = sessions.filter((s) => s.seconds > 0 && s.started > 0);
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
  const fromProfiles = profiles.reduce((sum, p) => sum + (p.playSeconds ?? 0), 0);
  const recent = Array.from({ length: days }, (_, i) => {
    const d = today - (days - 1 - i);
    return { day: dayStart(d), seconds: perDay.get(d) ?? 0 };
  });
  const byProfile = profiles
    .map((p) => ({ id: p.id, name: p.name, seconds: p.playSeconds ?? 0 }))
    .filter((p) => p.seconds > 0)
    .sort((a, b) => b.seconds - a.seconds || a.name.localeCompare(b.name));

  return {
    totalSeconds: Math.max(fromProfiles, recorded),
    sessions: played.length,
    daysPlayed: perDay.size,
    streak,
    bestStreak,
    longestSession: played.reduce((max, s) => Math.max(max, s.seconds), 0),
    averageSession: played.length ? Math.round(recorded / played.length) : 0,
    recent,
    byProfile,
  };
}
