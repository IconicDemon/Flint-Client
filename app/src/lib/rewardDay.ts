/**
 * Daily rewards' days as the Store keeps them: a reward day runs from 4:00 PM Pacific to 4:00 PM Pacific
 * (America/Los_Angeles, all year, daylight saving included). Reward day D opens at 4:00 PM Pacific on the date before D,
 * so a claim's day is the Pacific date 8 hours after it (one claim per player per `reward_date`). Two claims on one local
 * date can be two reward days, so the launcher labels and counts claims by their reward day, never by the local date they
 * were made on. Pure, so it is tested.
 */
import { dateFormat } from "./intlCache.ts";

const HOUR = 3_600_000;
const DAY = 24 * HOUR;
const ISO_DAY = /^\d{4}-\d{2}-\d{2}$/;
const PACIFIC = "America/Los_Angeles";
/** Hours from the day's opening (4:00 PM Pacific) to the next Pacific midnight. */
const OPENS_BEFORE_MIDNIGHT = 8;

// The Pacific wall clock at a moment, in parts (one formatter, made once).
const pacificParts = new Intl.DateTimeFormat("en-US", {
  timeZone: PACIFIC,
  hourCycle: "h23",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  second: "2-digit",
});

function pacificWall(ms: number): { y: number; m: number; d: number; h: number; min: number; s: number } {
  const p: Record<string, string> = {};
  for (const part of pacificParts.formatToParts(ms)) p[part.type] = part.value;
  return { y: +p.year, m: +p.month, d: +p.day, h: +p.hour % 24, min: +p.minute, s: +p.second };
}

/** How far Pacific time is ahead of UTC at `ms` (negative: -8 h in winter, -7 h in summer), in ms. */
function pacificOffset(ms: number): number {
  const w = pacificWall(ms);
  return Date.UTC(w.y, w.m - 1, w.d, w.h, w.min, w.s) - Math.floor(ms / 1000) * 1000;
}

const pad = (n: number) => String(n).padStart(2, "0");

/** The reward day open at `ms` (epoch ms), as YYYY-MM-DD: the Pacific date 8 hours later. */
export function rewardDayAt(ms: number): string {
  const w = pacificWall(ms + OPENS_BEFORE_MIDNIGHT * HOUR);
  return `${w.y}-${pad(w.m)}-${pad(w.d)}`;
}

/** Reward day `day` moved by `days` (negative: earlier), on the calendar. */
export const shiftRewardDay = (day: string, days: number): string => new Date(Date.parse(`${day}T00:00:00Z`) + days * DAY).toISOString().slice(0, 10);

/** Reward day `day` as a whole number (days since 1970-01-01), for counting days in a row. */
export const rewardDayNumber = (day: string): number => Math.round(Date.parse(`${day}T00:00:00Z`) / DAY);

/** When reward day `day` (YYYY-MM-DD) opens: 4:00 PM Pacific on the date before it, in epoch ms (NaN for a bad day). */
export function rewardDayStart(day: string): number {
  if (Number.isNaN(Date.parse(`${day}T00:00:00Z`))) return NaN;
  const eve = Date.parse(`${shiftRewardDay(day, -1)}T16:00:00Z`);
  // 4:00 PM is never inside a daylight-saving change (those happen at 2:00 AM), so one correction finds it.
  const guess = eve - pacificOffset(eve);
  return eve - pacificOffset(guess);
}

/**
 * A claim's reward day (YYYY-MM-DD): the Store's own `rewardDate` (reward_date) when it sends one, else the reward day
 * open at the moment it was made. Null without either.
 */
export function rewardDay(entry: { rewardDate?: string | null; createdAt?: string | null }): string | null {
  if (entry.rewardDate && ISO_DAY.test(entry.rewardDate) && !Number.isNaN(Date.parse(`${entry.rewardDate}T00:00:00Z`))) return entry.rewardDate;
  if (!entry.createdAt) return null;
  const ms = new Date(entry.createdAt).getTime();
  return Number.isNaN(ms) ? null : rewardDayAt(ms);
}

/** A reward day as a date in `locale` ("Dec 13, 2026"): the same calendar day wherever the player is. */
export function rewardDayLabel(day: string, locale?: string): string {
  const noon = Date.parse(`${day}T12:00:00Z`);
  return Number.isNaN(noon) ? "" : dateFormat(locale, { month: "short", day: "numeric", year: "numeric", timeZone: "UTC" }).format(noon);
}

/**
 * When reward days turn over, as the player's clock shows it ("4:00 PM" in California, "00:00" in London in winter): the
 * next 4:00 PM Pacific after `now`, in `locale` and the computer's time zone (`timeZone` for tests). The next one, so a
 * daylight-saving change ahead (Pacific's or the player's) is already counted.
 */
export function rewardResetTime(locale?: string, now = Date.now(), timeZone?: string): string {
  const next = rewardDayStart(shiftRewardDay(rewardDayAt(now), 1));
  const zone = timeZone ? { timeZone } : {};
  const clock = dateFormat(locale, { hour: "numeric", minute: "2-digit", ...zone });
  // A 24-hour clock writes both hour digits ("00:00", "16:00"), as Flint's game does.
  const h24 = /^h2[34]$/.test(clock.resolvedOptions().hourCycle ?? "");
  return (h24 ? dateFormat(locale, { hour: "2-digit", minute: "2-digit", hourCycle: "h23", ...zone }) : clock).format(next);
}
