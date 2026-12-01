/**
 * "Open external link?": the first time Flint is about to open a site in the browser, the player confirms it once for that
 * site; after that its links open straight away. Flint's own sites never ask. The confirm itself is drawn by
 * features/shell/ExternalLinkConfirm.tsx, which registers here; without it (tests, early start-up) links open as before.
 */

const KEY = "flint-trusted-link-hosts";
let memory: string[] | null = null;
let confirmer: ((url: string, host: string) => Promise<boolean>) | null = null;

/** Flint's own sites (flintclient.com and its subdomains) open without asking. */
export const isFirstParty = (host: string) => host === "flintclient.com" || host.endsWith(".flintclient.com");

/** The site a link opens (lower case, without "www."), or null for anything that is not a web link. */
export function hostOf(url: string): string | null {
  try {
    const u = new URL(url);
    if (u.protocol !== "https:" && u.protocol !== "http:") return null;
    return u.hostname.toLowerCase().replace(/^www\./, "") || null;
  } catch {
    return null;
  }
}

function load(): string[] {
  if (memory) return memory;
  try {
    const raw = JSON.parse(globalThis.localStorage?.getItem(KEY) ?? "[]");
    memory = Array.isArray(raw) ? raw.filter((h): h is string => typeof h === "string") : [];
  } catch {
    memory = [];
  }
  return memory;
}

export const isTrusted = (host: string) => isFirstParty(host) || load().includes(host);

export function trust(host: string) {
  const list = load();
  if (list.includes(host)) return;
  memory = [...list, host].slice(-200);
  try {
    globalThis.localStorage?.setItem(KEY, JSON.stringify(memory));
  } catch {
    // Storage unavailable: remembered for this run only.
  }
}

export function setExternalConfirm(fn: typeof confirmer) {
  confirmer = fn;
}

/** True when the link may open: a trusted site, not a web link, no confirm mounted, or the player said yes (remembered). */
export async function confirmExternal(url: string): Promise<boolean> {
  const host = hostOf(url);
  if (!host || isTrusted(host) || !confirmer) return true;
  const ok = await confirmer(url, host);
  if (ok) trust(host);
  return ok;
}

/** Tests only: forget remembered sites and the registered confirm. */
export function resetExternalLinksForTest() {
  memory = [];
  confirmer = null;
}
