import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { api, subscribe } from "./api";
import { isLanguageSetting, type LanguageSetting } from "./i18n";
import { sound } from "./sound";
import { DOWNLOAD_LIMITS, limitSetting } from "./storage";
import { appIconFrom, DEFAULT_APP_ICON, MATCH_THEME, splitAppIcon, type AppIconId } from "../ui/appIcons";
import { DEFAULT_LOOK, fontFace, normalizeLook, type Look } from "./look";

/** Library: the results-per-page choices. */
export const LIBRARY_PER_PAGE = [10, 20, 50, 100] as const;
export type LibraryPerPage = (typeof LIBRARY_PER_PAGE)[number];

export type ThemeId = "ember" | "icecream" | "moss" | "bloodstone" | "raspberry" | "dusk" | "aurora";
export type FontId = "default" | "minecraft" | "grotesk";
export type EffectsLevel = "full" | "balanced" | "minimal";
export type GameStartBehavior = "minimize" | "keep" | "tray";
/**
 * The themes, in the pickers' order (their colours: styles/tokens.css, made from lib/themePalette.ts). The ids ember, moss,
 * bloodstone, dusk and aurora are older names kept so saved settings still work.
 */
export const THEMES: { id: ThemeId; name: string; note: string }[] = [
  { id: "ember", name: "Orange", note: "Slate black, white and orange" },
  { id: "icecream", name: "Ice Cream", note: "Strawberry and vanilla" },
  { id: "moss", name: "Mint", note: "Cool mint on charcoal" },
  { id: "bloodstone", name: "Cherry", note: "Deep crimson" },
  { id: "raspberry", name: "Raspberry", note: "Raspberry pink on charcoal" },
  { id: "dusk", name: "Passion Fruit", note: "Plum violet" },
  { id: "aurora", name: "Blueberry", note: "Blueberry on deep indigo" },
];

/** Older saved themes map to a current one: Obsidian was remade as Ice Cream, and the older names that read as Obsidian
 *  (Mono, Slate, Frost) follow it, so nobody's choice breaks. Kept equal to ui_theme in src-tauri/src/perfcore.rs and the
 *  game's MenuTheme.Look.forLauncher. */
const THEME_ALIASES: Record<string, ThemeId> = { obsidian: "icecream", mono: "icecream", slate: "icecream", frost: "icecream" };

export const FONTS: { id: FontId; name: string; note: string; display: string; body: string }[] = [
  { id: "default", name: "Flint Default", note: "Clean, modern text across Flint", display: "Poppins", body: "Poppins" },
  { id: "minecraft", name: "Minecraft", note: "Minecraft's pixel text across Flint", display: "Monocraft", body: "Monocraft" },
  { id: "grotesk", name: "Space Grotesk", note: "Sharp, technical text across Flint", display: "Space Grotesk", body: "Space Grotesk" },
];

export const EFFECTS: { id: EffectsLevel; name: string; note: string }[] = [
  { id: "full", name: "Full", note: "Glass panels, parallax and a 60 fps character" },
  { id: "balanced", name: "Balanced", note: "Solid panels and a 30 fps character" },
  { id: "minimal", name: "Minimal", note: "No blur or motion; best for older computers" },
];

/**
 * Settings → General → Window size: the common 16:9 sizes (pixels of the game's picture, as Minecraft counts them).
 * Kept equal to gamewindow.rs `window_size`, which keeps a size larger than the monitor on it.
 */
export const GAME_WINDOW_SIZES = ["auto", "1280x720", "1366x768", "1600x900", "1920x1080", "2560x1440", "3840x2160"];

/** Settings → Java and memory → Memory cleaner (Minecraft 1.21.x): Generational ZGC or the official launcher's G1. */
export type MemoryCleaner = "smooth" | "official";
/** Kept equal to DEFAULT_MEMORY_CLEANER in src-tauri/src/perfcore.rs (a settings file without the key gets that one). */
export const DEFAULT_MEMORY_CLEANER: MemoryCleaner = "official";
/**
 * The smallest memory (MB) Smooth runs with, the size it was measured at; with less, a launch uses Official whatever is
 * chosen. Kept equal to SMOOTH_MIN_HEAP_MB in src-tauri/src/perfcore.rs.
 */
