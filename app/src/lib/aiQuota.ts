/**
 * Flint AI's search allowance as players see it. The server is the only authority: these helpers
 * only phrase its numbers. Countdowns are durations the server computed with its own clock
 * (`resetInMs`), advanced locally with a monotonic timer, so a wrong system clock can't change them.
 *
 * The allowance works in 12-hour windows: the first search of a window starts it, and when it ends
 * every search is back, however many were used. So a countdown shows as soon as one search is used.
 */
import { t } from "./i18n.ts";

export type Quota = {
  limit: number;
  remaining: number;
  resetInMs: number | null;
};

/** Reads `AI_QUOTA:{...}` errors from the backend (out of searches). */
export function quotaFromError(code: string): Quota | null {
  if (!code.startsWith("AI_QUOTA")) return null;
  try {
    const q = JSON.parse(code.slice("AI_QUOTA:".length)) as Partial<Quota>;
    const limit = typeof q.limit === "number" && q.limit > 0 ? q.limit : 3;
    return {
      limit,
      remaining: 0,
      resetInMs: typeof q.resetInMs === "number" && q.resetInMs >= 0 ? q.resetInMs : null,
    };
  } catch {
    return { limit: 3, remaining: 0, resetInMs: null };
  }
}

/** "11h 24m", "24m", "under a minute". */
export function formatDuration(ms: number): string {
  const minutes = Math.ceil(ms / 60_000);
  if (minutes <= 1) return t(ms <= 0 ? "ai.duration.moment" : "ai.duration.underMinute");
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  if (!h) return t("ai.duration.minutes", { m });
  return m ? t("ai.duration.hoursMinutes", { h, m }) : t("ai.duration.hours", { h });
}

/**
 * The allowance `elapsedMs` after the server reported `q`: the countdown left, and `due` once it has
 * run out. A window that ended gives every search back, so a due quota counts as full until the
 * next read from the server confirms it (callers read it again when `due`).
 */
export function quotaNow(q: Quota, elapsedMs: number): Quota & { msLeft: number | null; due: boolean } {
  const msLeft = q.resetInMs === null ? null : Math.max(0, q.resetInMs - Math.max(0, elapsedMs));
  const due = msLeft === 0;
  return { limit: q.limit, remaining: due ? q.limit : q.remaining, resetInMs: q.resetInMs, msLeft: due ? null : msLeft, due };
}

/** The meter's count: "2 of 3 left". */
export function quotaCount(q: Quota): string {
  return t("ai.quota.left", { remaining: q.remaining, limit: q.limit });
}

/** The meter's countdown: "Resets in 11h 24m", or null when nothing is used (no window running). */
export function quotaReset(msLeft: number | null): string | null {
  return msLeft !== null && msLeft > 0 ? t("ai.quota.resetsIn", { duration: formatDuration(msLeft) }) : null;
}

/**
 * One line for the allowance: "3 searches remaining", "1 search left · Resets in 11h 24m",
 * "Your searches reset in 11h 24m".
 */
export function quotaLabel(q: Quota, msLeft: number | null = q.resetInMs): string {
  if (q.remaining >= 1) {
    const reset = q.remaining < q.limit ? quotaReset(msLeft) : null;
    const count = t("ai.quota.remaining", { count: q.remaining });
    return reset ? `${count} · ${reset}` : count;
  }
  return msLeft !== null && msLeft > 0 ? t("ai.quota.resetIn", { duration: formatDuration(msLeft) }) : t("ai.quota.resetSoon");
}
