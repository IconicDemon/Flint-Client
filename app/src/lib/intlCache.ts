/*
 * Intl formatters, made once per locale and options. Building one costs far more than using it (toLocaleDateString and
 * a new Intl.*Format on every call made a news list or a Store grid's prices a measurable part of a render).
 */
const cache = new Map<string, unknown>();

function cached<T>(kind: string, locale: string | undefined, options: object | undefined, make: () => T): T {
  const id = `${kind} ${locale ?? ""} ${options ? JSON.stringify(options) : ""}`;
  let format = cache.get(id) as T | undefined;
  if (format === undefined) cache.set(id, (format = make()));
  return format;
}

export const dateFormat = (locale: string | undefined, options?: Intl.DateTimeFormatOptions) =>
  cached("date", locale, options, () => new Intl.DateTimeFormat(locale, options));

export const numberFormat = (locale: string | undefined, options?: Intl.NumberFormatOptions) =>
  cached("number", locale, options, () => new Intl.NumberFormat(locale, options));

export const relativeFormat = (locale: string | undefined, options?: Intl.RelativeTimeFormatOptions) =>
  cached("relative", locale, options, () => new Intl.RelativeTimeFormat(locale, options));

export const listFormat = (locale: string | undefined, options?: Intl.ListFormatOptions) =>
  cached("list", locale, options, () => new Intl.ListFormat(locale, options));
