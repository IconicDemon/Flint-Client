import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import { getCurrentWebview } from "@tauri-apps/api/webview";
import { t } from "./i18n";
import { PERF, recordCall } from "./perf";
import { keptPicture } from "./artKept";
import { withLiveSeason } from "./season";
import type { MemoryLimits } from "./memory";
import { storeFeed, type StoreChanges, type StoreInfo, type StoreOrder, type StoreShopItem, type StoreSlot, type StoreView, type StoreWallet } from "./storeSync";
import type { Group, GroupMessage, InviteView } from "./groups";
import type { ChatMessage, Me, MyStatus, SearchPlayer, SocialSnapshot } from "./social";
import type { CheckedFile } from "./attachments";
import type { AttemptView, CommunityCatalog, ConnectionsView, LinkStart, Recheck, RewardsView } from "./community";
import type { CapeConflict } from "./capeConflict";
import type { Badges } from "./badges";
import type { SignInHealth } from "./connectionStatus";
import type { PlaySession } from "./playStats";
import { confirmExternal } from "./externalLinks";
import type { McArticle, McFeed, McPatchNote, McPatchNoteBody } from "./mcNews";

export type Account = {
  uuid: string;
  username: string;
  skinUrl?: string | null;
  skinModel?: "classic" | "slim" | null;
  addedAt: number;
  qa?: boolean;
  /** An offline account: a name the player chose, no Microsoft sign-in (Settings → Accounts → Add offline account). */
  offline?: boolean;
};

/** No Microsoft sign-in behind the account (an offline account or the QA identity): Store, Friends, skins and Flint AI are closed to it. */
export function isOffline(account: { qa?: boolean; offline?: boolean } | null | undefined): boolean {
  return !!account && (!!account.qa || !!account.offline);
}

/** Minecraft's own rule for a player name, as Settings checks an offline account's name before adding it. */
export const OFFLINE_NAME = /^[A-Za-z0-9_]{3,16}$/;

export type Profile = {
  id: string;
  name: string;
  gameVersion: string;
  loader: "fabric" | "vanilla";
  loaderVersion?: string | null;
  createdAt: number;
  lastPlayed?: number | null;
  installed: boolean;
  modpack?: { projectId: string; versionId: string; title: string; versionNumber?: string; iconUrl?: string | null } | null;
  /** This profile's own heap in MB; absent means Memory in Settings → Java and memory applies. */
  memoryMb?: number | null;
  /** Its icon; absent: the version's picture. */
  icon?: ProfileIcon | null;
  /** When it was pinned to the sidebar (Unix seconds); absent when it isn't. */
  pinnedAt?: number | null;
  /** Time played through Flint, in seconds. */
  playSeconds?: number;
  /** The launcher profile it was imported from (src-tauri/src/import), so a later scan knows it's already here. */
  origin?: { launcher: ImportLauncherId; key: string; importedAt: number } | null;
  /** Edit profile → "Flint in game": false when the player turned Flint off in this profile (launcher only, runtime.rs); absent: on. */
  flintInGame?: boolean | null;
};

// ---------- importing profiles from other launchers (src-tauri/src/import, docs/PROFILE_IMPORT.md) ----------

/** The launchers Flint reads profiles from. "folder" is a folder the player chose (portable or custom installs). */
export type ImportLauncherId = "modrinth" | "curseforge" | "prism" | "multimc" | "lunar" | "feather" | "dawn" | "official" | "gdlauncher" | "atlauncher" | "folder";

export type ImportLauncher = {
  id: ImportLauncherId;
  name: string;
  /** found: it has profiles Flint can read. empty: installed, but no profiles. unreadable: its files couldn't be read (`message` says why). */
  status: "found" | "empty" | "unreadable";
  /** Profiles listed, importable or not. */
  profiles: number;
  /** Of those, how many Flint can bring over (fully or settings only). */
  importable: number;
  message?: string | null;
};

export type ImportLoader = "vanilla" | "fabric" | "quilt" | "forge" | "neoforge" | "unknown";

/**
 * full: Flint runs its version and loader, so the mods come too. settings: Flint runs its version but not its loader
 * (Forge, NeoForge, Quilt), so settings, keybinds, packs, servers and worlds come without the mods. unsupported: Flint
 * doesn't offer its Minecraft version (or it couldn't be read); nothing is imported.
 */
export type ImportSupport = "full" | "settings" | "unsupported";

export type ImportSourceProfile = {
  /** Stable, non-sensitive id of this source profile (a hash); kept on the Flint profile it becomes. */
  key: string;
  name: string;
  gameVersion: string | null;
  loader: ImportLoader;
  loaderVersion: string | null;
  /** Unix seconds. */
  lastPlayed: number | null;
  /** A small data: URL, when the launcher keeps an icon Flint can read. */
  icon: string | null;
  /** Mod files in its mods folder (enabled and disabled). */
  mods: number;
  worlds: number;
  support: ImportSupport;
  /** Why it's settings only or unsupported, in one sentence. */
  supportNote: string | null;
  /** Already in Flint from an earlier import of this same source profile. */
  imported: { profileId: string; name: string } | null;
  /** It shares its game folder with other profiles of the same launcher (for example, the official launcher). */
  sharedFolder: boolean;
};

export type ImportListing = { launcher: ImportLauncher; profiles: ImportSourceProfile[] };

export type ImportPart = "mods" | "config" | "options" | "keybinds" | "resourcepacks" | "shaderpacks" | "servers" | "worlds" | "other";

export type ImportPartPreview = {
  id: ImportPart;
  status: "compatible" | "attention" | "unsupported";
  files: number;
  bytes: number;
  /** Mods: how many come over. Worlds: how many worlds. Otherwise the file count. */
  count: number;
  note: string | null;
};

export type ImportProfilePreview = {
  key: string;
  name: string;
  /** The Flint profile it becomes (its unique name, version and loader), or null when it's blocked. */
  target: { name: string; gameVersion: string; loader: "fabric" | "vanilla" } | null;
  parts: ImportPartPreview[];
  /** Bytes copied with the current choices (worlds only when chosen). */
  bytes: number;
  worldBytes: number;
  warnings: string[];
  /** Why it can't be imported; it's left out of the import. */
  blocker: string | null;
  /** Files that stay behind, each with its reason (a link, sign-in data, too large, not a Fabric mod...). */
  skipped?: ImportSkip[];
};

export type ImportPreview = { profiles: ImportProfilePreview[]; bytes: number; freeBytes: number | null; enoughSpace: boolean };

export type ImportRequest = { launcher: ImportLauncherId; folder?: string | null; keys: string[]; worlds: boolean };

/** One profile of a running import ("import-progress" event, throttled; also `importProgress`). */
export type ImportProfileProgress = {
  key: string;
  name: string;
  state: "waiting" | "copying" | "verifying" | "done" | "failed" | "skipped" | "cancelled";
  bytesDone: number;
  bytesTotal: number;
  filesDone: number;
  filesTotal: number;
  /** What it's copying now ("Mods", "World: Survival"). */
  current: string | null;
  profileId: string | null;
  error: string | null;
};

export type ImportProgress = { job: string; profiles: ImportProfileProgress[] };

export type ImportSkip = { path: string; reason: string };

export type ImportResultProfile = {
  key: string;
  name: string;
  profileId: string | null;
  state: "done" | "failed" | "cancelled" | "skipped";
  error: string | null;
  warnings: string[];
  skipped: ImportSkip[];
  /** What really came over, part by part, after skips (empty when nothing was imported). */
  parts?: ImportPartPreview[];
};

/** An import job's `result`. */
export type ImportResult = { profiles: ImportResultProfile[] };

/** A Minecraft item (`item/diamond`, `block/tnt_side`) on a coloured tile, or the player's own picture. */
export type ProfileIcon = { kind: "item"; name: string; color: string } | { kind: "glyph"; name: string; color: string } | { kind: "image"; file: string };

export type RunState =
  | "uninstalled"
  | "checking"
  | "downloading"
  | "installing"
  | "ready"
  | "launching"
  | "running"
  | "error";

/** A Fabric loader version a profile may use (loader.rs `Choice`): newest first, `reason` says why one can't be used. */
export type LoaderChoice = { version: string; stable: boolean; allowed: boolean; reason?: string; recommended: boolean; current: boolean };
/**
 * `versions` follows the profile as saved; `versionsFlintOn`/`versionsFlintOff` are the same list with and without Flint's
 * runtime asking (loader.rs), so Edit profile follows its "Flint in game" choice before Save.
 */
export type LoaderVersions = {
  loader: string;
  current: string | null;
  versions: LoaderChoice[];
  versionsFlintOn?: LoaderChoice[];
  versionsFlintOff?: LoaderChoice[];
  running: boolean;
};
/** What turning "Flint in game" on or off did (data.rs): `nextLaunch` while the game runs or starts (it applies at the next Play). */
export type FlintInGameSwitch = { profile: Profile; nextLaunch: boolean };
export type LoaderSwitch = { previous: string | null; version: string; nextLaunch: boolean };

/** One thing Repair changed (repair.rs `Fix`), with what puts it back. */
export type RepairUndo = { kind: "loader"; version: string } | { kind: "enable"; file: string } | { kind: "memory"; memoryMb: number | null } | { kind: "javaPath"; path: string };
export type RepairFix = {
  kind: "loader" | "installed" | "updated" | "disabled" | "java" | "memory" | "files" | "reset" | "rosetta";
  /** The mod's name, or "Fabric Loader". */
  name: string;
  from?: string | null;
  to?: string | null;
  /** Why, in a few words ("Flint Client needs 0.19.5 or newer"). */
  reason?: string | null;
  undo?: RepairUndo | null;
};
export type RepairResult = {
  fixed: RepairFix[];
  /** Problems still there after the fixes (each in plain words). */
  remaining: string[];
  /** What the last launch's log says, when nothing could be fixed. */
  logSays: string | null;
  logFile: { folder: string; name: string } | null;
  /** The failure's technical details, for Flint AI. */
  details: string;
};
export type RepairStep = { profileId: string; step: "read" | "check" | "fix" | "files" | "verify" | "done"; label?: string };

