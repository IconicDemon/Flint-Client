import { useEffect, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { api, errorText, isOffline, OFFLINE_NAME, releaseLabel, subscribe, type Account, type DiscordStatus } from "../../lib/api";
import { dashedUuid } from "../../lib/format";
import { DEFAULT_SETTINGS, EFFECTS, GAME_WINDOW_SIZES, useSettings } from "../../lib/settings";
import { sound } from "../../lib/sound";
import { useStore } from "../../lib/store";
import { Badge, Button, IconButton, Segmented, Slider, Switch, TextField } from "../../ui/controls";
import { Icon, type IconName } from "../../ui/Icon";
import { searchable, translator, useT, type MessageKey } from "../../lib/i18n";
import { useJavaRows } from "./SettingsJava";
import { requestConnectionsFocus, useConnectedAccountsRows, useCreatorLinkRows } from "./ConnectedAccounts";
import { LanguagePicker } from "./LanguageSettings";
import { useSyncRows } from "./SettingsSync";
import { AccentPicker, EFFECT_TEXT, FontPicker, ThemePicker } from "../../ui/AppearancePickers";
import { Dropdown, Modal, useToast } from "../../ui/overlays";
import { Avatar } from "../onboarding/steps";
import { PERFORMANCE_SET } from "../onboarding/plan";
import { checkForUpdates, useUpdates } from "../../lib/updater";
import { relaunch } from "@tauri-apps/plugin-process";
import { DOWNLOAD_LIMITS } from "../../lib/storage";
import { CleanupButton, StorageOverviewCard } from "./StorageSettings";
import { BackupsList, CopyDetailsButton, EnvironmentCard, ErrorHistory, ExportDiagnosticsButton, FolderButtons, MachineStartupButton, useHasBackups, useMachineStartupEntry } from "./TroubleshootingSettings";

export type SectionId = "general" | "appearance" | "language" | "accounts" | "minecraft" | "java" | "sync" | "audio" | "storage" | "troubleshooting" | "advanced";

const SECTIONS: { id: SectionId; label: MessageKey; icon: IconName }[] = [
  { id: "general", label: "settings.sections.general", icon: "sliders" },
  { id: "appearance", label: "settings.sections.appearance", icon: "palette" },
  { id: "language", label: "settings.sections.language", icon: "globe" },
  { id: "accounts", label: "settings.sections.accounts", icon: "users" },
  { id: "minecraft", label: "settings.sections.minecraft", icon: "cube" },
  { id: "java", label: "settings.sections.java", icon: "cup" },
  { id: "sync", label: "settings.sections.sync", icon: "sync" },
  { id: "audio", label: "settings.sections.audio", icon: "volume" },
  { id: "storage", label: "settings.sections.storage", icon: "drive" },
  { id: "troubleshooting", label: "settings.sections.troubleshooting", icon: "wrench" },
  { id: "advanced", label: "settings.sections.advanced", icon: "lock" },
];

/** "Installs at once" as Flint started with it: a change applies from the next start. */
let installsAtStart: number | null = null;
/** The winter event as Flint started: switching it shows "Restart Flint" (the game and Home pick it up on a fresh start). */
let seasonAtStart: boolean | null = null;

/**
 * One setting. `keywords` is a message of extra search words; search matches them in the interface
 * language and in English, so "ram" or "fps" still finds its row in any language.
 */
export type RowDef = { section: SectionId; title: string; desc?: string; keywords?: MessageKey | MessageKey[]; render: () => ReactNode; block?: boolean; status?: ReactNode; group?: MessageKey };

/** A section's rows cut where `group` changes: each run is its own card, under a small heading when it has one. */
function runsOf(rows: RowDef[]): { group?: MessageKey; rows: RowDef[] }[] {
  const runs: { group?: MessageKey; rows: RowDef[] }[] = [];
  for (const r of rows) {
    const last = runs[runs.length - 1];
    if (last && last.group === r.group) last.rows.push(r);
    else runs.push({ group: r.group, rows: [r] });
  }
  return runs;
}

const english = translator("en", {});

/** A section, or a target inside one: "connections" is Accounts → Connected accounts. */
const sectionOf = (target: string | undefined): SectionId | null =>
  target === "connections" ? "accounts" : SECTIONS.some((s) => s.id === target) ? (target as SectionId) : null;

export default function SettingsPage({ initialSection }: { initialSection?: string }) {
  const [section, setSection] = useState<SectionId>(() => sectionOf(initialSection) ?? "general");
  const [query, setQuery] = useState("");
  const rows = useRows();
  const t = useT();

  useEffect(() => {
    const target = sectionOf(initialSection);
    if (target) setSection(target);
    if (initialSection === "connections") requestConnectionsFocus();
  }, [initialSection]);

  const q = searchable(query.trim());
  const searchText = (r: RowDef) => {
    const words = r.keywords ? [r.keywords].flat() : [];
    return searchable([r.title, r.desc, ...words.map((k) => t(k)), ...words.map((k) => english(k)), r.section].join(" "));
  };
  const visible = q ? rows.filter((r) => searchText(r).includes(q)) : rows.filter((r) => r.section === section);
  const groups = SECTIONS.filter((s) => visible.some((r) => r.section === s.id));

  // The menu's highlight slides to the section picked (it appears in place the first time). None while searching.
  const navRef = useRef<HTMLElement>(null);
  const [thumb, setThumb] = useState<{ y: number; h: number; ready: boolean } | null>(null);
  const searching = q !== "";
  useLayoutEffect(() => {
    const nav = navRef.current;
    if (!nav) return;
    const place = () => {
      const active = searching ? null : nav.querySelector<HTMLElement>(".settings-nav.is-active");
      setThumb((prev) => {
        if (!active) return null;
        const next = { y: active.offsetTop, h: active.offsetHeight, ready: prev !== null };
        return prev && prev.y === next.y && prev.h === next.h && prev.ready === next.ready ? prev : next;
      });
    };
    place();
    const resized = new ResizeObserver(place);
    resized.observe(nav);
    return () => resized.disconnect();
  }, [section, searching, t]);

  return (
    <div className="page-body settings">
      <aside className="settings-side">
        <h1>{t("settings.page.title")}</h1>
        <TextField icon="search" placeholder={t("settings.page.search")} value={query} onChange={(e) => setQuery(e.target.value)} aria-label={t("settings.page.search")} />
        <nav ref={navRef} className={thumb ? "has-thumb" : undefined} aria-label={t("settings.page.sections")}>
          {thumb && <span className={`settings-nav-thumb ${thumb.ready ? "is-ready" : ""}`} style={{ height: thumb.h, transform: `translateY(${thumb.y}px)` }} aria-hidden />}
          {SECTIONS.map((s) => (
            <button
              key={s.id}
              type="button"
              className={`settings-nav ${!q && section === s.id ? "is-active" : ""}`}
              aria-current={!q && section === s.id ? "page" : undefined}
              onClick={() => {
                setQuery("");
                setSection(s.id);
              }}
            >
              <Icon name={s.icon} size={16} />
              {t(s.label)}
            </button>
          ))}
        </nav>
      </aside>
      <div className="settings-main scroll">
        {groups.length === 0 && <p className="muted settings-none">{t("settings.page.noMatch", { query })}</p>}
        {groups.map((g) => (
          <section key={g.id} className="settings-group">
            <h2>{t(g.label)}</h2>
            {runsOf(visible.filter((r) => r.section === g.id)).map((run) => (
              <div key={run.rows[0].title} className="settings-run">
                {run.group && <h3 className="settings-subhead">{t(run.group)}</h3>}
                <div className="settings-rows">
                  {run.rows.map((r) => (
                    <div key={r.title} className={`settings-row ${r.block ? "is-block" : ""}`}>
                      <div className="settings-row-text">
                        <strong>{r.title}</strong>
                        {r.desc && <span className="muted">{r.desc}</span>}
                        {r.status}
                      </div>
                      <div className="settings-row-control">{r.render()}</div>
                    </div>
                  ))}
                </div>
              </div>
            ))}
          </section>
        ))}
      </div>
    </div>
  );
}

/** A quiet sentence after the Rich Presence description; it only changes when Flint's connection does. */
const DISCORD_NOTE: Record<DiscordStatus, MessageKey | null> = {
  off: null,
  idle: "settings.general.discord.noteIdle",
  connected: "settings.general.discord.noteConnected",
  unavailable: "settings.general.discord.noteUnavailable",
};

function useRows(): RowDef[] {
  const t = useT();
  const { settings, update } = useSettings();
  const store = useStore();
  const toast = useToast();
  const [loginItem, setLoginItem] = useState<boolean | null>(null);
  const hasBackups = useHasBackups();
  const [machineStartup, setMachineStartup] = useMachineStartupEntry();
  installsAtStart ??= settings.maxInstalls;
  seasonAtStart ??= settings.seasonalEffects !== false;
  const [discord, setDiscord] = useState<DiscordStatus>("idle");
  const syncRows = useSyncRows();
  const javaRows = useJavaRows();
  const connectionRows = useConnectedAccountsRows();
  const creatorLinkRows = useCreatorLinkRows();

  // The backend reports changes as they happen; nothing here polls.
  useEffect(() => {
    void api.discordStatus().then(setDiscord).catch(() => {});
    return subscribe<DiscordStatus>("discord-status", setDiscord);
  }, []);

  useEffect(() => {
    void api.launchAtLoginGet().then(setLoginItem).catch(() => setLoginItem(null));
  }, []);

  const discordNote = DISCORD_NOTE[settings.discordPresence ? discord : "off"];
  const rows = useMemo<RowDef[]>(
    () => [
      {
        section: "general",
        title: t("settings.general.winter.title"),
        desc: t("settings.general.winter.desc"),
        keywords: "settings.appearance.seasonal.keywords",
        render: () => <Switch label={t("settings.general.winter.title")} checked={settings.seasonalEffects !== false} onChange={(v) => update({ seasonalEffects: v })} />,
        status: (settings.seasonalEffects !== false) !== seasonAtStart && (
          <span className="faint settings-hint">
            {t("settings.general.winter.restart")}{" "}
            <Button size="sm" onClick={() => void relaunch()}>
              {t("settings.general.winter.restartNow")}
            </Button>
          </span>
        ),
      },
      {
        section: "general",
        title: t("settings.general.openAtLogin.title"),
        desc: t("settings.general.openAtLogin.desc"),
        keywords: "settings.general.openAtLogin.keywords",
        render: () => (
          <Switch
            label={t("settings.general.openAtLogin.title")}
            checked={loginItem ?? settings.launchAtLogin}
            onChange={async (v) => {
              try {
                const actual = await api.launchAtLoginSet(v);
                setLoginItem(actual);
                update({ launchAtLogin: actual });
              } catch (e) {
                toast({ tone: "danger", title: t("settings.general.openAtLogin.failed"), body: errorText(e) });
              }
            }}
          />
        ),
      },
      {
        section: "general",
        title: t("settings.general.flintAssist.title"),
        desc: t("settings.general.flintAssist.desc"),
        keywords: "settings.general.flintAssist.keywords",
        render: () => <Switch label={t("settings.general.flintAssist.title")} checked={settings.flintAssist} onChange={(v) => update({ flintAssist: v })} />,
      },
      {
        // The sidebar's optional pages in one row; each switch keeps its own name (read aloud) and explanation (on hover).
        section: "general",
        title: t("settings.general.sidebar.title"),
        desc: t("settings.general.sidebar.desc"),
        keywords: ["settings.general.importInSidebar.keywords", "settings.general.friendsInSidebar.keywords"],
        render: () => (
          <div className="sidebar-toggles">
            <span className="sidebar-toggle" title={t("settings.general.importInSidebar.desc")}>
              <span aria-hidden>{t("settings.general.sidebar.import")}</span>
              <Switch label={t("settings.general.importInSidebar.title")} checked={settings.importInSidebar} onChange={(v) => update({ importInSidebar: v })} />
            </span>
            <span className="sidebar-toggle" title={t("settings.general.friendsInSidebar.desc")}>
              <span aria-hidden>{t("settings.general.sidebar.friends")}</span>
              <Switch label={t("settings.general.friendsInSidebar.title")} checked={settings.friendsInSidebar} onChange={(v) => update({ friendsInSidebar: v })} />
            </span>
          </div>
        ),
      },
      {
        section: "general",
        title: t("settings.general.gameStart.title"),
        group: "settings.groups.playing",
        desc: t(
          settings.gameStartBehavior === "tray"
            ? "settings.general.gameStart.descTray"
            : settings.gameStartBehavior === "keep"
              ? "settings.general.gameStart.descKeep"
              : "settings.general.gameStart.descMinimize",
        ),
        keywords: "settings.general.gameStart.keywords",
        render: () => (
          <Segmented
            label={t("settings.general.gameStart.title")}
            value={settings.gameStartBehavior}
            onChange={(v) => update({ gameStartBehavior: v })}
            options={[
              { value: "minimize", label: t("settings.general.gameStart.minimize") },
              { value: "keep", label: t("settings.general.gameStart.keep") },
              { value: "tray", label: t("settings.general.gameStart.tray") },
            ]}
          />
        ),
      },
      ...(store.info.platform === "windows"
        ? [
            {
              section: "general" as const,
              title: t("settings.general.maximized.title"),
              group: "settings.groups.playing" as const,
              desc: t("settings.general.maximized.desc"),
              keywords: "settings.general.maximized.keywords" as const,
              render: () => (
                <Switch
                  label={t("settings.general.maximized.title")}
                  checked={settings.gameMaximized && settings.gameWindowSize === "auto"}
                  disabled={settings.gameWindowSize !== "auto"}
                  onChange={(v) => update({ gameMaximized: v })}
                />
              ),
            },
          ]
        : []),
      {
        section: "general",
        title: t("settings.general.windowSize.title"),
        group: "settings.groups.playing",
        desc: t("settings.general.windowSize.desc"),
        keywords: "settings.general.windowSize.keywords",
        render: () => (
          <Dropdown
            label={t("settings.general.windowSize.title")}
            value={settings.gameWindowSize}
            onChange={(v) => update({ gameWindowSize: v })}
            options={GAME_WINDOW_SIZES.map((v) => ({ value: v, label: v === "auto" ? t("settings.general.windowSize.auto") : v.replace("x", " × ") }))}
          />
        ),
      },
      {
        section: "general",
        title: t("settings.general.discord.title"),
        group: "settings.groups.discord",
        desc: discordNote ? `${t("settings.general.discord.desc")} ${t(discordNote)}` : t("settings.general.discord.desc"),
        keywords: "settings.general.discord.keywords",
        render: () => <Switch label={t("settings.general.discord.title")} checked={settings.discordPresence} onChange={(v) => update({ discordPresence: v })} />,
      },
      {
        section: "general",
        title: t("settings.general.discordDetails.title"),
        group: "settings.groups.discord",
        desc: t("settings.general.discordDetails.desc"),
        keywords: "settings.general.discordDetails.keywords",
        render: () => (
          <Switch label={t("settings.general.discordDetails.title")} checked={settings.discordDetails} disabled={!settings.discordPresence} onChange={(v) => update({ discordDetails: v })} />
        ),
      },
      {
        section: "general",
        title: t("settings.general.about.title"),
        group: "settings.groups.about",
        desc: t("settings.general.about.desc", { version: releaseLabel(store.info), platform: store.info.platform, arch: store.info.arch }),
        keywords: "settings.general.about.keywords",
        render: () => <AboutVersion version={store.info.version} />,
      },
      {
        section: "minecraft",
        title: t("settings.minecraft.performanceMods.title"),
        desc: t("settings.minecraft.performanceMods.desc"),
        keywords: "settings.minecraft.performanceMods.keywords",
        status: (
          <span className={`perf-mods ${settings.performanceMods ? "" : "is-off"}`}>
            {PERFORMANCE_SET.map((name) => (
              <span key={name} className="perf-mod">
                <Icon name="gauge" size={11} />
                {name}
              </span>
            ))}
          </span>
        ),
        render: () => <Switch label={t("settings.minecraft.performanceMods.title")} checked={settings.performanceMods} onChange={(v) => update({ performanceMods: v })} />,
      },
      {
        section: "minecraft",
        title: t("settings.minecraft.optimization.title"),
        desc: t("settings.minecraft.optimization.desc"),
        keywords: "settings.minecraft.optimization.keywords",
        render: () => <Switch label={t("settings.minecraft.optimization.title")} checked={settings.automaticOptimization} onChange={(v) => update({ automaticOptimization: v })} />,
      },
      ...(store.info.platform === "windows" || store.info.platform === "linux"
        ? [
            {
              section: "minecraft" as const,
              title: t("settings.minecraft.fastGpu.title"),
              desc: t("settings.minecraft.fastGpu.desc"),
              keywords: "settings.minecraft.fastGpu.keywords" as const,
              render: () => (
                <Switch
                  label={t("settings.minecraft.fastGpu.title")}
                  checked={settings.fastGpu ?? (store.info.platform === "windows" || store.info.platform === "linux")}
                  onChange={(v) => update({ fastGpu: v })}
                />
              ),
            },
          ]
        : []),
      {
        section: "minecraft",
        title: t("settings.minecraft.inGameMenu.title"),
        desc: t("settings.minecraft.inGameMenu.desc"),
        keywords: "settings.minecraft.inGameMenu.keywords",
        render: () => <Switch label={t("settings.minecraft.inGameMenu.title")} checked={settings.inGameMenu} onChange={(v) => update({ inGameMenu: v })} />,
      },
      {
        section: "minecraft",
        title: t("settings.minecraft.profilesFolder.title"),
        desc: t("settings.minecraft.profilesFolder.desc"),
        keywords: "settings.minecraft.profilesFolder.keywords",
        render: () => (
          <Button size="sm" icon="folder" onClick={() => void api.revealFolder("profiles").catch((e) => toast({ tone: "danger", title: t("settings.folder.openFailed"), body: errorText(e) }))}>
            {t("settings.folder.open")}
          </Button>
        ),
      },
      {
        section: "appearance",
        title: t("settings.appearance.theme.title"),
        desc: t("settings.appearance.theme.desc"),
        keywords: "settings.appearance.theme.keywords",
        block: true,
        render: () => <ThemePicker value={settings.theme} onChange={(v) => update({ theme: v })} />,
      },
      {
        section: "appearance",
        title: t("settings.appearance.accent.title"),
        desc: t("settings.appearance.accent.desc"),
        keywords: "settings.appearance.accent.keywords",
        render: () => <AccentPicker value={settings.accent} onChange={(v) => update({ accent: v })} />,
      },
      {
        section: "appearance",
        title: t("settings.appearance.typography.title"),
        desc: t("settings.appearance.typography.desc"),
        keywords: "settings.appearance.typography.keywords",
        block: true,
        render: () => <FontPicker value={settings.font} onChange={(v) => update({ font: v, fontChosen: true })} />,
      },
      {
        section: "appearance",
        title: t("settings.appearance.animations.title"),
        group: "settings.groups.motion",
        desc: t("settings.appearance.animations.desc"),
        keywords: "settings.appearance.animations.keywords",
        render: () => <Switch label={t("settings.appearance.animations.title")} checked={settings.animations} onChange={(v) => update({ animations: v })} />,
      },
      {
        section: "appearance",
        title: t("settings.appearance.parallax.title"),
        group: "settings.groups.motion",
        desc: t("settings.appearance.parallax.desc"),
        keywords: "settings.appearance.parallax.keywords",
        render: () => <Switch label={t("settings.appearance.parallax.title")} checked={settings.parallax} onChange={(v) => update({ parallax: v })} />,
      },
      {
        section: "appearance",
        title: t("settings.appearance.wallpaperDim.title"),
        group: "settings.groups.motion",
        desc: t("settings.appearance.wallpaperDim.desc"),
        keywords: "settings.appearance.wallpaperDim.keywords",
        render: () => (
          <Slider
            label={t("settings.appearance.wallpaperDim.slider")}
            min={0}
            max={1}
            step={0.05}
            value={settings.wallpaperDim}
            onChange={(v) => update({ wallpaperDim: v })}
            format={(v) => (v < 0.05 ? t("settings.appearance.wallpaperDim.brightest") : t("settings.appearance.wallpaperDim.dimmer", { percent: Math.round(v * 100) }))}
          />
        ),
      },
      {
        section: "appearance",
        title: t("settings.appearance.effects.title"),
        group: "settings.groups.motion",
        desc: t(EFFECT_TEXT[settings.effects].note),
        keywords: "settings.appearance.effects.keywords",
        render: () => (
          <Segmented
            label={t("settings.appearance.effects.title")}
            value={settings.effects}
            onChange={(v) => update({ effects: v })}
            options={EFFECTS.map((e) => ({ value: e.id, label: t(EFFECT_TEXT[e.id].name) }))}
          />
        ),
      },
      {
        section: "accounts",
        title: t("settings.accounts.list.title"),
        desc: t("settings.accounts.list.desc"),
        keywords: "settings.accounts.list.keywords",
        block: true,
        render: () => <AccountsControl />,
      },
      {
        section: "audio",
        title: t("settings.audio.sounds.title"),
        desc: t("settings.audio.sounds.desc"),
        keywords: "settings.audio.sounds.keywords",
        render: () => <Switch label={t("settings.audio.sounds.title")} checked={settings.sounds} onChange={(v) => update({ sounds: v })} />,
      },
      {
        section: "audio",
        title: t("settings.audio.volume.title"),
        keywords: "settings.audio.volume.keywords",
        render: () => (
          <div className="row-inline">
            <Slider
              label={t("settings.audio.volume.title")}
              min={0}
              max={1}
              step={0.05}
              value={settings.volume}
              disabled={!settings.sounds}
              onChange={(v) => update({ volume: v })}
              format={(v) => t("settings.audio.volume.value", { percent: Math.round(v * 100) })}
            />
            <IconButton icon="play" label={t("settings.audio.volume.preview")} size="sm" disabled={!settings.sounds} onClick={() => sound.play("success", true)} />
          </div>
        ),
      },
      {
        section: "storage",
        title: t("settings.rows.storage.spaceUsed.title"),
        keywords: "settings.rows.storage.spaceUsed.keywords",
        block: true,
        render: () => <StorageOverviewCard />,
      },
      {
        section: "storage",
        title: t("settings.rows.storage.dataFolder.title"),
        desc: store.info.dataDir,
        keywords: "settings.rows.storage.dataFolder.keywords",
        render: () => (
          <Button size="sm" icon="folder" onClick={() => void api.revealFolder("data").catch((e) => toast({ tone: "danger", title: t("settings.folder.openFailed"), body: errorText(e) }))}>
            {t("settings.folder.open")}
          </Button>
        ),
      },
      {
        section: "storage",
        title: t("settings.rows.storage.clearCache.title"),
        group: "settings.groups.cleanup",
        desc: t("settings.rows.storage.clearCache.desc"),
        keywords: "settings.rows.storage.clearCache.keywords",
        render: () => <CleanupButton kind="cache" />,
      },
      {
        section: "storage",
        title: t("settings.rows.storage.temporary.title"),
        group: "settings.groups.cleanup",
        desc: t("settings.rows.storage.temporary.desc"),
        keywords: "settings.rows.storage.temporary.keywords",
        render: () => <CleanupButton kind="temporary" />,
      },
      {
        section: "storage",
        title: t("settings.rows.storage.unusedGame.title"),
        group: "settings.groups.cleanup",
        desc: t("settings.rows.storage.unusedGame.desc"),
        keywords: "settings.rows.storage.unusedGame.keywords",
        render: () => <CleanupButton kind="unusedGame" />,
      },
      {
        section: "storage",
        title: t("settings.rows.storage.rollback.title"),
        group: "settings.groups.cleanup",
        desc: t("settings.rows.storage.rollback.desc"),
        keywords: "settings.rows.storage.rollback.keywords",
        render: () => <CleanupButton kind="rollback" />,
      },
      {
        section: "storage",
        title: t("settings.rows.storage.downloads.title"),
        group: "settings.groups.downloads",
        desc: t("settings.rows.storage.downloads.desc"),
        keywords: "settings.rows.storage.downloads.keywords",
        render: () => (
          <div className="row-inline">
            {settings.maxDownloads !== DOWNLOAD_LIMITS.maxDownloads.default && (
              <Button size="sm" variant="ghost" onClick={() => update({ maxDownloads: DOWNLOAD_LIMITS.maxDownloads.default })}>
                {t("settings.rows.storage.downloads.useDefault", { value: DOWNLOAD_LIMITS.maxDownloads.default })}
              </Button>
            )}
            <Slider
              label={t("settings.rows.storage.downloads.title")}
              min={DOWNLOAD_LIMITS.maxDownloads.min}
              max={DOWNLOAD_LIMITS.maxDownloads.max}
              value={settings.maxDownloads}
              onChange={(v) => update({ maxDownloads: v })}
              format={(v) => String(v)}
            />
          </div>
        ),
      },
      {
        section: "storage",
        title: t("settings.rows.storage.installs.title"),
        group: "settings.groups.downloads",
        desc: t("settings.rows.storage.installs.desc"),
        keywords: "settings.rows.storage.installs.keywords",
        status: settings.maxInstalls !== installsAtStart && <span className="faint settings-hint">{t("settings.rows.storage.installs.restart", { count: settings.maxInstalls })}</span>,
        render: () => (
          <Segmented
            label={t("settings.rows.storage.installs.title")}
            value={String(settings.maxInstalls) as "1" | "2" | "3" | "4"}
            onChange={(v) => update({ maxInstalls: Number(v) })}
            options={(["1", "2", "3", "4"] as const).map((n) => ({ value: n, label: n }))}
          />
        ),
      },
      {
        section: "troubleshooting",
        title: t("settings.rows.troubleshooting.environment.title"),
        keywords: "settings.rows.troubleshooting.environment.keywords",
        block: true,
        render: () => <EnvironmentCard />,
      },
      {
        section: "troubleshooting",
        title: t("settings.rows.troubleshooting.copyDetails.title"),
        desc: t("settings.rows.troubleshooting.copyDetails.desc"),
        keywords: "settings.rows.troubleshooting.copyDetails.keywords",
        render: () => <CopyDetailsButton />,
      },
      {
        section: "troubleshooting",
        title: t("settings.rows.troubleshooting.exportDiagnostics.title"),
        desc: t("settings.rows.troubleshooting.exportDiagnostics.desc"),
        keywords: "settings.rows.troubleshooting.exportDiagnostics.keywords",
        render: () => <ExportDiagnosticsButton />,
      },
      {
        section: "troubleshooting",
        title: t("settings.rows.troubleshooting.clearCache.title"),
        desc: t("settings.rows.troubleshooting.clearCache.desc"),
        keywords: "settings.rows.troubleshooting.clearCache.keywords",
        render: () => <CleanupButton kind="cache" />,
      },
      {
        section: "troubleshooting",
        title: t("settings.rows.troubleshooting.folders.title"),
        desc: t("settings.rows.troubleshooting.folders.desc"),
        keywords: "settings.rows.troubleshooting.folders.keywords",
        render: () => <FolderButtons />,
      },
      ...(hasBackups
        ? [
            {
              section: "troubleshooting" as const,
              title: t("settings.rows.troubleshooting.backups.title"),
              desc: t("settings.rows.troubleshooting.backups.desc"),
              keywords: "settings.rows.troubleshooting.backups.keywords" as const,
              block: true,
              render: () => <BackupsList />,
            },
          ]
        : []),
      // Windows: an older Flint's "Open at login" entry for every user (only while there is one).
      ...(machineStartup
        ? [
            {
              section: "troubleshooting" as const,
              title: t("settings.rows.troubleshooting.machineStartup.title"),
              desc: t("settings.rows.troubleshooting.machineStartup.desc"),
              keywords: "settings.rows.troubleshooting.machineStartup.keywords" as const,
              render: () => <MachineStartupButton onRemoved={() => setMachineStartup(false)} />,
            },
          ]
        : []),
      {
        section: "troubleshooting",
        title: t("settings.rows.troubleshooting.errorHistory.title"),
        desc: t("settings.rows.troubleshooting.errorHistory.desc"),
        keywords: "settings.rows.troubleshooting.errorHistory.keywords",
        block: true,
        render: () => <ErrorHistory />,
      },
      {
        section: "advanced",
        title: t("settings.advanced.reset.title"),
        desc: t("settings.advanced.reset.desc"),
        keywords: "settings.advanced.reset.keywords",
        render: () => <ResetControl />,
      },
      // Development builds only (compiled out of releases), so it stays English and has no search words.
      ...(import.meta.env.DEV
        ? [
            {
              section: "advanced" as const,
              title: "Reopen onboarding (development)",
              desc: "Shows first-run setup again. Keeps accounts, profiles and mods. Compiled out of release builds.",
              render: () => (
                <Button
                  size="sm"
                  onClick={async () => {
                    const current = await api.onboardingGet().catch(() => ({}));
                    await api.onboardingSet({ ...current, completed: false, step: 0, profileId: null, modsInstalled: false });
                    window.location.reload();
                  }}
                >
                  Reopen
                </Button>
              ),
            },
          ]
        : []),
    ],
    [settings, update, store.info, loginItem, toast, hasBackups, machineStartup, setMachineStartup, discordNote, t],
  );
  const languageRows = useMemo<RowDef[]>(
    () => [{ section: "language", title: t("settings.language.title"), desc: t("settings.language.desc"), keywords: "settings.language.keywords", block: true, render: () => <LanguagePicker /> }],
    [t],
  );
  return [...rows, ...connectionRows, ...creatorLinkRows, ...languageRows, ...javaRows, ...syncRows];
}

function AccountsControl() {
  const t = useT();
  const store = useStore();
  const toast = useToast();
  const [adding, setAdding] = useState(false);
  const [removing, setRemoving] = useState<Account | null>(null);
  const [offlineOpen, setOfflineOpen] = useState(false);
  // Offline accounts open once a Microsoft account (one that owns Minecraft) is signed in to Flint.
  const hasMicrosoft = store.accounts.some((a) => !isOffline(a));

  const add = async () => {
    setAdding(true);
    try {
      const account = await api.signIn();
      await store.reloadAccounts();
      toast({ tone: "success", title: t("settings.accounts.signedIn", { name: account.username }) });
    } catch (e) {
      toast({ tone: "danger", title: t("settings.accounts.signInFailed"), body: errorText(e) });
    } finally {
      setAdding(false);
    }
  };

  const refresh = async (a: Account) => {
    try {
      await api.refreshAccount(a.uuid);
      await store.reloadAccounts();
      toast({ tone: "success", title: t("settings.accounts.refreshed", { name: a.username }) });
    } catch (e) {
      toast({ tone: "danger", title: t("settings.accounts.refreshFailed"), body: errorText(e) });
    }
  };

  return (
    <div className="accounts">
      {store.accounts.map((a) => (
        <div key={a.uuid} className={`account-item ${a.uuid === store.activeAccount?.uuid ? "is-active" : ""}`}>
          <Avatar account={a} size={36} />
          <span className="account-item-text">
            <strong>
              {a.username} {a.qa && <Badge tone="warning">QA</Badge>}
              {a.offline && (
                <span className="account-kind is-offline">
                  <Icon name="wifiOff" size={11} />
                  {t("settings.accounts.offline.badge")}
                </span>
              )}
            </strong>
            {a.offline ? <span className="faint">{t("settings.accounts.offline.kind")}</span> : <span className="faint mono">{dashedUuid(a.uuid)}</span>}
          </span>
          {a.uuid === store.activeAccount?.uuid ? (
            <Badge tone="accent">{t("settings.accounts.active")}</Badge>
          ) : (
            <Button size="sm" onClick={() => void store.switchAccount(a.uuid)}>
              {t("settings.accounts.use")}
            </Button>
          )}
          {!a.offline && <IconButton icon="refresh" label={t("settings.accounts.refresh", { name: a.username })} size="sm" onClick={() => void refresh(a)} />}
          <IconButton
            icon={a.offline ? "trash" : "logout"}
            label={a.offline ? t("settings.accounts.offline.remove", { name: a.username }) : t("settings.accounts.signOut", { name: a.username })}
            size="sm"
            onClick={() => setRemoving(a)}
          />
        </div>
      ))}
      <div className="accounts-add">
        <Button icon="microsoft" onClick={() => void add()} loading={adding}>
          {adding ? t("settings.accounts.waiting") : t("settings.accounts.add")}
        </Button>
        <Button icon="wifiOff" variant="ghost" disabled={!hasMicrosoft} onClick={() => setOfflineOpen(true)}>
          {t("settings.accounts.offline.add")}
        </Button>
      </div>
      {!hasMicrosoft && (
        <p className="faint accounts-note">
          <Icon name="lock" size={13} />
          {t("settings.accounts.offline.locked")}
        </p>
      )}
      <OfflineAccountDialog open={offlineOpen} onClose={() => setOfflineOpen(false)} />
      {adding && (
        <button type="button" className="ob-link" onClick={() => void api.cancelSignIn()}>
          {t("settings.accounts.cancelSignIn")}
        </button>
      )}
      <Modal
        open={!!removing}
        onClose={() => setRemoving(null)}
        title={removing?.offline ? t("settings.accounts.offline.removeTitle", { name: removing.username }) : t("settings.accounts.remove.title", { name: removing?.username ?? "" })}
        width={420}
        footer={
          <>
            <Button variant="ghost" onClick={() => setRemoving(null)}>
              {t("common.cancel")}
            </Button>
            <Button
              variant="danger"
              onClick={async () => {
                if (!removing) return;
                try {
                  await api.removeAccount(removing.uuid);
                } catch (e) {
                  toast({ tone: "danger", title: t("settings.accounts.remove.failed"), body: errorText(e) });
                }
                await store.reloadAccounts();
                setRemoving(null);
              }}
            >
              {removing?.offline ? t("settings.accounts.offline.removeConfirm") : t("settings.accounts.remove.confirm")}
            </Button>
          </>
        }
      >
        <p className="muted">{removing?.offline ? t("settings.accounts.offline.removeBody") : t("settings.accounts.remove.body")}</p>
      </Modal>
    </div>
  );
}

/** Settings → Accounts → Add offline account: a player name, checked as Minecraft checks one, made Flint's active account. */
function OfflineAccountDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const t = useT();
  const store = useStore();
  const toast = useToast();
  const [name, setName] = useState("");
  const [touched, setTouched] = useState(false);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  useEffect(() => {
    if (!open) return;
    setName("");
    setTouched(false);
    setFailure(null);
  }, [open]);
  const trimmed = name.trim();
  // One account per name, whatever its kind (as the backend checks).
  const taken = store.accounts.some((a) => a.username.toLowerCase() === trimmed.toLowerCase());
  const invalid = !OFFLINE_NAME.test(trimmed);
  // Length first, then characters: two separate messages.
  const nameProblem = trimmed.length < 3 || trimmed.length > 16 ? t("settings.accounts.offline.length") : invalid ? t("settings.accounts.offline.invalid") : undefined;
  const error = failure ?? (touched && trimmed && nameProblem ? nameProblem : taken ? t("settings.accounts.offline.exists", { name: trimmed }) : undefined);
  const submit = async () => {
    setTouched(true);
    if (invalid || taken || busy) return;
    setBusy(true);
    try {
      const account = await api.addOfflineAccount(trimmed);
      await store.reloadAccounts();
      toast({ tone: "success", title: t("settings.accounts.offline.added", { name: account.username }) });
      onClose();
    } catch (e) {
      setFailure(errorText(e));
    } finally {
      setBusy(false);
    }
  };
  return (
    <Modal
      open={open}
      onClose={onClose}
      title={t("settings.accounts.offline.title")}
      width={440}
      footer={
        <>
          <Button variant="ghost" onClick={onClose}>
            {t("common.cancel")}
          </Button>
          <Button variant="primary" loading={busy} disabled={!trimmed || invalid || taken} onClick={() => void submit()}>
            {t("settings.accounts.offline.confirm")}
          </Button>
        </>
      }
    >
      <div className="offline-dialog">
        <div className="offline-preview">
          <Avatar account={{ uuid: "", username: trimmed || "Steve", addedAt: 0, offline: true }} size={44} />
          <span className="offline-preview-text">
            <strong>{trimmed || t("settings.accounts.offline.placeholder")}</strong>
            <span className="account-kind is-offline">
              <Icon name="wifiOff" size={11} />
              {t("settings.accounts.offline.badge")}
            </span>
          </span>
        </div>
        <TextField
          label={t("settings.accounts.offline.label")}
          placeholder={t("settings.accounts.offline.placeholder")}
          value={name}
          maxLength={16}
          autoComplete="off"
          spellCheck={false}
          data-autofocus
          hint={t("settings.accounts.offline.hint")}
          error={error}
          onChange={(e) => {
            setName(e.target.value.replace(/\s/g, ""));
            setFailure(null);
          }}
          onBlur={() => setTouched(true)}
          onKeyDown={(e) => e.key === "Enter" && void submit()}
        />
        <ul className="offline-facts">
          <li>
            <Icon name="check" size={13} />
            {t("settings.accounts.offline.works")}
          </li>
          <li>
            <Icon name="lock" size={13} />
            {t("settings.accounts.offline.limits")}
          </li>
        </ul>
      </div>
    </Modal>
  );
}

