/*
 * Which of another launcher's screenshot folders the Screenshots tab shows: a remembered checklist by folder path (Flint
 * never knows or says which app a folder belongs to). Every folder found is shown until the player unticks it, so a new
 * folder appears with the rest; one the player hasn't seen yet brings the "Found screenshots in another launcher" list
 * back until they press Done.
 */

export type FolderPicks = { seen: string[]; hidden: string[] };

/** Where the checklist is kept (this computer's app storage; never synced). */
export const FOLDER_PICKS_KEY = "flint-screenshot-folders";

const NONE: FolderPicks = { seen: [], hidden: [] };

const strings = (value: unknown): string[] => (Array.isArray(value) ? value.filter((v): v is string => typeof v === "string") : []);

/** The saved checklist, or an empty one for anything unreadable. */
export function parsePicks(raw: string | null | undefined): FolderPicks {
  if (!raw) return NONE;
  try {
    const value = JSON.parse(raw) as { seen?: unknown; hidden?: unknown } | null;
    return value && typeof value === "object" ? { seen: strings(value.seen), hidden: strings(value.hidden) } : NONE;
  } catch {
    return NONE;
  }
}

/** The folders the player hasn't been shown yet. */
export function unseenFolders(folders: { path: string }[], picks: FolderPicks): string[] {
  return folders.map((f) => f.path).filter((path) => !picks.seen.includes(path));
}

/** Whether a folder's screenshots show (every folder does until it is unticked). */
export const folderShown = (picks: FolderPicks, path: string) => !picks.hidden.includes(path);

/** The screenshots from the folders that show. */
export function shownFromFolders<T extends { folder: string }>(shots: T[], picks: FolderPicks): T[] {
  return picks.hidden.length ? shots.filter((s) => folderShown(picks, s.folder)) : shots;
}

/** The checklist with one folder ticked (`show`) or unticked. */
export function pickFolder(picks: FolderPicks, path: string, show: boolean): FolderPicks {
  const hidden = picks.hidden.filter((p) => p !== path);
  return { ...picks, hidden: show ? hidden : [...hidden, path] };
}

/** The checklist after the player has seen these folders (Done). */
export function markSeen(picks: FolderPicks, folders: { path: string }[]): FolderPicks {
  const seen = [...picks.seen];
  for (const { path } of folders) if (!seen.includes(path)) seen.push(path);
  return { ...picks, seen };
}

/** The saved checklist (empty when storage can't be read). */
export function readPicks(): FolderPicks {
  try {
    return parsePicks(globalThis.localStorage?.getItem(FOLDER_PICKS_KEY));
  } catch {
    return NONE;
  }
}

/** Keeps the checklist for the next time (a full or blocked storage only loses the choice). */
export function writePicks(picks: FolderPicks): void {
  try {
    globalThis.localStorage?.setItem(FOLDER_PICKS_KEY, JSON.stringify(picks));
  } catch {
    // Nothing to do: the tab still shows what the player picked this time.
  }
}
