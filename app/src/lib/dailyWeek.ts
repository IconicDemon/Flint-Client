/**
 * The launcher's view of the daily check-in week, from the Store wallet's history (`daily_reward` entries), in the same
 * shape the game's Daily Rewards window shows: a 7-day cycle (day 7 the weekly bonus), the claimed days with what they
 * gave, today's (collected or waiting), the streak, the best streak in the history, and when the next reward opens.
 * Days are the Store's reward days (lib/rewardDay.ts): 4:00 PM Pacific to 4:00 PM Pacific, so today's reward is collected
 * once per reward day and the next one opens at the next 4:00 PM Pacific, as the Store's own rule. Pure, so it is tested.
 */
import { rewardDay, rewardDayAt, rewardDayNumber, rewardDayStart, shiftRewardDay } from "./rewardDay.ts";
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

/**
 * What each day of the week gives (day 1..7): the Store's default `daily_reward_schedule` (5,5,10,15,20,25,40), shown on the
 * days not claimed yet. A claimed day shows what it really gave (its ledger entry).
 */
export const DAILY_SCHEDULE: readonly number[] = [5, 5, 10, 15, 20, 25, 40];

export function dailyWeek(ledger: StoreWallet["ledger"] | null | undefined, now = new Date()): DailyWeek {
  const got = new Map<string, number>();
  for (const e of ledger ?? []) {
    if (e.reason !== "daily_reward" || !e.createdAt) continue;
    const ms = new Date(e.createdAt).getTime();
    const day = rewardDay(e);
    if (Number.isNaN(ms) || ms > now.getTime() + DAY || !day) continue;
    got.set(day, (got.get(day) ?? 0) + (e.delta ?? 0));
  }
  const todayKey = rewardDayAt(now.getTime());
  const back = (n: number) => shiftRewardDay(todayKey, -n);
  const today = got.has(todayKey);
  let streak = 0;
  for (let n = today ? 0 : 1; got.has(back(n)) && n < 400; n++) streak++;

  // The best run of days in a row in the history.
  const dayNumbers = [...got.keys()].map(rewardDayNumber).sort((a, b) => a - b);
  let best = 0;
  let run = 0;
  for (let i = 0; i < dayNumbers.length; i++) {
    run = i > 0 && dayNumbers[i] - dayNumbers[i - 1] === 1 ? run + 1 : 1;
    best = Math.max(best, run);
  }
  best = Math.max(best, streak);

  // Where the streak is in its week: the claimed days of this cycle, then today's (or the next one).
  const claimedInCycle = today ? ((streak - 1) % WEEK) + 1 : streak % WEEK;
  const amountAt = (daysBack: number) => got.get(back(daysBack)) ?? null;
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
  // Collected today: the next reward day opens at the next 4:00 PM Pacific (the Store's next_claim_at).
  const nextAt = today ? rewardDayStart(shiftRewardDay(todayKey, 1)) : null;
  return { days, streak, best, today, todayAmount: today ? (got.get(todayKey) ?? null) : null, nextAt };
}

/** The wait for the next reward, as "5h 12m" (or "12m", "under a minute"). */
export function waitText(ms: number): { hours: number; minutes: number } {
  const total = Math.max(0, Math.ceil(ms / 60_000));
  return { hours: Math.floor(total / 60), minutes: total % 60 };
}