export const SMOOTH_MIN_HEAP_MB = 4096;

export type Settings = {
  theme: ThemeId;
  font: FontId;
  sounds: boolean;
  volume: number;
  animations: boolean;
  parallax: boolean;
  effects: EffectsLevel;
  /** Settings → Appearance → Seasonal effects: the winter video and snow (and the game's snow) while a season runs. */
  seasonalEffects: boolean;
  /** 0 keeps wallpapers at full brightness, 1 is the darkest allowed treatment. */
  wallpaperDim: number;
  launchAtLogin: boolean;
  memoryMb: number;
  javaPath: string;
  /** What Flint does once the game window shows: minimize (default), stay open, or hide to the tray. */
  gameStartBehavior: GameStartBehavior;
  /** Open the game maximized (windowed, not exclusive fullscreen) unless Minecraft's own fullscreen is on. */
  gameMaximized: boolean;
  /**
   * The size Minecraft's window opens at, in pixels ("1920x1080"), or "auto": as it was when the game last closed
   * (maximized the first time, as gameMaximized asks). Minecraft's own fullscreen still wins.
   */
  gameWindowSize: string;
  /** Settings → Java and memory: extra Java arguments for every launch (checked by the launcher before saving). */
  jvmArgs: string;
  /**
   * Settings → Java and memory → Memory cleaner, for Minecraft 1.21.x only (Java 21): "smooth" runs Java's Generational ZGC (the
   * collector Mojang's own settings use for 26.x), "official" G1 as the Minecraft Launcher does. Read at each launch
   * (src-tauri/src/perfcore.rs MemoryCleaner); nothing in the game changes.
   */
  memoryCleaner: MemoryCleaner;
  /**
   * The player picked the memory cleaner themselves (1.0.7). Without it the launch takes the default: Smooth where the computer
   * has the memory for it (12 GB, the heap plus 2 GB free), otherwise Official (perfcore::cleaner_for_launch), and the
   * setting shows Smooth.
   */
  memoryCleanerChosen?: boolean;
  /** New Fabric profiles start with Flint's performance mods. */
  performanceMods: boolean;
  /** Flint Performance Core picks Java settings per Minecraft version and runs the in-game runtime's optimization modules; off uses Flint 0.4.0's Java flags and turns those modules off. */
  automaticOptimization: boolean;
  /**
   * Settings → Minecraft → "Use the high-performance graphics card" (src-tauri/src/gpupref.rs). Unset means the platform's
   * default: on for Windows (Flint sets Windows' per-app graphics preference for the game's Java), off for Linux (PRIME
   * offload on PCs with two GPUs).
   */
  fastGpu?: boolean;
  /** Flint Assist: Flint's AI features (Flint AI in the Library and profiles, AI mod suggestions). */
  flintAssist: boolean;
  /** Install Flint's in-game main menu into supported profiles (Fabric on Minecraft 26.3). */
  inGameMenu: boolean;
  /** Show "Playing Flint Client" on Discord while a game launched through Flint runs. */
  discordPresence: boolean;
  /** Include the Minecraft version and loader in that activity. */
  discordDetails: boolean;
  /** Auto Sync keeps compatible game settings, packs, shaders and mod settings consistent across profiles. */
  autoSync: boolean;
  /** How the Profiles page shows profiles: the card deck or a grid of every profile. */
  profilesView: "deck" | "grid";
  /** The sidebar's profile list under Profiles is open (kept as left, across restarts). */
  sidebarProfilesOpen: boolean;
  /** Library: results per page (CurseForge shows up to 50, so 100 is 50 there). */
  libraryPerPage: LibraryPerPage;
  /** Settings → General: an Import button above Settings in the sidebar, for profiles from other launchers. */
  importInSidebar: boolean;
  /** The Friends button in the sidebar (Settings → General); off by default. */
  friendsInSidebar: boolean;
  /** Settings → Language: the interface language, or "system" to follow the computer (lib/i18n.ts). */
  language: LanguageSetting;
  /** Settings → Storage: game files an install downloads at a time (1–32; Modrinth's at most 8). Read by each install. */
  maxDownloads: number;
  /** Settings → Storage: installs, updates, imports and exports that run at once (1–4). Read when Flint starts. */
  maxInstalls: number;
  /** Friends: a note when a friend comes online. */
  friendsNotifyOnline: boolean;
  /** Friends: a note for a message while its chat isn't open (the same switch as in game). */
  friendsNotifyMessages: boolean;
  /** Friends: a note when someone asks to be friends or accepts the player's request. */
  friendsNotifyRequests: boolean;
  /** Friends: the soft sounds for messages, requests and friends coming online (and sending). */
  friendsSounds: boolean;
  /** Settings → Appearance → App icon: the window, taskbar and (Windows) shortcut icon (src-tauri/src/appicon.rs). */
  appIcon: AppIconId;
  /**
   * Settings → Appearance → Flint look (1.9.1): New UI or Old UI for each part. Saved only by that row's Save changes, and
   * used from the next start: the game reads it at each launch (perfcore::ui_look), the app's font at its own start.
   */
  look: Look;
  fontVersion: 2;
  /** The player picked a font themselves (1.0.5): only then does the game follow it; before, Flint's in-game menus keep Minecraft's font. */
  fontChosen?: boolean;
};

