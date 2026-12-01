// Flint's self-update, on Tauri's official updater plugin: the release manifest is signed per platform, and
// every download is checked against the public key compiled into the app before anything is installed.
//
// One shared state for the whole launcher (the top-bar Update button and Settings → About read it):
// - A quiet check a few seconds after start-up, then every few hours while Flint is open. A failed quiet
//   check (offline, server down, no build for this platform) leaves the launcher exactly as it was.
// - "Check for updates" (Settings) is the manual check: it reports "You're up to date" or the error.
// - Download shows real progress from the updater's byte events (no estimate).
// - Installing replaces the app and restarts Flint, so it waits while Minecraft is running.
import { check, type DownloadEvent, type Update } from "@tauri-apps/plugin-updater";
import { relaunch } from "@tauri-apps/plugin-process";
import { useSyncExternalStore } from "react";
import { formatLocale, t } from "./i18n.ts";

/** Only the desktop app updates itself (the browser preview has no updater). */
const isTauri = () => typeof window !== "undefined" && "__TAURI_INTERNALS__" in window;

export type UpdateState =
  | { phase: "idle" }
  | { phase: "checking"; manual: boolean }
  | { phase: "current"; checkedAt: number }
  | { phase: "available"; version: string; notes: string; date: string | null }
  | { phase: "downloading"; version: string; received: number; total: number | null }
  | { phase: "ready"; version: string }
  | { phase: "installing"; version: string }
  | { phase: "error"; message: string; during: "check" | "download" | "install"; version: string | null };

/** The first quiet check waits this long after start-up, so it never competes with the launcher loading. */
export const FIRST_CHECK_DELAY_MS = 4_000;
/** Quiet checks while Flint stays open. */
export const RECHECK_EVERY_MS = 6 * 60 * 60 * 1000;
/** One check gives up after this long. */
export const CHECK_TIMEOUT_MS = 15_000;

let state: UpdateState = { phase: "idle" };
let pending: Update | null = null;
let busy = false;
const listeners = new Set<() => void>();

function set(next: UpdateState) {
  state = next;
  for (const listener of listeners) listener();
}

export function updateState(): UpdateState {
  return state;
}