export type ProfileState = {
  profileId: string;
  state: RunState;
  stage?: "validate" | "check" | "download" | "install" | "finalize";
  label?: string;
  progress?: number | null;
  bytesDone?: number;
  bytesTotal?: number;
  filesDone?: number;
  filesTotal?: number;
  missingBytes?: number;
  message?: string;
  /** The one-press fix for this failure (game.rs `fail`): "rosetta" when the version needs Rosetta 2 and this Mac lacks it. */
  fix?: "rosetta";
  /** Redacted technical details for a failed launch. */
  detail?: string;
  exitCode?: number | null;
  logFile?: { folder: "logs" | "crash-reports"; name: string };
  demo?: boolean;
  /**
   * While "running": whether the game's window has opened (game.rs `game_window_shown`; on Windows once it shows, elsewhere as
   * the game starts). False while Minecraft is still loading behind the launcher; absent in states from before it existed.
   */
  windowOpen?: boolean;
};

export type AppInfo = {
  version: string;
  /** Release build number (`YYYY.MMDD.HHMM`); null for development builds. */
  build?: string | null;
  commit?: string | null;
  platform: "macos" | "windows" | "linux";
  arch: string;
  dataDir: string;
  qa: boolean;
  forceOnboarding: boolean;
  gatewayConfigured: boolean;
  discordUrl: string | null;
  /** QA builds only: the page to open first. */
  qaStartPage?: string | null;
  /** Measurement builds only: the scenario suite to run after start-up. */
  perfRun?: string | null;
};

export type CatalogVersion = { id: string; available: boolean; releaseTime?: string | null; fabric: boolean };
export type Catalog = { versions: CatalogVersion[]; fabricLoader?: string | null; offline: boolean; latestRelease?: string };

export type ModSource = "user" | "assistant" | "dependency" | "optional" | "manual";
export type ContentKind = "mod" | "resourcepack" | "shader" | "datapack";
export type LibraryKind = ContentKind | "modpack";

export type PlanItem = {
  projectId: string;
  slug: string;
  title: string;
  description?: string;
  iconUrl?: string | null;
  clientSide?: string | null;
  kind: ContentKind;
  versionId?: string | null;
  versionNumber?: string | null;
  versionType?: string | null;
  datePublished?: string | null;
  fileName?: string | null;
  size?: number | null;
  /** The Modrinth author (best effort; resolver plans only). */
  author?: string | null;
  source: ModSource;
  reason?: string | null;
  requiredBy?: string | null;
  /** Every project in the plan that requires this one (`requiredBy` names only the first). */
  requiredByAll?: string[] | null;
  required?: boolean;
  status: "ok" | "unavailable" | "conflict" | "installed" | "not-needed";
  message?: string | null;
  /** A mod already in the profile that this item puts another build of (Sodium 0.9.3 → 0.9.2 for Iris): the version
   *  there now, as its jar declares it. `message` says the change. */
  changesFrom?: string | null;
  /** The file that build replaces (kept for Roll back). */
  replaces?: string | null;
  /** mods_resolve only: "shaderLoader" marks Iris, the mod that loads shader packs. */
  role?: "shaderLoader" | null;
  /** A CurseForge file its author lets players download on CurseForge only: its page there. */
  externalUrl?: string | null;
};

export type ModPlan = {
  items: PlanItem[];
  blockers: string[];
  gameVersion: string;
  loader: string;
  unmatched?: { query: string; source: ModSource; message: string }[];
  /** mods_resolve only: the project each request resolved to, in request order (null when none). */
  matches?: (string | null)[];
  /** content_plan only: whether the profile's game, while it runs, turns new packs on by itself (Flint's runtime is in it). */
  gameApplies?: boolean;
};

export type InstalledItem = {
  kind: ContentKind;
  fileName: string;
  title: string;
  projectId?: string | null;
  versionId?: string | null;
  versionNumber?: string | null;
  iconUrl?: string | null;
  /** Mods: the jar's own logo (src-tauri/src/modicons.rs), for when there's no Modrinth icon or it can't load. */
  localIcon?: string | null;
  slug?: string | null;
  source: ModSource;
  reason?: string | null;
  size: number;
  modified?: number | null;
  enabled: boolean;
  missing: boolean;
  tracked: boolean;
  folder?: boolean;
  world?: string | null;
  requires: string[];
  installedAt?: number;
  canRollback?: boolean;
  previousVersion?: string | null;
  identified?: boolean;
  /** A mod jar of the player's own that Modrinth doesn't know (a GitHub or CurseForge download, a build of their own). */
  custom?: boolean;
  /** Why this jar (one Flint didn't install) can't run in the profile as it is: made for another Minecraft or Java, not a
   *  Fabric mod, damaged (src-tauri/src/custommods.rs). */
  issue?: string | null;
  /** The player keeps this version: Update all leaves it unticked. */
  pinned?: boolean;
  /** A mod put in while the profile's game runs: it applies the next time the profile starts. */
  pendingAdd?: boolean;
  /** A mod taken out in the running game: it goes the next time the profile starts. */
  pendingRemoval?: boolean;
};

export type World = { id: string; name: string; lastPlayed?: number | null; icon?: string | null; datapacks: number };

/** What became of one file added with Add from file or dropped on the Content tab (src-tauri/src/custommods.rs). */
export type AddedFile = {
  source: string;
  fileName?: string | null;
  name?: string | null;
  version?: string | null;
  /** added: in and switched on; off: in, switched off (`reason`); same: already in the profile; refused: not added (`reason`). */
  status: "added" | "off" | "same" | "refused";
  reason?: string | null;
  notes: string[];
  /** Where it went: the mods, resourcepacks or shaderpacks folder. */
  kind?: "mod" | "resourcepack" | "shader";
};
export type AddFilesResult = {
  results: AddedFile[];
  /** The profile moved to a Fabric Loader the added mods need. */
  loader?: { from?: string | null; to: string; by: string[] } | null;
  /** Mods the added ones need, added from Modrinth. */
  installed: string[];
  /** What they need that Flint couldn't find. */
  missing: string[];
  /** The profile's game runs: the mods apply at its next start. */
  restart: boolean;
};
/** Files dragged over or dropped on the window, from the computer's file manager. */
export type FileDrop = { type: "over"; paths: string[] } | { type: "drop"; paths: string[] } | { type: "leave" };

export type ProfileContent = {
  profileId: string;
  mods: InstalledItem[];
  resourcepacks: InstalledItem[];
  shaders: InstalledItem[];
  datapacks: InstalledItem[];
  worlds: World[];
  running: boolean;
  irisInstalled: boolean;
};

/** A project an update adds because its new version needs it (content/updates.rs `version_option`). */
export type UpdateDependency = { projectId: string; title: string; iconUrl?: string | null; kind: ContentKind; versionId: string; versionNumber?: string | null; size?: number | null };

/** One version an item can be updated to: what it adds to the profile, or why it can't go in. */
export type UpdateVersion = {
  versionId: string;
  versionNumber: string;
  versionType: "release" | "beta" | "alpha";
  datePublished: string;
  /** Trimmed; Modrinth has the whole text. */
  changelog: string;
  size?: number | null;
  adds: UpdateDependency[];
  blocked: string | null;
};

/** An update for one installed file. Its own fields are the proposed version; `alternatives` are other newer builds for this profile, newest first. */
export type ContentUpdate = UpdateVersion & {
  kind: ContentKind;
  fileName: string;
  title: string;
  projectId: string;
  iconUrl?: string | null;
  world?: string | null;
  tracked: boolean;
  pinned: boolean;
  currentVersion?: string | null;
  currentVersionId?: string | null;
  alternatives: UpdateVersion[];
  /** CurseForge items: the project's page there (the changelog link). */
  websiteUrl?: string | null;
};

/** A file the check can't ask Modrinth about: a folder, or a file Modrinth doesn't know by its hash. */
export type UnmanagedFile = { kind: ContentKind; fileName: string; title: string; world?: string | null; folder: boolean };

export type UpdateCheck = { updates: ContentUpdate[]; unmanaged: UnmanagedFile[]; checkedAt: number; gameVersion: string; loader: string };

/** What happened to one item of an update job. */
export type UpdateOutcome = { kind: ContentKind; fileName: string; world?: string | null; title: string; reason?: string; newFileName?: string; projectId?: string; from?: string; to?: string };

/** An update job's `result`. */
export type UpdateResult = {
  updated: UpdateOutcome[];
  added: { title: string; versionNumber: string; projectId: string; kind: ContentKind }[];
  failed: UpdateOutcome[];
  skipped: UpdateOutcome[];
  installed: string[];
};

export type RateLimit = { limit?: number | null; remaining?: number | null; resetIn?: number | null };

export type LibraryHit = {
  projectId: string;
  slug: string;
  title: string;
  description: string;
  iconUrl?: string | null;
  author: string;
  downloads: number;
  /** None on CurseForge, which has no follows. */
  follows: number | null;
  categories?: string[] | null;
  versions?: string[] | null;
  latestVersion?: string | null;
  projectType: string;
  clientSide?: string;
  serverSide?: string;
  dateModified?: string;
  gallery?: string | null;
  color?: number | null;
  /** CurseForge projects: their page there. */
  websiteUrl?: string | null;
  source?: "modrinth" | "curseforge";
};

export type LibrarySearchParams = {
  kind: LibraryKind;
  query: string;
  index: "relevance" | "downloads" | "follows" | "updated" | "newest";
  offset: number;
  limit: number;
  gameVersion?: string | null;
  loader?: string | null;
  categories: string[];
  clientOnly?: boolean;
};

export type LibraryResults = {
  hits: LibraryHit[];
  offset: number;
  limit: number;
  total: number;
  stale: boolean;
  staging: boolean;
  rateLimit: RateLimit;
  /** CurseForge only: why it can't be searched right now (no proxy yet, offline, rate limited), else null. */
  unavailable?: "unavailable" | "offline" | "busy" | "ornithe" | null;
  /** With "busy": seconds until CurseForge takes requests again. */
  retryIn?: number | null;
};