export const DEFAULT_SETTINGS: Settings = {
  theme: "ember",
  font: "default",
  sounds: true,
  volume: 0.5,
  animations: true,
  parallax: false,
  effects: "full",
  seasonalEffects: true,
  wallpaperDim: 0.3,
  launchAtLogin: false,
  memoryMb: 4096,
  javaPath: "",
  gameStartBehavior: "minimize",
  gameMaximized: true,
  gameWindowSize: "auto",
  jvmArgs: "",
  memoryCleaner: DEFAULT_MEMORY_CLEANER,
  performanceMods: true,
  automaticOptimization: true,
  flintAssist: true,
  inGameMenu: true,
  discordPresence: true,
  discordDetails: true,
  autoSync: true,
  profilesView: "deck",
  sidebarProfilesOpen: false,
  libraryPerPage: 20,
  importInSidebar: false,
  friendsInSidebar: false,
  language: "system",
  maxDownloads: DOWNLOAD_LIMITS.maxDownloads.default,
  maxInstalls: DOWNLOAD_LIMITS.maxInstalls.default,
  friendsNotifyOnline: true,
  friendsNotifyMessages: true,
  friendsNotifyRequests: true,
  friendsSounds: true,
  appIcon: DEFAULT_APP_ICON,
  look: DEFAULT_LOOK,
  fontVersion: 2,
};

/**
 * The look Flint started with (set once, from the settings read at start): a saved change waits for the restart, so the app
 * keeps drawing in this one, and Settings shows "Restart to apply" while the saved look differs from it.
 */
let startLook: Look | null = null;
export const lookAtStart = (): Look => startLook ?? DEFAULT_LOOK;

type Ctx = {
  settings: Settings;
  update: (patch: Partial<Settings>) => void;
  motionOk: boolean;
  /** True unless effects are Minimal: 3D character, crossfades and glass are allowed. */
  effectsOk: boolean;
  effects: EffectsLevel;
};

const SettingsContext = createContext<Ctx | null>(null);

const prefersReduced = () => window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ?? false;

