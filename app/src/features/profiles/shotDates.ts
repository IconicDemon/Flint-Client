/*
 * When a screenshot was taken, for the Screenshots tab: from Minecraft's file name (screenshots.rs sends it as a local
 * date and time, "2026-12-20T16:40:05"), else from the file's modified time. Shown as "Dec 20, 2026 · 4:40 PM" (12-hour
 * in every language) under day headers "Today", "Yesterday", "Dec 18" ("Dec 18, 2025" in another year).
 */
import { currentLocale, formatLocale, t } from "../../lib/i18n.ts";
import { dateFormat } from "../../lib/intlCache.ts";

/** A shot's time: the name's local date and time when it has one, else the modified time (Unix seconds). */
export function takenAt(shot: { taken?: string | null; modified: number }): Date {
  if (shot.taken && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/.test(shot.taken)) {
    const date = new Date(shot.taken);
    if (!Number.isNaN(date.getTime())) return date;
  }
  return new Date((shot.modified || 0) * 1000);
}

/** English reads "Dec 20, 2026"; other languages their own order, always with a 12-hour clock. */
function locale(): string {
  return currentLocale() === "en" ? "en-US" : formatLocale();
}

/** A plain space in "4:40 PM" (newer ICU puts a narrow no-break space there); the card keeps the line whole. */
const tidy = (text: string) => text.replace(/[\u202f\u2009\u00a0]/g, " ");

/** "Dec 20, 2026 · 4:40 PM". */
export function whenText(date: Date): string {
  const day = dateFormat(locale(), { month: "short", day: "numeric", year: "numeric" }).format(date);
  const time = dateFormat(locale(), { hour: "numeric", minute: "2-digit", hour12: true }).format(date);
  return tidy(`${day} · ${time}`);
}

/** The local day a date falls on, as "2026-12-20" (groups shots by day). */
export function dayKey(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

/** "Today", "Yesterday", "Dec 18", or "Dec 18, 2025" in another year. */
export function dayLabel(date: Date, now: Date = new Date()): string {
  const yesterday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1);
  if (dayKey(date) === dayKey(now)) return t("workspace.screenshots.today");
  if (dayKey(date) === dayKey(yesterday)) return t("workspace.screenshots.yesterday");
  const options: Intl.DateTimeFormatOptions =
    date.getFullYear() === now.getFullYear() ? { month: "short", day: "numeric" } : { month: "short", day: "numeric", year: "numeric" };
  return tidy(dateFormat(locale(), options).format(date));
}

/** Items under their day, newest day first, newest first within a day. */
export function byDay<T>(items: T[], at: (item: T) => Date, now: Date = new Date()): { key: string; label: string; items: T[] }[] {
  const sorted = [...items].sort((a, b) => at(b).getTime() - at(a).getTime());
  const groups: { key: string; label: string; items: T[] }[] = [];
  for (const item of sorted) {
    const date = at(item);
    const key = dayKey(date);
    const last = groups[groups.length - 1];
    if (last && last.key === key) last.items.push(item);
    else groups.push({ key, label: dayLabel(date, now), items: [item] });
  }
  return groups;
}