export type LibraryProject = {
  id: string;
  slug: string;
  title: string;
  description: string;
  body: string;
  iconUrl?: string | null;
  projectType: string;
  categories: string[];
  additionalCategories?: string[];
  loaders: string[];
  gameVersions: string[];
  clientSide: string;
  serverSide: string;
  downloads: number;
  followers: number;
  license?: { id: string; name: string; url?: string | null } | null;
  published: string;
  updated: string;
  gallery?: { url: string; title?: string | null; featured: boolean }[] | null;
  sourceUrl?: string | null;
  issuesUrl?: string | null;
  wikiUrl?: string | null;
  color?: number | null;
  author?: string | null;
  members: { username: string; role: string; avatarUrl?: string | null; owner: boolean }[];
  stale: boolean;
  websiteUrl?: string | null;
  source?: "modrinth" | "curseforge";
};

export type LibraryVersion = {
  id: string;
  projectId: string;
  name: string;
  versionNumber: string;
  versionType: "release" | "beta" | "alpha";
  gameVersions: string[];
  loaders: string[];
  datePublished: string;
  downloads: number;
  changelog: string;
  dependencies: { project_id?: string | null; version_id?: string | null; dependency_type: string }[];
  files: { filename: string; size: number; primary: boolean }[];
  /** CurseForge: false when its author allows downloads on CurseForge only (Flint links to the file there). */
  downloadable?: boolean;
};

/** `label`: the name shown when `name` is an id (CurseForge's categories). */
export type Category = { name: string; projectType: string; header: string; label?: string };

export type Job = {
  id: string;
  kind: "install" | "update" | "modpack" | "export" | "import";
  profileId?: string | null;
  title: string;
  state: "queued" | "running" | "done" | "failed" | "cancelled";
  stage: string;
  file?: string | null;
  bytesDone: number;
  bytesTotal?: number | null;
  itemsDone: number;
  itemsTotal: number;
  message?: string | null;
  result?: unknown;
  createdAt: number;
};

/**
 * A screenshot in a profile's screenshots folder (screenshots.rs); `modified` in Unix seconds; `taken` the local date and time
 * Minecraft's file name says ("2026-12-20T16:40:05"), null when it doesn't (then `modified` tells).
 */
export type Screenshot = { name: string; size: number; modified: number; taken?: string | null };
/**
 * A folder of another launcher's screenshots, found on this computer (screenshots.rs `discover`): only its path and how many
 * pictures it holds. Which app it belongs to is never known here (Flint names no other client).
 */
export type ScreenshotFolder = { path: string; count: number };
/** Another launcher's screenshot, read-only: `folder` is its folder's path; `path` goes back to Flint as it came (Flint checks it). */
export type OtherScreenshot = Screenshot & { folder: string; path: string };
export type LogFile = { name: string; folder: "logs" | "crash-reports"; kind: "log" | "crash"; size: number; modified?: number | null };
export type ProfileFiles = { path: string; total: number; folders: { id: string; count: number; size: number; exists: boolean }[] };
export type SkinProfile = { name: string; variant: "classic" | "slim"; capes: { id: string; alias: string; active: boolean; dataUrl: string | null }[]; saved?: boolean };
/** A skin in the skin changer's list: `id` is its PNG's SHA-256; `origin` the username or address it came from. */
export type SavedSkin = { id: string; name: string; source: "username" | "url" | "file"; origin: string; variant: "classic" | "slim"; legacy: boolean; addedAt: number };
/** `skin_profile` without asking macOS: the profile, or `locked` when that needs the saved sign-in. */
export type SkinProfileResult = SkinProfile | { locked: true };
export type InstallItem = { versionId: string; kind?: ContentKind; source: ModSource; reason?: string | null };
export type UpdateRequest = { kind: ContentKind; fileName: string; versionId: string; world?: string | null };
export type FolderKind = "data" | "game" | "profiles" | "profile" | "mods" | "resourcepacks" | "shaderpacks" | "saves" | "screenshots" | "config" | "logs" | "backups";

/** Settings → Storage (src-tauri/src/storage.rs): every byte of Flint's folder in one of these. */
export type StorageCategoryId = "game" | "profiles" | "runtimes" | "cache" | "rollback" | "sync" | "temporary" | "other";
export type CleanupKind = "cache" | "temporary" | "unusedGame" | "rollback";
export type StorageProfile = {
  /** None for a folder no profile uses any more (a removed profile's kept folder). */
  id: string | null;
  name: string;
  folder: string;
  gameVersion: string | null;
  loader: string | null;
  /** The profile's own files: worlds, mods, packs, configs (not its backups). */
  bytes: number;
  rollbackBytes: number;
  rollbackFiles: number;
  syncBackupBytes: number;
  syncBackups: number;
};
export type StorageOverview = {
  root: string;
  total: number;
  categories: { id: StorageCategoryId; bytes: number; files: number }[];
  /** Biggest first. */
  profiles: StorageProfile[];
  /** Hard links to files already counted (macOS, Linux), not counted again. */
  linkedBytes: number;
  reclaimable: Record<CleanupKind, number>;
  scannedAt: number;
  /** Why nothing may be removed right now (a game runs, an install is going on). */
  busy: string | null;
};
export type CleanupPlan = {
  kind: CleanupKind;
  /** Names this exact plan; a cleanup runs only while its files are still the ones shown. */
  id: string;
  bytes: number;
  files: number;
  groups: { label: string; bytes: number; files: number }[];
  note: string | null;
  busy: string | null;
};
export type CleanupResult = { removedBytes: number; removedFiles: number; failed: { name: string; error: string }[] };
/** Settings → Troubleshooting → Error history (src-tauri/src/troubleshoot.rs). */
export type ErrorEntry = { at: number; kind: "job" | "profile" | "game"; title: string; message: string; gameVersion?: string | null };
export type EnvironmentInfo = { os: string; arch: string; cpu: string | null; threads: number; memoryMb: number | null };
export type SavedDiagnostics = { path: string; size: number; files: number };

/** `news_feed`: a release from Flint's public release feed, already checked field by field (src-tauri/src/data.rs
 *  `feed_releases`; lib/newsLinks.ts `newsReleases` checks it again). `page_url` only when it is exactly the version's page. */
/** A world or server Home's Quick Play offers: `target` is the world's folder or the server's address; `icon` a PNG data URL. */
export type QuickPlayEntry = { key: string; kind: "world" | "server"; profileId: string; profileName: string; version: string; loader: string; name: string; target: string; detail: string; icon: string | null; lastPlayed: number };

export type FeedRelease = {
  version: string;
  date: string;
  title: string;
  summary: string;
  page_url: string | null;
  /** The release's cover on flintclient.com (1.0.3+ feeds; only that version's own cover address), or null. */
  image?: { url: string; width: number; height: number; alt: string } | null;
};

/** `partners_feed` (src-tauri/src/partners): the Store's Partners API v1 body as it came (parse with lib/partners.ts), and where it came from. */
export type PartnersAnswer = {
  source: "network" | "confirmed" | "cache" | "none";
  problem: "offline" | "unavailable" | "rate-limited" | "invalid" | null;
  body: unknown;
  fetchedAt: number | null;
  /** Pictures load from `<mediaBase><sha256>`, served by the launcher after it checked them. */
  mediaBase: string;
  mediaProjects: string[];
  /** Development only: listings may name a server on this computer. */
  allowLoopback: boolean;
};
/** What Play would do for a partner server in a profile (partners_play_preview); nothing is changed. */
export type PartnerPlayPreview = { address: string; listed: boolean; listProblem: string | null; blocked: string | null; othersRunning: string[] };
/** What the launch did with the profile's server list. */
export type PartnerListing = { address: string; added: boolean; alreadyListed: boolean; problem: string | null };
/** The launcher's own status ping of a partner server (never the backend's verified numbers). */
export type PartnerServerCheck = { reachable: boolean; pingMs: number | null; version: string | null };
/** Home's sponsored card (src-tauri/src/showcase): Flint Admin's launcher slides, checked by the launcher. */
export type ShowcaseSlide = {
  id: string;
  title: string;
  alt: string;
  width: number;
  height: number;
  /** The picture's SHA-256: a new picture is a new key. */
  imageKey: string;
  /** Where a click goes (`example.com`); null: the slide isn't clickable. */
  linkHost: string | null;
  /** When it stops showing (ms since the epoch). */
  endsAt: number | null;
  weight: number;
};
export type ShowcaseAnswer = { slides: ShowcaseSlide[]; rotateMs: number };

/** A part of a profile a `.flintpack` can carry (src-tauri/src/flintpack.rs `Section`). */
export type PackSection = "mods" | "resourcepacks" | "shaderpacks" | "config" | "options" | "flint" | "worlds";
/** What one section of a profile (export) or a pack (import) holds. `worlds` counts worlds; `downloads`, files fetched from Modrinth. */
export type PackSectionInfo = { id: PackSection; files: number; size: number; worlds?: number | null; downloads?: number };
export type PackPreview = {
  path: string;
  fileName?: string | null;
  /** The name inside the file, and the name the new profile gets (made unique among existing profiles). */
  packName: string;
  name: string;
  gameVersion: string;
  loader: "fabric" | "vanilla";
  loaderVersion?: string | null;
  modpack?: { title: string; iconUrl?: string | null } | null;
  sections: PackSectionInfo[];
  totalSize: number;
  downloads: number;
  createdAt: number;
  generator: string;
  /** Why this Flint can't import it (an unsupported Minecraft version), or null. */
  blocker?: string | null;
};

export type ModTarget = { profileId: string } | { gameVersion: string };

export type ResolveKind = "mod" | "resourcepack" | "shader";

export type ResolveRequest = { project?: string; query?: string; source: ModSource; reason?: string; kind?: ResolveKind };