export function applyAppearance(s: Settings, systemReduced: boolean) {
  // The first call (main.tsx, before the first paint) fixes the starting look, so the font never flips after start-up.
  startLook ??= normalizeLook(s.look);
  const root = document.documentElement;
  const motion = !s.animations || s.effects === "minimal" || systemReduced ? "reduced" : "full";
  const apply = () => {
    root.dataset.theme = s.theme;
    // The Font setting in the face the starting look gives it (Old UI: Sora in Space Grotesk's place).
    root.dataset.font = fontFace(s.font, lookAtStart());
    root.dataset.motion = motion;
    root.dataset.effects = s.effects;
  };
  // A new theme cross-fades over the whole window instead of every colour snapping at once (where the web view can, and only
  // with animations on). The first call at start-up has nothing to fade from.
  const recolour = root.dataset.theme !== undefined && root.dataset.theme !== s.theme;
  const doc = document as Document & { startViewTransition?: (update: () => void) => unknown };
  if (recolour && motion === "full" && root.dataset.motion === "full" && typeof doc.startViewTransition === "function") doc.startViewTransition(apply);
  else apply();
  root.style.setProperty("--wallpaper-dim", String(s.wallpaperDim));
  sound.configure(s.sounds, s.volume);
}

export function SettingsProvider({ initial, children }: { initial: Settings; children: ReactNode }) {
  startLook ??= normalizeLook(initial.look);
  const [settings, setSettings] = useState(initial);
  const [systemReduced, setSystemReduced] = useState(prefersReduced);
  const saveTimer = useRef<number | undefined>(undefined);

  useEffect(() => {
    const query = window.matchMedia("(prefers-reduced-motion: reduce)");
    const onChange = () => setSystemReduced(query.matches);
    query.addEventListener("change", onChange);
    return () => query.removeEventListener("change", onChange);
  }, []);

  useEffect(() => applyAppearance(settings, systemReduced), [settings, systemReduced]);

  // App icon on Match theme: a new theme redraws the window and taskbar icon in its colour (src-tauri/src/appicon.rs). Once the
  // theme has stayed 400 ms: clicking through themes would otherwise rewrite Flint's shortcuts and refresh the desktop's icons
  // for every one.
  const iconTheme = useRef(initial.theme);
  useEffect(() => {
    if (settings.theme === iconTheme.current) return;
    if (splitAppIcon(settings.appIcon).colour !== MATCH_THEME) {
      iconTheme.current = settings.theme;
      return;
    }
    const timer = window.setTimeout(() => {
      iconTheme.current = settings.theme;
      void api.appIconSet(settings.appIcon, settings.theme).catch(() => {});
    }, 400);
    return () => window.clearTimeout(timer);
  }, [settings.theme, settings.appIcon]);

  const update = useCallback((patch: Partial<Settings>) => {
    setSettings((prev) => {
      const next = { ...prev, ...patch };
      window.clearTimeout(saveTimer.current);
      saveTimer.current = window.setTimeout(() => void api.settingsSet(next).catch(() => {}), 250);
      return next;
    });
  }, []);

  // A theme the player picked in the game (its Right Shift menu's Theme page): the app takes it too, one theme everywhere.
  useEffect(
    () =>
      subscribe<{ theme?: string }>("theme-changed", (e) => {
        const theme = THEMES.find((t) => t.id === e?.theme)?.id;
        if (theme) update({ theme });
      }),
    [update],
  );

  // A font the player picked in the game (its Theme page's Font option): the app takes it too, one font everywhere. Marked
  // as an explicit pick, exactly as choosing it in the app's own Font picker does.
  useEffect(
    () =>
      subscribe<{ font?: string }>("font-changed", (e) => {
        const font = FONTS.find((f) => f.id === e?.font)?.id;
        if (font) update({ font, fontChosen: true });
      }),
    [update],
  );

  const value = useMemo(
    () => ({
      settings,
      update,
      motionOk: settings.animations && settings.effects !== "minimal" && !systemReduced,
      effectsOk: settings.effects !== "minimal",
      effects: settings.effects,
    }),
    [settings, update, systemReduced],
  );
  return <SettingsContext.Provider value={value}>{children}</SettingsContext.Provider>;
}

export function useSettings() {
  const ctx = useContext(SettingsContext);
  if (!ctx) throw new Error("SettingsProvider missing");
  return ctx;
}

