/**
 * The launcher's view of the daily check-in week, from the Store wallet's history (`daily_reward` entries), in the same
 * shape the game's Daily Rewards window shows: a 7-day cycle (day 7 the weekly bonus), the claimed days with what they
 * gave, today's (collected or waiting), the streak, the best streak in the history, and when the next reward opens
 * (24 hours after the last claim, as the server's rule). Days are the player's local days. Pure, so it is tested.
 */
import type { StoreWallet } from "./storeSync.ts";

export type DayState = "claimed" | "today" | "next" | "future";
export type WeekDay = { day: number; state: DayState; amount: number | null; bonus: boolean };
export type DailyWeek = {
  days: WeekDay[];
  streak: number;
  best: number;
  /** Today's reward was collected. */
  today: boolean;
  todayAmount: number | null;
  /** When the next reward opens (epoch ms), or null when it is open now (or nothing was ever claimed). */
  nextAt: number | null;
};

const DAY = 86_400_000;
const WEEK = 7;

export function dailyWeek(ledger: StoreWallet["ledger"] | null | undefined, now = new Date()): DailyWeek {
  const key = (d: Date) => `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`;
  const got = new Map<string, number>();
  let last = -Infinity;
  for (const e of ledger ?? []) {
    if (e.reason !== "daily_reward" || !e.createdAt) continue;
    const at = new Date(e.createdAt);
    const ms = at.getTime();
    if (Number.isNaN(ms) || ms > now.getTime() + DAY) continue;
    got.set(key(at), (got.get(key(at)) ?? 0) + (e.delta ?? 0));
    last = Math.max(last, ms);
  }
  const back = (n: number) => new Date(now.getFullYear(), now.getMonth(), now.getDate() - n);
  const today = got.has(key(now));
  let streak = 0;
  for (let n = today ? 0 : 1; got.has(key(back(n))) && n < 400; n++) streak++;

  // The best run of days in a row in the history.
  const dayNumbers = [...got.keys()]
    .map((k) => {
      const [y, m, d] = k.split("-").map(Number);
      return Math.round(new Date(y, m, d).getTime() / DAY);
    })
    .sort((a, b) => a - b);
  let best = 0;
  let run = 0;
  for (let i = 0; i < dayNumbers.length; i++) {
    run = i > 0 && dayNumbers[i] - dayNumbers[i - 1] === 1 ? run + 1 : 1;
    best = Math.max(best, run);
  }
  best = Math.max(best, streak);

  // Where the streak is in its week: the claimed days of this cycle, then today's (or the next one).
  const claimedInCycle = today ? ((streak - 1) % WEEK) + 1 : streak % WEEK;
  const amountAt = (daysBack: number) => got.get(key(back(daysBack))) ?? null;
  const days: WeekDay[] = Array.from({ length: WEEK }, (_, i) => {
    const day = i + 1;
    const bonus = day === WEEK;
    if (day <= claimedInCycle) {
      // Day `claimedInCycle` is the latest claim: today when collected, else yesterday.
      const daysBack = claimedInCycle - day + (today ? 0 : 1);
      return { day, state: "claimed", amount: amountAt(daysBack), bonus };
    }
    if (day === claimedInCycle + 1) return { day, state: today ? "next" : "today", amount: null, bonus };
    return { day, state: "future", amount: null, bonus };
  });
  const nextAt = today && Number.isFinite(last) && last + DAY > now.getTime() ? last + DAY : null;
  return { days, streak, best, today, todayAmount: today ? (got.get(key(now)) ?? null) : null, nextAt };
}

/** The wait for the next reward, as "5h 12m" (or "12m", "under a minute"). */
export function waitText(ms: number): { hours: number; minutes: number } {
  const total = Math.max(0, Math.ceil(ms / 60_000));
  return { hours: Math.floor(total / 60), minutes: total % 60 };
}