/** Flint AI's searches for one verified Minecraft account, as the server counts them. */
/** Rich Presence as the backend sees it: off, waiting for a game, showing on Discord, or Discord not running. */
export type DiscordStatus = "off" | "idle" | "connected" | "unavailable";

/** Settings → Auto Sync (auto_sync_* in src-tauri/src/gamesettings/autosync): the one line the row may show
 * under its switch, either "waiting" (no game has given it anything yet) or a notice. */
export type AutoSyncStatus = { enabled: boolean; waiting: boolean; notice?: { id: string; text: string } };

/** Settings → Syncing's switches (autosync/switches.rs). */
export type AutoSyncSwitchId = "gameOptions" | "keybinds" | "servers" | "resourcePacks" | "shaderPacks" | "hotbars" | "commandHistory" | "modSettings";

/** Everything Settings → Syncing shows (auto_sync_overview). Profile references are ids. */
export type AutoSyncOverview = {
  enabled: boolean;
  waiting: boolean;
  notices: { id: string; text: string }[];
  switches: { id: AutoSyncSwitchId; on: boolean; startedFrom?: string; startedAt?: number }[];
  /** Most recently played first. */
  profiles: {
    id: string;
    name: string;
    gameVersion: string;
    excluded: boolean;
    /** Auto Sync can start from it now. */
    canStart: boolean;
    /** Why it only gives its changes, or joins later. */
    note?: string;
    backups: number;
    lastBackup?: number;
    lastPlayed?: number;
  }[];
  startedFrom?: string;
  defaultSource?: string;
  lastSync?: { at: number; profile: string };
};

/** Settings → Java and memory (src-tauri/src/javaplan.rs). */
export type JavaUse = { component: string; major: number; minimum: number; fallback?: number };
export type JavaOverview = {
  versions: { version: string; withMenu: JavaUse; withoutMenu: JavaUse; note?: string }[];
  runtimes: { component: string; version?: string; major?: number; size: number }[];
  custom?: { path: string; version?: string; major?: number; problem?: string };
  inGameMenu: boolean;
  automatic: boolean;
};

// ---------- the 1.0.5 Store pages (src-tauri/src/store/storefront.rs) ----------

/** One item as the Store pages show it: the game's locked-item shape plus the Store-page fields. Pictures: storeShopAsset(id). */
export type StorefrontItem = {
  id: string;
  slug: string;
  kind: string;
  slot: StoreSlot | null;
  name: string;
  /** Merit price now (after any markdown); null: not sold for Merit (card only, or a reward). */
  priceCoins: number | null;
  /** Card price now in minor units (499 is $4.99) and its currency. */
  priceMinor?: number;
  currency?: string;
  art: number | null;
  animated: boolean;
  animation?: unknown;
  model?: unknown;
  /** "store": for sale; "reward": a community reward (earned). */
  source: "store" | "reward";
  unlock?: string;
  /** null: one of Flint's own. */
  creator: { handle: string; name: string } | null;
  /** Staff collections by slug; `collection` is the first of them. */
  collections: string[];
  collection: string | null;
  /** Prices before the markdown (the price itself when not on sale). */
  listPrice: number | null;
  listPriceMinor: number | null;
  /** 0-99: on sale when above 0. */
  markdownPercent: number;
  limited: boolean;
  seasonal: boolean;
  seasonLabel: string | null;
  /** The season's end, the player's local wall clock as the Store wrote it ("2027-01-02T00:00:00", exclusive); none: no end. */
  seasonUntil?: string | null;
  tags: string[];
  hd: boolean;
  description: string | null;
  releasedAt: string | null;
  owned: boolean;
};

export type StorefrontCollection = { slug: string; title: string; description: string | null; ids: string[] };

export type StorefrontCatalog = { items: StorefrontItem[]; collections: StorefrontCollection[]; signedIn: boolean; stale: boolean };

export type StorefrontBanner = {
  id: string;
  title: string;
  alt: string;
  /** The picture itself, a data URL (the launcher's store_home; null when it couldn't be had). */
  art: string | null;
  imageUrl: string | null;
  width: number | null;
  height: number | null;
  /** Where it leads: a collection slug or an item (only when listed), else linkUrl (https on the Store's host) in the browser. */
  collection: string | null;
  linkCosmeticId: string | null;
  linkUrl: string | null;
};

export type StorefrontHome = { banners: StorefrontBanner[]; featured: string[]; collections: StorefrontCollection[]; rotateMs: number };

export type StorefrontCreator = {
  handle: string;
  name: string;
  displayName: string;
  /** "#rrggbb" */
  accent: string | null;
  bio: string | null;
  links: { url: string; label: string }[];
  itemCount: number;
  /** Picture ids: storeArt(avatar). */
  avatar: string | null;
  banner: string | null;
  /** The checked https addresses of the same pictures. */
  avatarUrl: string | null;
  bannerUrl: string | null;
  /** In the list only: the newest items (at most 3), as ids and as catalog items. */
  previewIds?: string[];
  previewItems?: StorefrontItem[];
};

export type StorefrontCreatorPage = { creator: StorefrontCreator; items: StorefrontItem[]; featured: string[]; sections: { title: string; ids: string[] }[] };

/** A Merit purchase's answer (never thrown: `ok` says). */
export type StorefrontBuyResult =
  | { ok: true; balance: number | null; orderId: string | null; replay: boolean }
  | {
      ok: false;
      error:
        | "insufficient_coins"
        | "price_changed"
        | "already_owned"
        | "not_for_sale"
        | "gift_requires_cart"
        | "invalid"
        | "rate_limited"
        | "signed_out"
        | "offline"
        | "unavailable";
      message: string;
      /** insufficient_coins: the balance now. */
      balance?: number | null;
      /** price_changed: the new Merit price. */
      price?: number | null;
    };

/** The result of linking a creator code (store_creator_link). "linked" carries the grant; the rest are friendly refusals. */
export type CreatorLink =
  | { status: "linked"; creator: { username: string; displayName: string }; capesOwned: number; capesGiven: number; version: number }
  | { status: "invalidCode" }
  | { status: "alreadyLinked" }
  | { status: "locked" }
  | { status: "limited" };

/** The creator the player supports in the Store (store_supported_creator): kept 30 days from savedAt (seconds). */
export type SupportedCreator = { code: string; name: string; username: string; savedAt: number };

/** What a typed creator code came to (store_support_creator); "supported" is now kept. */
export type CreatorSupport =
  | ({ status: "supported" } & SupportedCreator)
  | { status: "invalid" }
  | { status: "notFound" }
  | { status: "limited" }
  | { status: "offline" }
  | { status: "unavailable" };

export type AiQuota = { limit: number; remaining: number; resetInMs: number | null };

/** The `ai_suggest` answer (the gateway's /v1/intents contract after Flint's validation). */
export type AiIntentsResponse = {
  goals: { category: string; kind?: ResolveKind; label: string; why?: string | null; searches: string[]; projects: string[]; lookup?: boolean; nameHint?: string | null }[];
  constraints: { lowEndHardware: boolean; ramGb: number | null; keepVanilla: boolean };
  exclude: string[];
  note: string | null;
  model: string | null;
  quota?: AiQuota | null;
  replayed?: boolean;
};

/** "0.4.0 (build 2026.1013.1910, a1b2c3d4)", or "0.4.0 (development)" for builds without a build number. */
export function releaseLabel(info: Pick<AppInfo, "version" | "build" | "commit">): string {
  const { version, build, commit } = info;
  if (!build) return t("app.release.development", { version });
  return commit ? t("app.release.buildCommit", { version, build, commit }) : t("app.release.build", { version, build });
}

/** season_get / season_refresh: the config (checked again in lib/season.ts), where it came from, the QA preview. */
export type SeasonAnswer = { config: unknown; source: "remote" | "cache" | "builtin"; preview: string | null };

const inTauri = typeof window !== "undefined" && "__TAURI_INTERNALS__" in window;
type MockModule = typeof import("./devMock");
let mock: MockModule | null = null;

export async function initBridge() {
  if (!inTauri && import.meta.env.DEV) {
    mock = await import("./devMock");
  }
}

export const isDesktop = () => inTauri;

/** Any command by name (the Store 1.0.5 pages adapt the newer commands in lib/storeApi.ts). */
export const callCommand = <T,>(command: string, args?: Record<string, unknown>) => call<T>(command, args);

function call<T>(command: string, args?: Record<string, unknown>): Promise<T> {
  if (mock) {
    if (!PERF) return mock.invoke(command, args) as Promise<T>;
    const started = performance.now();
    return (mock.invoke(command, args) as Promise<T>).finally(() => recordCall(command, performance.now() - started));
  }
  if (!inTauri) return Promise.reject(new Error(t("app.errors.desktopOnly")));
  if (PERF) {
    // Measurement builds only: how often each command is called and how long it takes to answer.
    const started = performance.now();
    return invoke<T>(command, args).finally(() => recordCall(command, performance.now() - started));
  }
  return invoke<T>(command, args);
}

/**
 * Files from the computer's file manager dragged over, dropped on or dragged off the window (the window takes file drops
 * itself, so the page never sees them as HTML drops). Returns the unsubscribe.
 */
export function onFileDrop(handler: (drop: FileDrop) => void): () => void {
  if (mock) return mock.listen("file-drop", handler as (p: unknown) => void);
  if (!inTauri) return () => {};
  let off: (() => void) | null = null;
  let disposed = false;
  let over: string[] = [];
  void getCurrentWebview()
    .onDragDropEvent((e) => {
      const p = e.payload;
      if (p.type === "enter") over = p.paths;
      if (p.type === "enter" || p.type === "over") handler({ type: "over", paths: over });
      else if (p.type === "drop") handler({ type: "drop", paths: p.paths });
      else handler({ type: "leave" });
    })
    .then((unlisten) => {
      if (disposed) unlisten();
      else off = unlisten;
    });
  return () => {
    disposed = true;
    off?.();
  };
}