function ResetControl() {
  const t = useT();
  const { settings, update } = useSettings();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  return (
    <>
      <Button size="sm" onClick={() => setOpen(true)}>
        {t("settings.advanced.reset.button")}
      </Button>
      <Modal
        open={open}
        onClose={() => setOpen(false)}
        title={t("settings.advanced.reset.confirmTitle")}
        width={440}
        footer={
          <>
            <Button variant="ghost" onClick={() => setOpen(false)}>
              {t("common.cancel")}
            </Button>
            <Button
              variant="danger"
              onClick={() => {
                update({ ...DEFAULT_SETTINGS, launchAtLogin: settings.launchAtLogin });
                setOpen(false);
                toast({ tone: "success", title: t("settings.advanced.reset.done") });
              }}
            >
              {t("settings.advanced.reset.confirm")}
            </Button>
          </>
        }
      >
        <p className="muted modal-copy">{t("settings.advanced.reset.confirmBody")}</p>
      </Modal>
    </>
  );
}

/** About Flint's control: the version, a manual "Check for updates" and what it found. */
function AboutVersion({ version }: { version: string }) {
  const t = useT();
  const update = useUpdates();
  const status =
    update.phase === "checking" ? t("settings.general.about.checking")
    : update.phase === "current" ? t("settings.general.about.upToDate")
    : update.phase === "available" ? t("settings.general.about.available", { version: update.version })
    : update.phase === "downloading" ? t("settings.general.about.downloading", { version: update.version })
    : update.phase === "ready" ? t("settings.general.about.restart")
    : update.phase === "error" && update.during === "check" ? update.message
    : null;
  return (
    <span className="about-version">
      {status && <span className={`faint ${update.phase === "error" ? "is-danger" : ""}`}>{status}</span>}
      <Button size="sm" variant="ghost" disabled={update.phase === "checking" || update.phase === "downloading" || update.phase === "ready" || update.phase === "installing"} onClick={() => void checkForUpdates(true)}>
        {t("settings.general.about.check")}
      </Button>
      <Badge>v{version}</Badge>
    </span>
  );
}
