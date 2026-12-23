/*
 * Numbers, sizes, dates and ages in the interface language (lib/i18n.ts). English keeps Flint's own
 * compact sizes ("4.2 MB") and whole words for time ("5 minutes ago", "3 months ago"); other languages use the browser's Intl formats for
 * their locale ("4,2 МБ", "vor 5 Min.").
 */
import { currentLocale, formatLocale, t } from "./i18n.ts";
import { dateFormat, listFormat, relativeFormat } from "./intlCache.ts";

const formats = new Map<string, Intl.NumberFormat>();
function numberFormat(options: Intl.NumberFormatOptions = {}): Intl.NumberFormat {
  const locale = formatLocale();
  const id = `${locale} ${JSON.stringify(options)}`;
  let format = formats.get(id);
  if (!format) formats.set(id, (format = new Intl.NumberFormat(locale, options)));
  return format;
}

const SIZE_UNITS = { kilobyte: "KB", megabyte: "MB", gigabyte: "GB" } as const;

function size(value: number, unit: keyof typeof SIZE_UNITS, digits: number): string {
  if (currentLocale() === "en") return `${value.toFixed(digits)} ${SIZE_UNITS[unit]}`;
  return numberFormat({ style: "unit", unit, minimumFractionDigits: digits, maximumFractionDigits: digits }).format(value);
}

/** `mbDigits`: decimals for megabytes, where sizes shown side by side must add up (see storage.ts sharedDigits). */
export function bytes(n?: number | null, mbDigits?: number): string {
  if (!n || n <= 0) return size(0, "megabyte", 0);
  if (n < 1024 * 1024) return size(Math.max(1, Math.round(n / 1024)), "kilobyte", 0);
  if (n < 1024 ** 3) return size(n / 1024 ** 2, "megabyte", mbDigits ?? (n < 10 * 1024 ** 2 ? 1 : 0));
  return size(n / 1024 ** 3, "gigabyte", 2);
}

export function dashedUuid(uuid: string): string {
  if (uuid.length !== 32) return uuid;
  return `${uuid.slice(0, 8)}-${uuid.slice(8, 12)}-${uuid.slice(12, 16)}-${uuid.slice(16, 20)}-${uuid.slice(20)}`;
}

/** A whole number with the language's digit grouping: 12,480 / 12.480 / 12 480. */
export const number = (n: number) => numberFormat().format(n);

export const compact = (n: number) => numberFormat({ notation: "compact" }).format(n);

/** "A, B and C" in the interface language (`or` for alternatives). English writes no serial comma. */
export function list(items: string[], type: "and" | "or" = "and"): string {
  const locale = currentLocale() === "en" ? "en-GB" : formatLocale();
  return listFormat(locale, { type: type === "and" ? "conjunction" : "disjunction" }).format(items);
}

/** Accepts an ISO string or Unix seconds. */
export function shortDate(value?: string | number | null): string {
  if (!value) return "";
  const date = new Date(typeof value === "number" ? value * 1000 : value);
  return Number.isNaN(date.getTime()) ? "" : dateFormat(formatLocale(), { month: "short", day: "numeric", year: "numeric" }).format(date);
}

function relative(value: number, unit: Intl.RelativeTimeFormatUnit, style: Intl.RelativeTimeFormatStyle): string {
  return relativeFormat(formatLocale(), { numeric: "auto", style }).format(-value, unit);
}

/**
 * When something happened, from Unix seconds, the way people say it: "5 minutes ago" within the hour, "2 hours ago"
 * earlier today, "Yesterday", "3 days ago" up to six days, then the date ("Nov 18"; with the year when it isn't this year).
 * `sentence` gives the form that sits inside a sentence ("Played yesterday", "Last synced just now", "Played on Nov 18")
 * rather than alone. Other languages use their own words for the same steps.
 */
export function whenText(seconds: number, now = Date.now() / 1000, sentence = false): string {
  const diff = now - seconds;
  const english = currentLocale() === "en";
  const lead = (text: string) => (sentence ? text : text.charAt(0).toLocaleUpperCase(formatLocale()) + text.slice(1));
  if (diff < 90) return lead(english ? "just now" : t("format.justNow").toLocaleLowerCase(formatLocale()));
  if (diff < 3600) return english ? plural(Math.max(2, Math.round(diff / 60)), "minute") + " ago" : relative(Math.max(2, Math.round(diff / 60)), "minute", "long");
  const then = new Date(seconds * 1000);
  const today = new Date(now * 1000);
  const dayStart = (d: Date) => new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  const days = Math.round((dayStart(today) - dayStart(then)) / 86_400_000);
  if (days <= 0) return english ? plural(Math.round(diff / 3600), "hour") + " ago" : relative(Math.round(diff / 3600), "hour", "long");
  if (days === 1) return lead(english ? "yesterday" : relative(1, "day", "long"));
  if (days <= 6) return english ? `${days} days ago` : relative(days, "day", "long");
  const date = dateFormat(formatLocale(), then.getFullYear() === today.getFullYear() ? { month: "short", day: "numeric" } : { month: "short", day: "numeric", year: "numeric" }).format(then);
  return sentence && english ? `on ${date}` : date;
}