export function subscribeUpdates(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export function useUpdates(): UpdateState {
  return useSyncExternalStore(subscribeUpdates, updateState, updateState);
}

/**
 * The error text people see: short, without stack traces or URLs. The patterns match the updater plugin's
 * own messages (tauri-plugin-updater 2.14; see updater.test.ts for the exact texts).
 */
export function friendlyError(error: unknown, during: "check" | "download" | "install" = "check"): string {
  const text = String(error instanceof Error ? error.message : error ?? "");
  if (/signature|signed for version|different key/i.test(text)) return t("shell.update.errors.signature");
  if (/platform/i.test(text)) return t("shell.update.errors.noBuild");
  if (/timed? ?out|timeout/i.test(text)) return t("shell.update.errors.timeout");
  if (during === "download" && /decoding response body|status: \d+/i.test(text)) return t("shell.update.errors.downloadIncomplete");
  if (/decoding response body|valid release JSON/i.test(text)) return t("shell.update.errors.badResponse");
  if (/network|connect|dns|resolve|offline|request/i.test(text)) return t("shell.update.errors.offline");
  return t("shell.update.errors.generic");
}

/**
 * Looks for a newer version. Quiet checks (`manual` false) never show an error and never interrupt a
 * download or a ready update; a manual check reports what it found.
 */
export async function checkForUpdates(manual = false): Promise<boolean> {
  // Nothing to check here, and nothing a retry would fix: report "done" so the quiet loop doesn't spin.
  if (!isTauri() || busy) return true;
  // Neither kind interrupts a download or throws away a downloaded update (a manual check in "ready" replaced it with a
  // fresh, not-downloaded one, so "Restart to update" vanished; offline it even left nothing to install).
  if (state.phase === "downloading" || state.phase === "ready" || state.phase === "installing") return true;
  busy = true;
  const before = state;
  if (manual) set({ phase: "checking", manual });
  try {
    const update = await check({ timeout: CHECK_TIMEOUT_MS });
    if (update) {
      pending = update;
      set({ phase: "available", version: update.version, notes: update.body ?? "", date: update.date ?? null });
    } else {
      pending = null;
      set(manual ? { phase: "current", checkedAt: Date.now() } : { phase: "idle" });
    }
    return true;
  } catch (error) {
    if (manual) {
      set({ phase: "error", message: friendlyError(error), during: "check", version: null });
    } else {
      // A quiet check that fails changes nothing (offline start-up stays clean).
      console.warn("Flint update check failed", error);
      set(before.phase === "checking" ? { phase: "idle" } : before);
    }
    // A reached-and-answered check is `true`; a transient failure (often the network isn't up yet at launch) is `false`,
    // so the quiet loop retries soon instead of leaving the indicator hidden until the next six-hourly check.
    return false;
  } finally {
    busy = false;
  }
}

/** Downloads the available update with real progress, verifying its signature; it installs on restart. */
export async function downloadUpdate(): Promise<void> {
  const update = pending;
  if (!update || busy) return;
  busy = true;
  let received = 0;
  let total: number | null = null;
  set({ phase: "downloading", version: update.version, received, total });
  try {
    await update.download((event: DownloadEvent) => {
      if (event.event === "Started") {
        total = event.data.contentLength ?? null;
      } else if (event.event === "Progress") {
        received += event.data.chunkLength;
      }
      set({ phase: "downloading", version: update.version, received, total });
    });
    set({ phase: "ready", version: update.version });
  } catch (error) {
    set({ phase: "error", message: friendlyError(error, "download"), during: "download", version: update.version });
  } finally {
    busy = false;
  }
}

/**
 * Installs the downloaded update and restarts Flint. Refused while Minecraft runs: replacing the app under
 * a running game, or restarting it, would end the player's session.
 */
export async function installAndRestart(gameRunning: boolean): Promise<void> {
  const update = pending;
  if (!update || busy || !canInstallNow(state, gameRunning)) return;
  busy = true;
  set({ phase: "installing", version: update.version });
  try {
    await update.install();
    await relaunch();
  } catch (error) {
    set({ phase: "error", message: friendlyError(error, "install"), during: "install", version: update.version });
  } finally {
    busy = false;
  }
}

/**
 * The release's name for the update panel: the first line of its notes (the release's title), plain text, at most
 * {@link NAME_MAX} characters (cut at a word, with an ellipsis). Null when the notes have none. The panel shows only the
 * version and this name; the full notes live in News and on flintclient.com.
 */
export function releaseName(notes: string | null | undefined): string | null {
  const first = (notes ?? "")
    .split(/\r?\n/)
    .map((line) => line.replace(/[*_`#>]+/g, "").replace(/\s+/g, " ").trim())
    .find((line) => line.length > 0);
  if (!first) return null;
  const name = first.replace(/[:.\s]+$/, "");
  if (name.length <= NAME_MAX) return name;
  const cut = name.slice(0, NAME_MAX);
  const space = cut.lastIndexOf(" ");
  return `${(space > NAME_MAX / 2 ? cut.slice(0, space) : cut).replace(/[,;:\s]+$/, "")}…`;
}

const NAME_MAX = 72;

/** Browser preview only (the desktop app ignores it): shows an update state, so the panel can be looked at without a release. */
export function previewUpdate(next: UpdateState): void {
  if (!isTauri()) set(next);
}

// Browser dev only: lets the preview harness drive the update panel (e.g. `__flintPreviewUpdate({ phase: "available", … })`).
if (import.meta.env?.DEV && !isTauri() && typeof window !== "undefined") {
  (window as unknown as { __flintPreviewUpdate?: typeof previewUpdate }).__flintPreviewUpdate = previewUpdate;
}

/** A downloaded update installs only while no game launched from Flint is starting or running. */
export function canInstallNow(current: UpdateState, gameRunning: boolean): boolean {
  return current.phase === "ready" && !gameRunning;
}

/** After a failed download or install: back to "available" so Retry starts again. */
export function retryUpdate(): void {
  if (state.phase !== "error") return;
  if (state.during === "check" || !pending) {
    void checkForUpdates(true);
  } else {
    set({ phase: "available", version: pending.version, notes: pending.body ?? "", date: pending.date ?? null });
    void downloadUpdate();
  }
}

/**
 * After a quiet check fails, retry on this schedule before the next six-hourly check. A fresh launch often reaches the
 * updater before the network is up (Wi-Fi/VPN still connecting), and without a retry the update indicator would stay
 * hidden for six hours for exactly those users — the "shows for some, not others" symptom. Each step is tried once, then
 * the regular interval takes over.
 */
const RETRY_BACKOFF_MS = [45_000, 2 * 60_000, 5 * 60_000, 15 * 60_000, 30 * 60_000];

/** Starts the quiet checks (once, from the shell). Returns a stop function. */
export function startUpdateChecks(): () => void {
  let stopped = false;
  let retry: ReturnType<typeof window.setTimeout> | undefined;
  let attempt = 0;
  const run = async () => {
    if (stopped) return;
    const settled = await checkForUpdates(false);
    // Reached the server (found an update or confirmed current): done until the next interval. Failed: retry soon.
    if (stopped || settled) return;
    retry = window.setTimeout(run, RETRY_BACKOFF_MS[Math.min(attempt, RETRY_BACKOFF_MS.length - 1)]);
    attempt += 1;
  };
  const first = window.setTimeout(run, FIRST_CHECK_DELAY_MS);
  const every = window.setInterval(() => {
    // Each scheduled check starts a fresh retry budget.
    attempt = 0;
    window.clearTimeout(retry);
    void run();
  }, RECHECK_EVERY_MS);
  return () => {
    stopped = true;
    window.clearTimeout(first);
    window.clearTimeout(retry);
    window.clearInterval(every);
  };
}

/** "45%" when the size is known, else the amount received ("12.3 MB"). */
export function progressLabel(received: number, total: number | null): string {
  if (total && total > 0) return t("shell.update.percent", { percent: Math.min(100, Math.floor((received / total) * 100)) });
  return megabytes(received);
}

/** A download size in decimal megabytes with one decimal ("12.3 MB"), in the interface language. */
export function megabytes(bytes: number): string {
  const amount = new Intl.NumberFormat(formatLocale(), { minimumFractionDigits: 1, maximumFractionDigits: 1 }).format(bytes / 1_000_000);
  return t("shell.update.megabytes", { amount });
}