export function subscribe<T>(event: string, handler: (payload: T) => void): () => void {
  if (mock) return mock.listen(event, handler as (p: unknown) => void);
  if (!inTauri) return () => {};
  let off: (() => void) | null = null;
  let disposed = false;
  void listen<T>(event, (e) => handler(e.payload)).then((unlisten) => {
    if (disposed) unlisten();
    else off = unlisten;
  });
  return () => {
    disposed = true;
    off?.();
  };
}

/** Passes a Store answer on to `storeFeed` and returns it. */
function fed(view: StoreView): StoreView {
  storeFeed.publish({ kind: "view", view });
  return view;
}

/**
 * Store answers the app didn't ask for (a cape put on in a game's Cosmetics window: src-tauri `store::announce`), passed on
 * to `storeFeed` like its own. Returns the unsubscribe.
 */
export function followStoreAnswers(): () => void {
  return subscribe<StoreView>("store-view", (view) => void fed(view));
}

export function errorText(error: unknown): string {
  if (typeof error === "string") return error;
  if (error instanceof Error) return error.message;
  return t("app.errors.unknown");
}

export const api = {
  appInfo: () => call<AppInfo>("app_info"),
  /** Measurement builds only (see lib/perf.ts). */
  perfWrite: (name: string, json: string) => call<void>("perf_write", { name, json }),
  perfEmitLoad: (profileId: string, seconds: number) => call<void>("perf_emit_load", { profileId, seconds }),
  settingsGet: () => call<Record<string, unknown>>("settings_get"),
  /** The seasonal look (src-tauri/src/season.rs): the last good dates at once, then Flint's public copy (3 s at most). */
  seasonGet: () => call<SeasonAnswer>("season_get"),
  /** Linux only: the private 127.0.0.1 base the Village loop streams from; null elsewhere or when it can't start. */
  seasonMediaBase: () => call<string | null>("season_media_base"),
  seasonRefresh: () => call<SeasonAnswer>("season_refresh"),
  settingsSet: (settings: Record<string, unknown>) => call<void>("settings_set", { settings }),
  /** Turns Auto Sync on (starting from `source`, or the most recently played profile; every existing profile is
   * taken as it is) or off (nothing is removed). */
  autoSyncSetEnabled: (enabled: boolean, source?: string) => call<AutoSyncStatus>("auto_sync_set_enabled", { enabled, source }),
  autoSyncOverview: () => call<AutoSyncOverview>("auto_sync_overview"),
  /** One kind on or off; turned on while Auto Sync is on, it starts from `source`. */
  autoSyncSetSwitch: (id: AutoSyncSwitchId, on: boolean, source?: string) => call<AutoSyncOverview>("auto_sync_set_switch", { id, on, source }),
  /** "Don't sync this profile": its files are never read or written while it is left out. */
  autoSyncSetExcluded: (profileId: string, excluded: boolean) => call<AutoSyncOverview>("auto_sync_set_excluded", { profileId, excluded }),
  autoSyncOpenBackups: (profileId: string) => call<void>("auto_sync_open_backups", { profileId }),
  autoSyncStatus: () => call<AutoSyncStatus>("auto_sync_status"),
  autoSyncDismiss: (id: string) => call<AutoSyncStatus>("auto_sync_dismiss", { id }),
  onboardingGet: () => call<Record<string, unknown>>("onboarding_get"),
  onboardingSet: (value: Record<string, unknown>) => call<void>("onboarding_set", { value }),

  signIn: () => call<Account>("auth_sign_in"),
  cancelSignIn: () => call<void>("auth_cancel"),
  /** "Open again" while a sign-in waits: Microsoft's sign-in page or microsoft.com/link only. */
  openSignInPage: (url: string) => call<void>("auth_open_again", { url }),
  qaAccount: () => call<Account>("auth_qa_account"),
  accounts: () => call<{ active: string | null; accounts: Account[] }>("accounts_list"),
  setActiveAccount: (uuid: string) => call<void>("accounts_set_active", { uuid }),
  refreshAccount: (uuid: string) => call<Account>("accounts_refresh", { uuid }),
  /** Whether the active account can still play (lib/connectionStatus.ts). */
  authStatus: () => call<SignInHealth>("auth_status"),
  removeAccount: (uuid: string) => call<void>("accounts_remove", { uuid }),
  addOfflineAccount: (username: string) => call<Account>("accounts_add_offline", { username }),
  skin: (uuid: string) => call<{ dataUrl: string | null; capeUrl?: string | null; model: "classic" | "slim" }>("skin_texture", { uuid }),
  /** The default skin Minecraft gives an offline player of this name (Steve for a name that isn't usable); none before Minecraft is installed. */
  offlineSkin: (name: string) => call<{ dataUrl: string | null; model: "classic" | "slim" }>("offline_skin", { name }),
  /** `interactive: false` never causes a keychain prompt (see skins.rs). */
  skinProfile: (uuid: string, interactive: boolean) => call<SkinProfileResult>("skin_profile", { uuid, interactive }),
  skinUpload: (uuid: string, pngBase64: string, variant: "classic" | "slim") => call<SkinProfile>("skin_upload", { uuid, pngBase64, variant }),
  skinReset: (uuid: string) => call<SkinProfile>("skin_reset", { uuid }),
  /**
   * The skin changer's list (src-tauri/src/skin_library.rs), kept per account on this computer. Adding never changes the
   * account's skin; only Apply uploads one (Minecraft's skin API, as the Skins page's upload does).
   */
  skinLibraryList: (uuid: string) => call<SavedSkin[]>("skin_library_list", { uuid }),
  skinLibraryAdd: (uuid: string, source: { from: "username" | "url"; value: string }) => call<SavedSkin>("skin_library_add", { uuid, source }),
  /** A skin PNG picked on this computer, kept with the arm model chosen. */
  skinLibraryUpload: (uuid: string, name: string, bytes: Uint8Array, variant: "classic" | "slim") => call<SavedSkin>("skin_library_upload", { uuid, name, bytes: Array.from(bytes), variant }),
  skinLibraryRemove: (uuid: string, id: string) => call<void>("skin_library_remove", { uuid, id }),
  skinLibraryPng: (uuid: string, id: string) => call<string>("skin_library_png", { uuid, id }),
  skinLibraryApply: (uuid: string, id: string, variant: "classic" | "slim") => call<SkinProfile>("skin_library_apply", { uuid, id, variant }),
  capeSet: (uuid: string, capeId: string | null) => call<SkinProfile>("cape_set", { uuid, capeId }),

  profiles: () => call<{ selected: string | null; profiles: Profile[] }>("profiles_list"),
  createProfile: (name: string, gameVersion: string, loader: string, select: boolean) =>
    call<Profile>("profiles_create", { name, gameVersion, loader, select }),
  renameProfile: (id: string, name: string) => call<Profile>("profiles_rename", { id, name }),
  /** `null` goes back to the launcher-wide memory setting. */
  setProfileMemory: (id: string, memoryMb: number | null) => call<Profile>("profiles_set_memory", { id, memoryMb }),
  setProfileFlintInGame: (id: string, on: boolean) => call<FlintInGameSwitch>("profiles_set_flint_in_game", { id, on }),
  /** Minecraft 1.8.9's opt-in Argentum renderer (Argentum + Pylon from Modrinth, on Mojang's Java 25): content.rs ENHANCED_RENDERING_189. */
  enhancedRendering: (profileId: string) => call<{ available: boolean; on: boolean }>("enhanced_rendering", { profileId }),
  /** On: the install job's id (null when nothing was missing). Off: the mods are taken out at once. */
  setEnhancedRendering: (profileId: string, on: boolean) => call<string | null>("set_enhanced_rendering", { profileId, on }),
  /** The opt-in "Resource pack features" set (OptiFine resource-pack formats on Fabric, from Modrinth): content/packfeatures.rs. */
  packFeatures: (profileId: string) => call<{ available: boolean; on: boolean }>("pack_features", { profileId }),
  /** On: the install job's id (null when nothing was missing). Off: the mods are taken out at once. */
  setPackFeatures: (profileId: string, on: boolean) => call<string | null>("set_pack_features", { profileId, on }),
  /** An item on a tile, or `null` for the version's picture again. */
  setProfileIcon: (id: string, icon: ProfileIcon | null) => call<Profile>("profiles_set_icon", { id, icon }),
  /** The system's open dialog, then the picture as the profile's icon; `null` when cancelled. */
  chooseProfileIconPicture: (id: string) => call<Profile | null>("profiles_choose_icon_picture", { id }),
  profileIconPicture: (id: string) => call<string | null>("profiles_icon_picture", { id }),
  setProfilePinned: (id: string, pinned: boolean) => call<Profile>("profiles_set_pinned", { id, pinned }),
  /** The icon picker's items and tiles, with each item's picture from the player's installed Minecraft (empty until one is). */
  profileIconTextures: () =>
    call<{ groups: { name: string; icons: string[] }[]; icons: string[]; colors: string[]; textures: Record<string, string> }>("profile_icon_textures"),
  selectProfile: (id: string) => call<void>("profiles_select", { id }),
  duplicateProfile: (id: string, name: string) => call<Profile>("profiles_duplicate", { id, name }),
  deleteProfile: (id: string, deleteFiles: boolean) => call<{ keptFolder: string | null }>("profiles_delete", { id, deleteFiles }),
  inspectProfile: (id: string) =>
    call<{ profile: Profile; path: string; mods: number; worlds: number; screenshots: number; resourcePacks: number }>(
      "profiles_inspect",
      { id },
    ),
  catalog: () => call<Catalog>("version_catalog"),
  news: () => call<{ entries: FeedRelease[]; offline: boolean }>("news_feed"),
  /** The News page (1.0.9): Mojang's Java news and patch notes, checked and kept for offline by src-tauri/src/mcnews.rs. */
  mcNews: () => call<McFeed<McArticle>>("mc_news"),
  mcPatchNotes: () => call<McFeed<McPatchNote>>("mc_patch_notes"),
  mcPatchNote: (id: string) => call<McPatchNoteBody>("mc_patch_note", { id }),
  /** Home's Quick Play (1.0.9, src-tauri/src/quickplay.rs): the last worlds and servers, newest first. */
  quickPlayRecent: () => call<QuickPlayEntry[]>("quick_play_recent"),
  quickPlayLaunch: (profileId: string, kind: QuickPlayEntry["kind"], target: string) => call<void>("quick_play_launch", { profileId, kind, target }),

  /** Partners (src-tauri/src/partners). `cache`: the cached copy only; `auto`: asks the Store unless it did within its max-age. */
  partnersFeed: (mode: "cache" | "auto" | "force" = "auto") => call<PartnersAnswer>("partners_feed", { mode }),
  partnersFavorites: () => call<string[]>("partners_favorites"),
  partnersSetFavorite: (id: string, on: boolean) => call<string[]>("partners_set_favorite", { id, on }),
  partnersPlayPreview: (partnerId: string, profileId: string) => call<PartnerPlayPreview>("partners_play_preview", { partnerId, profileId }),
  /** Only after the player confirmed: adds the server to that profile's list, launches it and joins the server. */
  partnersPlay: (partnerId: string, profileId: string) => call<PartnerListing>("partners_play", { partnerId, profileId }),
  partnersCheckServer: (partnerId: string) => call<PartnerServerCheck>("partners_check_server", { partnerId }),

  /** Home's sponsored card (src-tauri/src/showcase): the slides to show now; a slide's checked picture; opens its link. */
  showcaseSlides: () => call<ShowcaseAnswer>("showcase_slides"),
  showcaseImage: (id: string) => call<ArrayBuffer>("showcase_image", { id }),
  showcaseOpen: (id: string) => call<void>("showcase_open", { id }),

  profileStates: () => call<Record<string, ProfileState>>("profile_states"),
  /** `quiet`: a background probe that shows no "Checking" state and never holds the profile. */
  checkProfile: (id: string, opts?: { quiet?: boolean }) => call<{ ready: boolean; missingBytes: number; missingFiles: number }>("profile_check", { id, quiet: !!opts?.quiet }),
  installProfile: (id: string, repair = false) => call<void>("profile_install", { id, repair }),
  /** Edit profile → Version: the Fabric loader versions this profile may use, and the switch to one (loader.rs). */
  loaderVersions: (id: string) => call<LoaderVersions>("profile_loader_versions", { id }),
  setLoader: (id: string, version: string) => call<LoaderSwitch>("profile_set_loader", { id, version }),
  /** Repair (repair.rs): reads why the last start failed, fixes what it can, and says what it did; `repair-step` events show its steps. */
  repairProfile: (id: string) => call<RepairResult>("profile_repair", { id }),
  undoRepair: (id: string, undo: RepairUndo) => call<void>("profile_repair_undo", { id, undo }),
  cancelInstall: (id: string) => call<void>("profile_cancel", { id }),
  launch: (id: string) => call<void>("profile_launch", { id }),
  stop: (id: string) => call<void>("profile_stop", { id }),

  librarySearch: (params: LibrarySearchParams) => call<LibraryResults>("library_search", { params }),
  libraryProject: (id: string) => call<LibraryProject>("library_project", { id }),
  libraryVersions: (id: string, kind: LibraryKind, gameVersion?: string | null) =>
    call<{ versions: LibraryVersion[]; stale: boolean }>("library_versions", { id, kind, gameVersion }),
  libraryTags: () => call<{ categories: Category[] }>("library_tags"),
  libraryStatus: () => call<{ base: string; staging: boolean; userAgent: string; rateLimit: RateLimit }>("library_status"),
  /** CurseForge through Flint's Store proxy (src-tauri/src/curseforge.rs). Projects and versions open with libraryProject/libraryVersions (`cf:` ids). */
  curseforgeSearch: (params: LibrarySearchParams) => call<LibraryResults>("curseforge_search", { params }),
  curseforgeCategories: () => call<{ categories: Category[] }>("curseforge_categories"),
  /** A CurseForge file's changelog (HTML, sanitized when shown), fetched when it's opened. */
  curseforgeChangelog: (projectId: string, versionId: string) => call<string>("curseforge_changelog", { projectId, versionId }),

  resolveMods: (target: ModTarget, requests: ResolveRequest[]) => call<ModPlan>("mods_resolve", { ...target, requests }),
  installMods: (profileId: string, items: InstallItem[]) =>
    call<{ installed: string[]; failed: { versionId: string; message: string }[] }>("mods_install", { profileId, items }),
  planContent: (profileId: string, requests: { kind: ContentKind; project: string; versionId?: string | null; source?: ModSource }[]) =>
    call<ModPlan>("content_plan", { profileId, requests }),
  /** `enableLive`: while the profile's game runs, also turn the packs installed on in it (off unless asked). */
  installContent: (profileId: string, title: string, items: InstallItem[], world?: string | null, enableLive?: boolean) =>
    call<string>("content_install", { profileId, title, items, world: world ?? null, enableLive: enableLive ?? false }),
  installModpack: (projectId: string, versionId: string | null, name: string | null, title: string) =>
    call<string>("modpack_install", { projectId, versionId, name, title }),
  content: (profileId: string) => call<ProfileContent>("content_list", { profileId }),
  identifyContent: (profileId: string) => call<{ identified: number }>("content_identify", { profileId }),
  /** Adds the player's own mod jars, resource packs and shader packs (paths on this computer): each is checked and goes in, or says why not. */
  addContentFiles: (profileId: string, paths: string[]) => call<AddFilesResult>("content_add_files", { profileId, paths }),
  /** Add from file: the system's picker for Fabric mod jars and pack zips; empty when cancelled. */
  pickModFiles: () => call<string[]>("content_pick_mod_files"),
  setEnabled: (profileId: string, fileNames: string[], enabled: boolean) => call<void>("content_set_enabled", { profileId, fileNames, enabled }),
  removeContent: (profileId: string, items: { kind: ContentKind; fileName: string; world?: string | null }[]) =>
    call<void>("content_remove", { profileId, items }),
  /** "Show in folder": opens the item's folder with that file selected (or just the folder, if the file is gone). */
  revealContent: (profileId: string, item: { kind: ContentKind; fileName: string; world?: string | null }) => call<void>("content_reveal", { profileId, item }),
  rollbackContent: (profileId: string, kind: ContentKind, projectId: string, world?: string | null) =>
    call<void>("content_rollback", { profileId, kind, projectId, world: world ?? null }),
  /** Identifies hand-added files first, then checks everything the profile can take. */
  contentUpdates: (profileId: string) => call<UpdateCheck>("content_updates", { profileId }),
  /** One job for all of them; its `result` is an `UpdateResult`. */
  updateContent: (profileId: string, items: UpdateRequest[]) => call<string>("content_update", { profileId, items }),
  pinContent: (profileId: string, items: { kind: ContentKind; fileName: string; world?: string | null }[], pinned: boolean) =>
    call<void>("content_pin", { profileId, items, pinned }),
  /** `.flintpack` export and import (src-tauri/src/flintpack.rs). Export and import run as jobs. */
  packScan: (profileId: string) => call<{ sections: PackSectionInfo[] }>("flintpack_scan", { profileId }),
  packPickSave: (profileId: string) => call<string | null>("flintpack_pick_save", { profileId }),
  packPickOpen: () => call<string | null>("flintpack_pick_open"),
  packExport: (profileId: string, sections: PackSection[], path: string) => call<string>("flintpack_export", { profileId, sections, path }),
  packInspect: (path: string) => call<PackPreview>("flintpack_inspect", { path }),
  packImport: (path: string, name: string) => call<string>("flintpack_import", { path, name }),
  packReveal: (path: string) => call<void>("flintpack_reveal", { path }),
  /** The `.flintpack` Flint was opened with (double-click), handed over once. */
  packTakeOpened: () => call<string | null>("flintpack_take_opened"),
  worlds: (profileId: string) => call<World[]>("profile_worlds", { profileId }),
  screenshots: (profileId: string) => call<Screenshot[]>("profile_screenshots", { profileId }),
  /** Recorded play sessions, oldest first (playstats.rs). */
  playSessions: () => call<PlaySession[]>("play_sessions"),
  /** A screenshot scaled down, as a data URL. */
  screenshotPicture: (profileId: string, name: string) => call<string>("profile_screenshot_picture", { profileId, name }),
  /** Opens a screenshot in the system viewer, or (`reveal`) shows it in its folder. */
  openScreenshot: (profileId: string, name: string, reveal: boolean) => call<void>("profile_screenshot_open", { profileId, name, reveal }),
  /** Other launchers' screenshot folders and their screenshots (read-only; folders by path only). */
  otherScreenshots: () => call<{ folders: ScreenshotFolder[]; shots: OtherScreenshot[] }>("other_screenshots"),
  otherScreenshotPicture: (path: string) => call<string>("other_screenshot_picture", { path }),
  openOtherScreenshot: (path: string, reveal: boolean) => call<void>("other_screenshot_open", { path, reveal }),
  /** Copies another app's screenshot into the profile's own screenshots folder; the copy's file name. */
  copyOtherScreenshot: (profileId: string, path: string) => call<string>("other_screenshot_copy", { profileId, path }),
  profileFiles: (profileId: string) => call<ProfileFiles>("profile_files", { profileId }),
  profileLogs: (profileId: string) => call<LogFile[]>("profile_logs", { profileId }),
  readLog: (profileId: string, folder: string, name: string) => call<string>("profile_log_read", { profileId, folder, name }),
  /** A redacted copy of a log saved where the player picks, for support; null when they cancel. Nothing is uploaded. */
  saveLog: (profileId: string, folder: string, name: string) => call<{ path: string; shortened: boolean } | null>("profile_log_save", { profileId, folder, name }),
  /** Settings → Appearance → App icon: the window and taskbar icon now, and (Windows) Flint's shortcuts; `theme` is the
   *  launcher's, for Match theme. Says the taskbar look it drew and whether the shortcuts kept their old icon. */
  appIconSet: (id: string, theme: string) => call<{ light: boolean; shortcutsFailed: boolean }>("app_icon_set", { id, theme }),
  /** Whether the taskbar is light (Windows' mode; elsewhere the window's), so the picker previews its look; a change sends
   *  `app-icon-taskbar` ({ light }). */
  appIconTaskbar: () => call<boolean>("app_icon_taskbar"),
  /** The icon `id` (Match theme as `theme`'s colour) exactly as the taskbar gets it now: whether the taskbar is light, its
   *  colour (`bar`, measured on screen), the size it draws the icon at (24 px times the scaling), and the .ico frame it uses as a
   *  PNG data URL. */
  appIconLook: (id: string, theme: string) => call<{ light: boolean; bar: string; size: number; png: string }>("app_icon_look", { id, theme }),

  /** Profile import (src-tauri/src/import). Scanning only reads; the import runs as a job ("import"), cancelled with cancelJob. */
  importLaunchers: () => call<ImportLauncher[]>("import_launchers"),
  importProfiles: (launcher: ImportLauncherId, folder?: string | null) => call<ImportListing>("import_profiles", { launcher, folder: folder ?? null }),
  importPickFolder: () => call<string | null>("import_pick_folder"),
  importPreview: (request: ImportRequest) => call<ImportPreview>("import_preview", { request }),
  importStart: (request: ImportRequest) => call<string>("import_start", { request }),
  importProgress: (job: string) => call<ImportProgress | null>("import_progress", { job }),

  jobs: () => call<Job[]>("jobs_list"),
  cancelJob: (id: string) => call<void>("job_cancel", { id }),
  dismissJob: (id: string) => call<void>("job_dismiss", { id }),
  /** The Downloads panel's Clear all: finished entries leave the list (installed files are never touched). */
  clearFinishedJobs: () => call<void>("jobs_clear_finished"),

  systemInfo: () => call<{ totalMemory: number | null; memory: MemoryLimits | null; cpus: number; os: string; arch: string }>("system_info"),
  validateJava: (path: string) => call<{ version: string; major: number | null; summary: string }>("java_validate", { path }),
  /** The extra Java arguments as the launcher will use them, or why it won't. */
  checkJavaArgs: (text: string) => call<string[]>("java_args_check", { text }),
  /** Settings → Java and memory: the extra arguments as a launch uses them, what they change and where they won't
   * start, or why they can't be saved. */
  reviewJavaArgs: (text: string) => call<{ args: string[]; notes: string[] }>("java_args_review", { text }),
  /** Settings → Java and memory: each version's Java, the runtimes Flint keeps, and the custom Java. */
  javaOverview: () => call<JavaOverview>("java_overview"),
  /** Settings → Troubleshooting → Copy troubleshooting details: versions, system, memory and Java, redacted. */
  diagnosticsText: () => call<string>("diagnostics_text"),
  /** Asks where to save the diagnostics file, then writes it there; null when cancelled. Nothing is uploaded. */
  exportDiagnostics: () => call<SavedDiagnostics | null>("diagnostics_export"),
  revealDiagnostics: (path: string) => call<void>("diagnostics_reveal", { path }),
  environmentInfo: () => call<EnvironmentInfo>("environment_info"),
  errorHistory: () => call<ErrorEntry[]>("error_history"),
  clearErrorHistory: () => call<void>("error_history_clear"),

  /** Flint AI: goals for a request (validated in Rust; parse again with `parseIntents`). Never installs anything. */
  aiSuggest: (requestId: string, target: ModTarget, prompt: string) => call<AiIntentsResponse>("ai_suggest", { requestId, ...target, prompt }),
  aiCancel: (requestId: string) => call<void>("ai_cancel", { requestId }),
  discordStatus: () => call<DiscordStatus>("discord_status"),
  /** Whether a gateway is configured and answers its health check. Never signs in. */
  aiStatus: () => call<{ configured: boolean; reachable: boolean }>("ai_status"),
  /** The player's remaining Flint AI searches. Signs in to the gateway: call only on a player's action. */
  aiQuota: () => call<AiQuota>("ai_quota"),

  /** Opens a link in the browser; a site opened for the first time is confirmed once (lib/externalLinks.ts). */
  openExternal: async (url: string) => {
    if (await confirmExternal(url)) await call<void>("open_external", { url });
  },
  revealFolder: (which: FolderKind, profileId?: string) => call<void>("reveal_folder", { which, profileId }),
  launchAtLoginGet: () => call<boolean>("launch_at_login_get"),
  launchAtLoginSet: (enabled: boolean) => call<boolean>("launch_at_login_set", { enabled }),
  /** Windows: whether an older Flint left an "Open at login" entry for all users (Settings → Troubleshooting). */
  loginItemMachineEntry: () => call<{ present: boolean }>("login_item_machine_entry"),
  /** Removes that entry: Windows asks the player for an administrator's permission first. */
  loginItemMachineEntryRemove: () => call<{ present: boolean }>("login_item_machine_entry_remove"),
  /** What Flint's folder holds (measured off the window's thread; reused for a few seconds unless `refresh`). */
  storageOverview: (refresh = false) => call<StorageOverview>("storage_overview", { refresh }),
  /** Exactly what a cleanup would remove, for its confirmation. */
  storagePlan: (kind: CleanupKind) => call<CleanupPlan>("storage_plan", { kind }),
  /** Runs a cleanup as `planId` showed it (refused if Flint's files changed since, or a game or install is running). */
  storageClean: (kind: CleanupKind, planId: string) => call<CleanupResult>("storage_clean", { kind, planId }),
  /** Server-list ping: connect and round-trip time in milliseconds (measurement only). */
  serverPing: (address: string) =>
    call<{ host: string; port: number; connectMs: number; pingMs: number; version: string | null; playersOnline: number | null; playersMax: number | null }>("server_ping", { address }),

  /**
   * The Flint Store (src-tauri/src/store; the Store's launcher API v1). Every call names the Minecraft account; the Store
   * session stays in Rust and the system credential store, never here.
   */
  storeInfo: () => call<StoreInfo>("store_info"),
  /** `interactive: false` never asks the system for the saved Store sign-in again after it refused. */
  // Every answer also goes to `storeFeed`, so the character previews' cape (lib/displayedCape.ts) follows the Store page.
  storeInventory: (uuid: string, interactive = false) => call<StoreView>("store_inventory", { uuid, interactive }).then(fed),
  storeSignIn: (uuid: string) => call<StoreView>("store_sign_in", { uuid }).then(fed),
  storeSignOut: (uuid: string) => call<void>("store_sign_out", { uuid }).then(() => storeFeed.publish({ kind: "signedOut", uuid })),
  storeChanges: (uuid: string, since: number | null) => call<StoreChanges>("store_changes", { uuid, since }),
  storeEquip: (uuid: string, slot: StoreSlot, cosmeticId: string | null) => call<StoreView>("store_equip", { uuid, slot, cosmeticId }).then(fed),
  /** The emote wheel (8 places, an emote id or null each): the Store decides, and the answer is shown like an equip. */
  storeSetEmotes: (uuid: string, slots: (string | null)[]) => call<StoreView>("store_set_emotes", { uuid, slots }).then(fed),
  /** A file of a 3D cosmetic this account owns, checked against the Store's SHA-256 and size: a data URL (texture, thumbnail) or JSON text. */
  storeModelFile: (uuid: string, cosmeticId: string, part: "geometry" | "texture" | "animation" | "thumbnail") => call<string>("store_model_file", { uuid, cosmeticId, part }),
  /** The profiles where a mod that shows its own capes is on (src-tauri/src/capemods.rs): they can hide a Flint cape there. */
  capeModConflicts: () => call<CapeConflict[]>("cape_mod_conflicts"),
  /** The texture of an item this account owns, checked against the Store's SHA-256 (a data URL); kept across runs per approved version (lib/artKept.ts). */
  storeAsset: (uuid: string, cosmeticId: string) => keptPicture(uuid, cosmeticId, () => call<string>("store_asset", { uuid, cosmeticId })),
  /** Strip `index` of an animated cape this account owns (PNG bytes), checked against the Store's SHA-256 and size. */
  storeCapeStrip: (uuid: string, cosmeticId: string, index: number, preview = false, warm = false) => call<ArrayBuffer>("store_cape_strip", { uuid, cosmeticId, index, preview, warm }),
  /** The Store's listed cosmetics for sale (its public catalog, checked in Rust): the wardrobe shows the ones not owned locked. */
  storeShop: () => call<StoreShopItem[]>("store_shop"),
  /** A listed item's picture (its texture, else its thumbnail), checked against the catalog's SHA-256 (a data URL). */
  storeShopAsset: (cosmeticId: string) => keptPicture("shop", cosmeticId, () => call<string>("store_shop_asset", { cosmeticId })),
  /** `warm`: only into Flint's disk cache (nothing comes back): the Store page fetching what a hover will play. */
  storeShopStrip: (cosmeticId: string, index: number, preview = false, warm = false) => call<ArrayBuffer>("store_shop_strip", { cosmeticId, index, preview, warm }),
  storeWallet: (uuid: string) => call<StoreWallet>("store_wallet", { uuid }),
  /** Every listed item and reward with the Store-page fields, marked owned for `uuid` (none: nothing owned), and the collections. */
  storeCatalog: (uuid?: string | null) =>
    call<StorefrontCatalog>("store_catalog", { uuid: uuid ?? null }).then((c) => ({ ...c, items: c.items.map((i) => withLiveSeason(i)) })),
  /** Store Home: the website's banners, featured ids and collections (until it has them: no banners, the newest 8 items). */
  storeHome: () => call<StorefrontHome>("store_home"),
  /** The Store's creators; `available: false` (never an error) when the Store has no creators route or can't be reached. */
  storeCreators: () => call<{ available: boolean; creators: StorefrontCreator[] }>("store_creators"),
  /** One creator's page (`uuid`: mark what it owns). Errors: "not_found", "offline", "unavailable", "bad request". */
  storeCreator: (handle: string, uuid?: string | null) => call<StorefrontCreatorPage>("store_creator", { handle, uuid: uuid ?? null }),
  /** A creator avatar/banner or Home banner by its picture id, as a data URL (checked, cached in Rust). */
  storeArt: (id: string) => call<string>("store_art", { id }),
  /** Buys with Store Merit at the price the player saw (the dialog's idempotency key, reused for its retries; none: a fresh one); the Store page hears the inventory after it. */
  storeBuy: (uuid: string, cosmeticId: string, expectedPrice: number | null, idempotencyKey?: string | null) =>
    call<StorefrontBuyResult>("store_buy", { uuid, cosmeticId, expectedPrice, idempotencyKey: idempotencyKey ?? null }),
  /** The Store page that gifts this item to `to` (a Minecraft UUID); none: the item's page. Open it with the opener. */
  storeGiftLink: (cosmeticId: string, to?: string | null) => call<string>("store_gift_link", { cosmeticId, to: to ?? null }),
  storeOrders: (uuid: string) => call<StoreOrder[]>("store_orders", { uuid }),
  /** The role badges this account owns and the one other players see (src-tauri/src/store/badges.rs; `known: false`: the Store sends none yet). */
  badgeList: (uuid: string) => call<Badges>("badge_list", { uuid }),
  /** Shows `tag` (one of the owned badges) to other players: the Store's answer. */
  badgeSet: (uuid: string, tag: string) => call<Badges>("badge_set", { uuid, tag }),
  /** Signs the browser showing `code` in to the Store as this account. Only after the player confirmed the code. */
  storeApproveLink: (uuid: string, code: string) => call<void>("store_approve_link", { uuid, code }),
  /** The player's answer to a running game's question (`game-link-confirm`); false when it was over already. */
  gameLinkAnswer: (id: number, allow: boolean) => call<boolean>("game_link_answer", { id, allow }),

  /**
   * Discord connected accounts and community rewards (src-tauri/src/store/community.rs). A Store without them answers
   * `state: "off"`; nothing about Discord is ever sent from the launcher.
   */
  storeConnections: (uuid: string) => call<ConnectionsView>("store_connections", { uuid }),
  /** Starts linking and opens Discord's own page in the system browser (checked in Rust first). */
  storeDiscordLinkStart: (uuid: string) => call<LinkStart>("store_discord_link_start", { uuid }),
  storeDiscordLinkReopen: (uuid: string, attemptId: string) => call<void>("store_discord_link_reopen", { uuid, attemptId }),
  storeDiscordLinkAttempt: (uuid: string, attemptId: string) => call<AttemptView>("store_discord_link_attempt", { uuid, attemptId }),
  storeDiscordUnlink: (uuid: string) => call<ConnectionsView>("store_discord_unlink", { uuid }),
  storeRewards: (uuid: string) => call<RewardsView>("store_rewards", { uuid }),
  /** "Check again": at most once a minute (Rust keeps the limit too). */
  storeRewardsRecheck: (uuid: string) => call<Recheck>("store_rewards_recheck", { uuid }),
  /** The public community catalog; Rust asks the Store at most once a minute. */
  storeCommunityCatalog: () => call<CommunityCatalog>("store_community_catalog"),
  /** A listed reward's texture (owned or not), checked against the catalog's SHA-256 (a data URL). */
  storeRewardAsset: (cosmeticId: string) => call<string>("store_reward_asset", { cosmeticId }),
  storeRewardStrip: (cosmeticId: string, index: number, preview = false, warm = false) => call<ArrayBuffer>("store_reward_strip", { cosmeticId, index, preview, warm }),
  /** A reward's Discord invite (join, finish joining, boost), opened in the system browser after Rust checked it. */
  storeOpenDiscordInvite: (url: string) => call<void>("store_open_discord_invite", { url }),
  /** Links the account to a creator with a one-time code; on success the creator's capes are owned (refetch the inventory). */
  storeCreatorLink: (uuid: string, code: string) => call<CreatorLink>("store_creator_link", { uuid, code }),
  storeSupportedCreator: () => call<SupportedCreator | null>("store_supported_creator"),
  storeSupportCreator: (code: string) => call<CreatorSupport>("store_support_creator", { code }),
  storeForgetSupportedCreator: () => call<void>("store_forget_supported_creator"),

  /**
   * Friends (src-tauri/src/social.rs), for Flint's active account. The backend keeps the state in sync in the background
   * and sends it as "social:update" and "social:event"; errors are short codes (lib/social.ts `errorKey`).
   */
  socialSnapshot: () => call<SocialSnapshot>("social_snapshot"),
  /** The chat open on the Friends page (synced more often while one is), or null. */
  socialFocus: (chat: string | null) => call<void>("social_focus", { chat }),
  /** The player is typing to a friend: they see "typing…" (sent only while live, at most every 3 s). */
  socialTyping: (to: string) => call<void>("social_typing", { to }),
  /** Signs in now if needed and syncs; `force` (Retry) also cuts a wait short. */
  socialRefresh: (force = false) => call<void>("social_refresh", { force }),
  /** `lastSeen` and `gifts` only to a server that sent them back with `me` (one without them refuses the whole change). */
  socialSettings: (settings: { status?: MyStatus; allowRequests?: boolean; lastSeen?: Me["lastSeen"]; gifts?: Me["gifts"] }) => call<Me>("social_settings", settings),
  socialSearch: (query: string) => call<SearchPlayer[]>("social_search", { query }),
  /** "sent", or "accepted" when they had already asked. */
  socialRequest: (name: string) => call<"sent" | "accepted">("social_request", { name }),
  socialRespond: (requestId: number | string, accept: boolean) => call<void>("social_respond", { requestId, accept }),
  socialCancel: (requestId: number | string) => call<void>("social_cancel", { requestId }),
  socialRemove: (uuid: string) => call<void>("social_remove", { uuid }),
  socialPin: (uuid: string, pinned: boolean) => call<void>("social_pin", { uuid, pinned }),
  socialSend: (to: string, body: string, sensitive: boolean, clientId?: string) => call<ChatMessage>("social_send", { to, body, sensitive, clientId }),
  /** Older messages (before `before`), oldest first; without `before`, the latest page. */
  socialHistory: (withUuid: string, before?: number | null, limit?: number) => call<ChatMessage[]>("social_history", { with: withUuid, before: before ?? null, limit: limit ?? null }),
  socialRead: (withUuid: string, upTo: number) => call<void>("social_read", { with: withUuid, upTo }),
  /**
   * Chat files (src-tauri/src/social/attachments.rs; lib/attachments.ts). Files picked or dropped, checked by their
   * content: each with its kind and type, or an error code.
   */
  socialAttachCheck: (paths: string[]) => call<CheckedFile[]>("social_attach_check", { paths }),
  /** The system's open dialog for one file, checked; null when cancelled. */
  socialAttachPick: () => call<CheckedFile | null>("social_attach_pick"),
  /** Uploads the file (progress as "social:upload") and sends it with `body` (may be empty); the message as kept. */
  socialAttachSend: (to: string, path: string, body: string, clientId: string, sensitive = false) => call<ChatMessage>("social_attach_send", { to, path, body, clientId, sensitive }),
  /** False while the Store has no attachment routes yet (a send found out in the last 10 minutes): no attach button. */
  socialAttachAvailable: () => call<boolean>("social_attach_available"),
  /** Stops an upload; its send fails with "cancelled". False when there was none. */
  socialAttachCancel: (clientId: string) => call<boolean>("social_attach_cancel", { clientId }),
  /** A message's file as raw bytes (a picture in the chat, a text preview), downloaded first if needed. */
  socialAttachmentBytes: (id: string) => call<ArrayBuffer>("social_attachment_bytes", { id }),
  /** Saves a message's file where the player chooses (the save dialog); the path, or null when cancelled. */
  socialAttachmentSave: (id: string) => call<string | null>("social_attachment_save", { id }),
  /**
   * Group chats and invite rewards (src-tauri/src/social/groups.rs; lib/groups.ts). Each answers what changed; the
   * snapshot follows as "social:update". Nothing here is offered while the server has them off.
   */
  socialGroupsRefresh: () => call<boolean>("social_groups_refresh"),
  socialGroupCreate: (name: string, members: string[], icon: string | null) => call<Group>("social_group_create", { name, members, icon }),
  socialGroupUpdate: (group: string, change: { name?: string; icon?: string }) => call<Group>("social_group_update", { group, name: change.name ?? null, icon: change.icon ?? null }),
  socialGroupAdd: (group: string, members: string[]) => call<Group>("social_group_add", { group, members }),
  socialGroupRemove: (group: string, member: string) => call<Group>("social_group_remove", { group, member }),
  socialGroupRole: (group: string, member: string, role: "owner" | "admin" | "member") => call<Group>("social_group_role", { group, member, role }),
  socialGroupLeave: (group: string) => call<void>("social_group_leave", { group }),
  socialGroupMute: (group: string, muted: boolean) => call<Group>("social_group_mute", { group, muted }),
  socialGroupHistory: (group: string, before?: number | null, limit?: number) => call<GroupMessage[]>("social_group_history", { group, before: before ?? null, limit: limit ?? null }),
  socialGroupSend: (group: string, body: string, sensitive: boolean, clientId?: string) => call<GroupMessage>("social_group_send", { group, body, sensitive, clientId }),
  socialGroupAttachSend: (group: string, path: string, body: string, clientId: string, sensitive = false) => call<GroupMessage>("social_group_attach_send", { group, path, body, clientId, sensitive }),
  socialGroupRead: (group: string, upTo: number) => call<void>("social_group_read", { group, upTo }),
  socialGroupMessageDelete: (id: number) => call<void>("social_group_message_delete", { id }),
  socialInvites: () => call<InviteView>("social_invites"),
  socialInviteClaim: (code: string) => call<{ counts: boolean; reason: string | null; inviter: string | null }>("social_invite_claim", { code }),
  socialInviteRedeem: (tier: number) => call<{ tier: number; merit: number; cosmetic: string | null }>("social_invite_redeem", { tier }),
};