/** "1 hour", "5 minutes": English words for a count (other languages go through Intl). */
const plural = (n: number, unit: string) => `${n} ${unit}${n === 1 ? "" : "s"}`;

/** The same inside a sentence ("Played just now", "Played yesterday", "Played on Nov 18"): lower case, "on" before a date. */
export const relativeInSentence = (seconds: number, now = Date.now() / 1000) => whenText(seconds, now, true);

/** When a profile was last played, from Unix seconds: "Just now", "5 minutes ago", "2 hours ago", "Yesterday", "3 days ago", "Nov 18". */
export function relativeTime(seconds?: number | null, now = Date.now() / 1000): string {
  if (!seconds) return t("format.neverPlayed");
  return whenText(seconds, now);
}

/**
 * Time spent playing, from seconds: "35 min", "14 h" for a stat tile; with `words` ("35 minutes", "14 hours") for a
 * sentence. Whole hours from one hour on; null under a minute.
 */
export function playTime(seconds?: number | null, words = false): string | null {
  if (!seconds || seconds < 60) return null;
  const hours = Math.floor(seconds / 3600);
  const [value, unit] = hours >= 1 ? [hours, "hour" as const] : [Math.floor(seconds / 60), "minute" as const];
  if (currentLocale() === "en") return words ? plural(value, unit) : `${value} ${unit === "hour" ? "h" : "min"}`;
  return numberFormat({ style: "unit", unit, unitDisplay: words ? "long" : "short" }).format(value);
}

/**
 * When a file was written, for a file list: "Today, 3:40 PM" and "Yesterday, 9:05 AM" (the clock in the language's own
 * form, 12-hour in English), then the date ("Dec 18"; with the year when it isn't this year).
 */
export function fileTime(seconds: number, now = Date.now() / 1000): string {
  const then = new Date(seconds * 1000);
  const today = new Date(now * 1000);
  const dayStart = (d: Date) => new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  const days = Math.round((dayStart(today) - dayStart(then)) / 86_400_000);
  const locale = formatLocale();
  if (days === 0 || days === 1) {
    const clock = dateFormat(currentLocale() === "en" ? "en-US" : locale, { hour: "numeric", minute: "2-digit" }).format(then);
    const word = relative(days, "day", "long");
    return `${word.charAt(0).toLocaleUpperCase(locale)}${word.slice(1)}, ${clock.replace(/\u202f/g, " ")}`;
  }
  return dateFormat(locale, then.getFullYear() === today.getFullYear() ? { month: "short", day: "numeric" } : { month: "short", day: "numeric", year: "numeric" }).format(then);
}

/**
 * When a crash happened, for "Crash · {time}" over the open file: its clock time today ("5:45 PM"), else fileTime's
 * words ("Yesterday, 5:45 PM", "Dec 19", "Dec 19, 2025").
 */
export function crashTime(seconds: number, now = Date.now() / 1000): string {
  const then = new Date(seconds * 1000);
  if (then.toDateString() !== new Date(now * 1000).toDateString()) return fileTime(seconds, now);
  return dateFormat(currentLocale() === "en" ? "en-US" : formatLocale(), { hour: "numeric", minute: "2-digit" }).format(then).replace(/\u202f/g, " ");
}

/** Relative age of an ISO date, e.g. "3 days ago". */
export function ago(iso?: string | null): string {
  if (!iso) return "";
  const time = new Date(iso).getTime();
  if (Number.isNaN(time)) return "";
  const days = Math.floor((Date.now() - time) / 86_400_000);
  if (currentLocale() !== "en") {
    if (days < 31) return relative(days, "day", "long");
    return days < 365 ? relative(Math.round(days / 30), "month", "long") : relative(Math.round(days / 365), "year", "long");
  }
  if (days < 1) return "today";
  if (days < 2) return "yesterday";
  if (days < 31) return `${days} days ago`;
  if (days < 365) return `${plural(Math.max(1, Math.round(days / 30)), "month")} ago`;
  return `${plural(Math.max(1, Math.round(days / 365)), "year")} ago`;
}

/** "Windows", "macOS", "Linux": the system as people name it, not as Rust does ("windows", "macos"). */
export const osName = (platform: string) => ({ windows: "Windows", macos: "macOS", linux: "Linux" })[platform] ?? platform;
/** "64-bit", "ARM64": the processor as people name it (Windows' "System type"), not Rust's "x86_64" / "aarch64". */
export const archName = (arch: string) => ({ x86_64: "64-bit", aarch64: "ARM64", x86: "32-bit", arm: "ARM" })[arch] ?? arch;