export function normalizeSettings(raw: Record<string, unknown>): Settings {
  const s = { ...DEFAULT_SETTINGS, ...raw } as Settings;
  s.theme = THEME_ALIASES[s.theme] ?? s.theme;
  if (!THEMES.some((t) => t.id === s.theme)) s.theme = "ember";
  // The Accent colour setting (1.0.5 to 1.0.8) was retired in 1.0.9: each theme's own accent is used; a saved one is dropped.
  delete (s as Record<string, unknown>).accent;
  if (!EFFECTS.some((e) => e.id === s.effects)) s.effects = raw.reducedEffects === true ? "minimal" : "full";
  delete (s as Record<string, unknown>).reducedEffects;
  s.wallpaperDim = Math.min(1, Math.max(0, Number.isFinite(Number(s.wallpaperDim)) ? Number(s.wallpaperDim) : DEFAULT_SETTINGS.wallpaperDim));
  if (raw.fontVersion !== 2) {
    s.font = (raw.font as string) === "pixel" ? "minecraft" : "default";
  }
  // Editorial (modern), Technical, Gothic (1.0.8) and Sora (1.0.8, replaced by Space Grotesk in 1.0.9) were retired; they fall
  // back to Flint Default.
  if (!FONTS.some((f) => f.id === s.font)) s.font = "default";
  s.fontVersion = 2;
  s.volume = Math.min(1, Math.max(0, Number(s.volume) || 0));
  s.memoryMb = Math.min(32768, Math.max(1024, Number(s.memoryMb) || 4096));
  s.performanceMods = s.performanceMods !== false;
  s.automaticOptimization = s.automaticOptimization !== false;
  s.autoSync = s.autoSync !== false;
  if (!["minimize", "keep", "tray"].includes(s.gameStartBehavior)) s.gameStartBehavior = "minimize";
  s.gameMaximized = s.gameMaximized !== false;
  if (!GAME_WINDOW_SIZES.includes(s.gameWindowSize)) s.gameWindowSize = "auto";
  s.sidebarProfilesOpen = s.sidebarProfilesOpen === true;
  if (!LIBRARY_PER_PAGE.includes(s.libraryPerPage)) s.libraryPerPage = 20;
  s.importInSidebar = s.importInSidebar === true;
  s.friendsInSidebar = s.friendsInSidebar === true;
  if (!isLanguageSetting(s.language)) s.language = "system";
  s.jvmArgs = typeof s.jvmArgs === "string" ? s.jvmArgs : "";
  // The file stores the cleaner even when the player never touched it: only a picked one counts as theirs.
  s.memoryCleanerChosen = s.memoryCleanerChosen === true;
  if (!s.memoryCleanerChosen) s.memoryCleaner = DEFAULT_MEMORY_CLEANER;
  else if (s.memoryCleaner !== "smooth" && s.memoryCleaner !== "official") s.memoryCleaner = DEFAULT_MEMORY_CLEANER;
  // Retired: the on/off minimize switch (now gameStartBehavior) and the AI gateway address.
  delete (s as Record<string, unknown>).minimizeOnLaunch;
  delete (s as Record<string, unknown>).aiGatewayUrl;
  // Retired in 1.0.9: the assistant's reasoning effort, which nothing read.
  delete (s as Record<string, unknown>).aiEffort;
  s.appIcon = appIconFrom(s.appIcon);
  s.look = normalizeLook(raw.look);
  s.profilesView = s.profilesView === "grid" ? "grid" : "deck";
  s.maxDownloads = limitSetting(raw.maxDownloads, DOWNLOAD_LIMITS.maxDownloads);
  s.maxInstalls = limitSetting(raw.maxInstalls, DOWNLOAD_LIMITS.maxInstalls);
  s.friendsNotifyOnline = s.friendsNotifyOnline !== false;
  s.friendsNotifyMessages = s.friendsNotifyMessages !== false;
  s.friendsNotifyRequests = s.friendsNotifyRequests !== false;
  s.friendsSounds = s.friendsSounds !== false;
  return s;
}
