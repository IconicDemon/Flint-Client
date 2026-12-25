import { useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { api, errorText, isOffline, releaseLabel, subscribe, type Account, type AppInfo, type DiscordStatus } from "../../lib/api";
import { archName, dashedUuid, osName } from "../../lib/format";
import { DEFAULT_SETTINGS, EFFECTS, GAME_WINDOW_SIZES, useSettings } from "../../lib/settings";
import { sound } from "../../lib/sound";
import { useStore } from "../../lib/store";
import { Badge, Button, IconButton, Segmented, Slider, Switch, TextField } from "../../ui/controls";
import { formatLocale, searchable, translator, useT, type MessageKey } from "../../lib/i18n";
import { PageSidebar, type PageSidebarGroup } from "../../ui/PageSidebar";
import { FlintMark } from "../../ui/Logo";
import { useJavaRows } from "./SettingsJava";
import { useSeason } from "../season/Season";
import { requestConnectionsFocus, useConnectedAccountsRows, useCreatorLinkRows } from "./ConnectedAccounts";
import { takeOfflineAdd } from "./accountsRequest";
import { LanguagePicker } from "./LanguageSettings";
import { useSyncRows } from "./SettingsSync";
import { EFFECT_TEXT, FontPicker, ThemePicker } from "../../ui/AppearancePickers";
import { Dropdown, Modal, useToast } from "../../ui/overlays";
import { Avatar } from "../onboarding/steps";
import { OfflineAccountDialog, RemoveAccountDialog } from "../accounts/AccountDialogs";
import { PERFORMANCE_SET } from "../onboarding/plan";
import { checkForUpdates, useUpdates } from "../../lib/updater";
import { relaunch } from "@tauri-apps/plugin-process";
import { DOWNLOAD_LIMITS } from "../../lib/storage";
import { CleanupButton, InUseNote, StorageOverviewCard } from "./StorageSettings";
import { BackupsList, CopyDetailsButton, EnvironmentCard, ErrorHistory, ExportDiagnosticsButton, FolderButtons, MachineStartupButton, useHasBackups, useMachineStartupEntry } from "./TroubleshootingSettings";
import { AppIconPicker } from "./AppIconPicker";
import { LookSettings } from "./LookSettings";
import { useNotificationRows, usePrivacyRows } from "./SettingsPrivacy";
import { GameLogsDialog } from "../profiles/GameLogsDialog";
import { RELEASE_NOTES } from "../../data/releaseNotes";

export type SectionId = "general" | "appearance" | "notifications" | "accounts" | "privacy" | "sync" | "minecraft" | "java" | "storage" | "troubleshooting" | "advanced" | "about";

/**
 * The sections: each setting row belongs to one (and search lists results under their names). Every row in them changes
 * something real; 1.0.9 folded Language and Audio into General, moved the game window into Minecraft and Discord into
 * Privacy, and gave About its own page (FlintQA settings-audit.md).
 */
const SECTIONS: { id: SectionId; label: MessageKey }[] = [
  { id: "general", label: "settings.sections.general" },
  { id: "appearance", label: "settings.sections.appearance" },
  { id: "notifications", label: "friends.settings.notifications" },
  { id: "accounts", label: "settings.sections.accounts" },
  { id: "sync", label: "settings.sections.sync" },
  { id: "privacy", label: "friends.settings.privacy" },
  { id: "minecraft", label: "settings.sections.minecraft" },
  { id: "java", label: "settings.sections.java" },
  { id: "storage", label: "settings.sections.storage" },
  { id: "troubleshooting", label: "settings.sections.troubleshooting" },
  { id: "advanced", label: "settings.sections.advanced" },
  { id: "about", label: "settings.groups.about" },
];

type PageId = "general" | "appearance" | "accounts" | "minecraft" | "system" | "about";

/**
 * The sidebar: six pages, each one or more sections in order, with its one-line hint as the page's subtitle. A page's
 * sections after its first carry their own heading (System names all three).
 */
const PAGES: { id: PageId; label: MessageKey; hint: MessageKey; sections: SectionId[] }[] = [
  { id: "general", label: "settings.sections.general", hint: "settings.hints.general", sections: ["general", "notifications"] },
  { id: "appearance", label: "settings.sections.appearance", hint: "settings.hints.appearance", sections: ["appearance"] },
  { id: "accounts", label: "settings.sections.accounts", hint: "settings.hints.accounts", sections: ["accounts", "sync", "privacy"] },
  { id: "minecraft", label: "settings.sections.minecraft", hint: "settings.hints.minecraft", sections: ["minecraft", "java"] },
  { id: "system", label: "settings.sections.system", hint: "settings.hints.system", sections: ["storage", "troubleshooting", "advanced"] },
  { id: "about", label: "settings.groups.about", hint: "settings.hints.about", sections: ["about"] },
];

/** Where links from before 1.0.9 land: Language and Audio are in General now. */
const MOVED: Record<string, SectionId> = { connections: "accounts", language: "general", audio: "general" };

const pageOf = (section: SectionId) => PAGES.find((p) => p.sections.includes(section)) ?? PAGES[0];
/** A section shows its own heading when its page holds more than it and the page isn't named after it. */
const headed = (page: (typeof PAGES)[number], section: SectionId) =>
  page.sections.length > 1 && SECTIONS.find((s) => s.id === section)?.label !== page.label;

/** "Installs at once" as Flint started with it: a change applies from the next start. */
let installsAtStart: number | null = null;
/** The winter event as Flint started: switching it shows "Restart Flint" (the game and Home pick it up on a fresh start). */
let seasonAtStart: boolean | null = null;

/**
 * One setting. `keywords` is a message of extra search words; search matches them in the interface
 * language and in English, so "ram" or "fps" still finds its row in any language.
 */
export type RowDef = {
  section: SectionId;
  title: string;
  desc?: string;
  keywords?: MessageKey | MessageKey[];
  render: () => ReactNode;
  block?: boolean;
  /** The page already names this row (Accounts' list): only its description shows, and the title stays for search. */
  untitled?: boolean;
  status?: ReactNode;
  group?: MessageKey;
  /** A quiet line beside the run's heading, from its first row ("Saved to your Flint account"). */
  note?: MessageKey;
  /** The row draws itself, title and all (Flint look's header and panel); title and desc stay for search. */
  own?: boolean;
};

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

/** A section, a page (its first section), or a target inside one: "connections" is Accounts → Connected accounts. */
const sectionOf = (target: string | undefined): SectionId | null =>
  !target
    ? null
    : MOVED[target]
      ? MOVED[target]
      : SECTIONS.some((s) => s.id === target)
        ? (target as SectionId)
        : (PAGES.find((p) => p.id === target)?.sections[0] ?? null);

export default function SettingsPage({ initialSection, onBack }: { initialSection?: string; onBack?: () => void }) {
  const [page, setPage] = useState<PageId>(() => pageOf(sectionOf(initialSection) ?? "general").id);
  // A link to a section further down its page scrolls there once the page has drawn.
  const pendingAnchor = useRef<string | null>(null);
  const [query, setQuery] = useState("");
  const rows = useRows();
  const t = useT();
  const store = useStore();
  const searchRef = useRef<HTMLInputElement>(null);
  const scrollRef = useRef<HTMLDivElement>(null);
  // The item picked in "On this page" stays marked while its jump settles, even where the page can't scroll it to the top.
  const picked = useRef<string | null>(null);
  const settling = useRef<(() => void) | null>(null);
  const [onPage, setOnPage] = useState<string | null>(null);

  useEffect(() => {
    const target = sectionOf(initialSection);
    if (target) {
      const to = pageOf(target);
      setPage(to.id);
      pendingAnchor.current = to.sections[0] === target ? null : `sec-${target}`;
    }
    if (initialSection === "connections") requestConnectionsFocus();
  }, [initialSection]);

  // Ctrl+F (⌘F) jumps to the search field, as its hint says.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && !e.altKey && e.key.toLowerCase() === "f") {
        e.preventDefault();
        searchRef.current?.focus();
        searchRef.current?.select();
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);

  const q = searchable(query.trim());
  const searchText = (r: RowDef) => {
    const words = r.keywords ? [r.keywords].flat() : [];
    return searchable([r.title, r.desc, ...words.map((k) => t(k)), ...words.map((k) => english(k)), r.section].join(" "));
  };
  const searching = q !== "";
  const current = PAGES.find((p) => p.id === page) ?? PAGES[0];
  const visible = searching ? rows.filter((r) => searchText(r).includes(q)) : rows.filter((r) => current.sections.includes(r.section));
  const groups = searching
    ? SECTIONS.filter((s) => visible.some((r) => r.section === s.id))
    : current.sections.flatMap((id) => SECTIONS.filter((s) => s.id === id && visible.some((r) => r.section === id)));
  // About opens with the version card, which stands for its "About Flint" row while not searching.
  const versionCard = !searching && page === "about";

  // The page's runs, each with its anchor and heading: "On this page" lists the headed ones.
  const runsFor = (id: SectionId) =>
    runsOf(visible.filter((r) => r.section === id && !(versionCard && r.group === "settings.groups.about"))).map((run, i) => {
      // A section with its own heading names its first card already (Privacy, not Privacy then Discord).
      const heading = i === 0 && !searching && headed(current, id) ? undefined : run.group;
      return { ...run, heading, note: run.rows[0]?.note, anchor: `${id}-${run.group ?? "main"}` };
    });
  // "On this page" lists every block in page order: a headed section, then its headed runs one step in (Storage, then
  // Free up space and Downloads); an unheaded section's first block carries the section's name, so the top is listed too.
  const index: { anchor: string; label: string; sub?: boolean }[] = searching
    ? []
    : groups.flatMap((g) => {
        const own = headed(current, g.id);
        const items: { anchor: string; label: string; sub?: boolean }[] = own ? [{ anchor: `sec-${g.id}`, label: t(g.label) }] : [];
        runsFor(g.id).forEach((run, i) => {
          if (run.heading) items.push({ anchor: run.anchor, label: t(run.heading), sub: own });
          else if (i === 0 && !own) items.push({ anchor: run.anchor, label: t(g.label) });
        });
        return items;
      });

  // The index follows the scroll: the last heading that has reached the top third of the page is the current one.
  const indexKey = index.map((i) => i.anchor).join("|");
  useEffect(() => {
    const scroller = scrollRef.current;
    if (!scroller || index.length < 2) return;
    let frame = 0;
    const track = () => {
      frame = 0;
      if (picked.current) return setOnPage(picked.current);
      const top = scroller.getBoundingClientRect().top + 140;
      let found = index[0].anchor;
      for (const item of index) {
        const el = scroller.querySelector<HTMLElement>(`[data-anchor="${item.anchor}"]`);
        if (el && el.getBoundingClientRect().top <= top) found = item.anchor;
      }
      if (scroller.scrollTop + scroller.clientHeight >= scroller.scrollHeight - 4) found = index[index.length - 1].anchor;
      setOnPage(found);
    };
    const onScroll = () => {
      if (!frame) frame = requestAnimationFrame(track);
    };
    track();
    scroller.addEventListener("scroll", onScroll, { passive: true });
    return () => {
      scroller.removeEventListener("scroll", onScroll);
      if (frame) cancelAnimationFrame(frame);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [indexKey]);

  // Scrolls only the settings column (scrollIntoView would also nudge the page around it) so the heading itself (not its
  // block's box, so every link lands alike) sits 16px under its top, or, near the end of the page, as far as the page
  // scrolls: no blank room is ever added after the last card. Rows that load a moment later (sizes, sync, Java) move it,
  // so for a short while after the jump it is placed again, until the player scrolls.
  const jump = (anchor: string, smooth = true) => {
    const scroller = scrollRef.current;
    const box = scroller?.querySelector<HTMLElement>(`[data-anchor="${anchor}"]`);
    if (!scroller || !box) return;
    const el = box.querySelector<HTMLElement>(":scope > h2, :scope > h3") ?? box;
    settling.current?.();
    picked.current = anchor;
    setOnPage(anchor);
    const reduced = document.documentElement.dataset.motion === "reduced" || matchMedia("(prefers-reduced-motion: reduce)").matches;
    const place = (behavior: ScrollBehavior) => {
      const top = scroller.scrollTop + el.getBoundingClientRect().top - scroller.getBoundingClientRect().top - 16;
      scroller.scrollTo({ top: Math.max(0, Math.min(top, scroller.scrollHeight - scroller.clientHeight)), behavior });
    };
    place(smooth && !reduced ? "smooth" : "auto");
    const col = el.closest<HTMLElement>(".settings-col");
    // The player's own scroll (wheel, drag, keys, touch) hands the marker back to the scroll position.
    const release = () => {
      picked.current = null;
      for (const type of ["wheel", "pointerdown", "keydown", "touchstart"] as const) scroller.removeEventListener(type, release);
    };
    for (const type of ["wheel", "pointerdown", "keydown", "touchstart"] as const) scroller.addEventListener(type, release, { passive: true });
    if (!col) return;
    let last = col.offsetHeight;
    const observer = new ResizeObserver(() => {
      if (col.offsetHeight === last) return;
      last = col.offsetHeight;
      place("auto");
    });
    observer.observe(col);
    const stop = () => {
      observer.disconnect();
      window.clearTimeout(timer);
      for (const type of ["wheel", "pointerdown", "keydown", "touchstart"] as const) scroller.removeEventListener(type, stop);
      if (settling.current === stop) settling.current = null;
    };
    const timer = window.setTimeout(stop, 1200);
    for (const type of ["wheel", "pointerdown", "keydown", "touchstart"] as const) scroller.addEventListener(type, stop, { passive: true });
    settling.current = stop;
  };

  useEffect(() => () => settling.current?.(), []);

  useEffect(() => {
    const anchor = pendingAnchor.current;
    if (!anchor) return;
    pendingAnchor.current = null;
    jump(anchor, false);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [page, initialSection]);

  const pick = (id: string) => {
    setQuery("");
    setPage(id as PageId);
    scrollRef.current?.scrollTo({ top: 0 });
  };

  // Names only, one list: six pages need no group labels, and the hint is the page's own subtitle.
  const navGroups: PageSidebarGroup[] = [{ items: PAGES.map((p) => ({ id: p.id, label: t(p.label) })) }];

  return (
    <div className="focus-page settings-page">
      <PageSidebar
        title={t("settings.page.title")}
        onBack={onBack ?? (() => window.history.back())}
        backLabel={t("common.back")}
        label={t("settings.page.sections")}
        top={
          <div className="psb-search">
            <TextField ref={searchRef} icon="search" placeholder={t("settings.page.search")} value={query} onChange={(e) => setQuery(e.target.value)} aria-label={t("settings.page.search")} aria-keyshortcuts="Control+F" />
            {!query && (
              <kbd className="psb-kbd" aria-hidden>
                {store.info.platform === "macos" ? "⌘F" : "Ctrl F"}
              </kbd>
            )}
          </div>
        }
        groups={navGroups}
        active={searching ? "" : page}
        onSelect={pick}
      />
      <div className="focus-main">
        <div ref={scrollRef} className="settings-scroll">
          <div className="settings-cols">
            <div className="settings-col" key={searching ? "search" : page}>
              <header className="settings-head">
                <h1>{searching ? t("settings.page.title") : t(current.label)}</h1>
                {!searching && <p>{t(current.hint)}</p>}
              </header>
              {versionCard && <VersionCard info={store.info} />}
              {groups.length === 0 && <p className="muted settings-none">{t("settings.page.noMatch", { query })}</p>}
              {groups.map((g) => (
                <section key={g.id} className="settings-group" data-anchor={`sec-${g.id}`}>
                  {(searching || headed(current, g.id)) && <h2>{t(g.label)}</h2>}
                  {runsFor(g.id).map((run) => (
                    <div key={run.anchor} className="settings-run" data-anchor={run.anchor}>
                      {run.heading && (
                        <h3 className="settings-subhead">
                          {t(run.heading)}
                          {run.note && <span className="settings-subhead-note">{t(run.note)}</span>}
                        </h3>
                      )}
                      <div className="settings-rows">
                        {run.rows.map((r) =>
                          r.own ? (
                            <div key={r.title} className="settings-row is-own">
                              {r.render()}
                            </div>
                          ) : (
                            <div key={r.title} className={`settings-row ${r.block ? "is-block" : ""}`}>
                              <div className="settings-row-text">
                                {!(r.untitled && !searching) && <strong>{r.title}</strong>}
                                {r.desc && <span className="muted">{r.desc}</span>}
                                {r.status}
                              </div>
                              <div className="settings-row-control">{r.render()}</div>
                            </div>
                          ),
                        )}
                      </div>
                    </div>
                  ))}
                </section>
              ))}
            </div>
            {index.length > 1 && (
              <nav className="settings-index" aria-label={t("settings.page.onThisPage")}>
                <span className="settings-index-title">{t("settings.page.onThisPage")}</span>
                {index.map((item) => (
                  <button key={item.anchor} type="button" className={[item.sub ? "is-sub" : "", onPage === item.anchor ? "is-active" : ""].join(" ").trim() || undefined} aria-current={onPage === item.anchor ? "location" : undefined} onClick={() => jump(item.anchor)}>
                    {item.label}
                  </button>
                ))}
              </nav>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}

/** "Windows · x64", "macOS · ARM64": the computer as people name it, not as Rust does ("windows aarch64"). */
const systemLine = (platform: string, arch: string) => `${osName(platform)} ${archName(arch)}`;

/** About opens with Flint's version: what's installed, whether an update is waiting, and Check for updates. The version shows once, in the title. */
function VersionCard({ info }: { info: Pick<AppInfo, "version" | "build" | "commit" | "platform" | "arch"> }) {
  const t = useT();
  // A release names only the system (its build number stays in the tooltip, for support); a development build says so.
  const build = info.build ? t("settings.general.about.build", { build: info.commit ? `${info.build}, ${info.commit}` : info.build }) : null;
  const line = build ? systemLine(info.platform, info.arch) : `${t("settings.general.about.development")} · ${systemLine(info.platform, info.arch)}`;
  const update = useUpdates();
  const status =
    update.phase === "checking" ? { text: t("settings.general.about.checking"), tone: "neutral" as const }
    : update.phase === "current" ? { text: t("settings.general.about.upToDate"), tone: "success" as const }
    : update.phase === "available" ? { text: t("settings.general.about.available", { version: update.version }), tone: "accent" as const }
    : update.phase === "downloading" ? { text: t("settings.general.about.downloading", { version: update.version }), tone: "accent" as const }
    : update.phase === "ready" ? { text: t("settings.general.about.restart"), tone: "accent" as const }
    : update.phase === "error" && update.during === "check" ? { text: update.message, tone: "danger" as const }
    : null;
  return (
    <div className="version-card" data-anchor="about-version">
      <span className="version-art" aria-hidden>
        <FlintMark size={40} />
      </span>
      <div className="version-text">
        <span className="version-title">
          <strong>Flint {info.version}</strong>
          {status && <Badge tone={status.tone}>{status.text}</Badge>}
        </span>
        <span className="muted" title={build ?? undefined}>
          {line}
        </span>
      </div>
      <Button
        size="sm"
        variant="secondary"
        disabled={update.phase === "checking" || update.phase === "downloading" || update.phase === "ready" || update.phase === "installing"}
        onClick={() => void checkForUpdates(true)}
      >
        {t("settings.general.about.check")}
      </Button>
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
  // The Winter event row shows only while a season's dates are on (Dec 1 to the end of Jan 1), or until a change made here is applied.
  const seasonDates = useSeason().inCalendar;
  const winterRow = seasonDates || (settings.seasonalEffects !== false) !== seasonAtStart;

  // The backend reports changes as they happen; nothing here polls.
  useEffect(() => {
    void api.discordStatus().then(setDiscord).catch(() => {});
    return subscribe<DiscordStatus>("discord-status", setDiscord);
  }, []);

  useEffect(() => {
    void api.launchAtLoginGet().then(setLoginItem).catch(() => setLoginItem(null));
  }, []);

  const discordNote = DISCORD_NOTE[settings.discordPresence ? discord : "off"];
  // This version's release notes, when Flint has them (a development build may not).
  const notes = RELEASE_NOTES.find((n) => n.version === store.info.version) ?? null;
  const privacyRows = usePrivacyRows();
  const notificationRows = useNotificationRows();
  const rows = useMemo<RowDef[]>(
    () => [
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
        // The sidebar's optional pages: one row and one switch each, like every other setting.
        section: "general",
        title: t("settings.general.importInSidebar.title"),
        desc: t("settings.general.importInSidebar.desc"),
        keywords: "settings.general.importInSidebar.keywords",
        render: () => <Switch label={t("settings.general.importInSidebar.title")} checked={settings.importInSidebar} onChange={(v) => update({ importInSidebar: v })} />,
      },
      {
        section: "general",
        title: t("settings.general.friendsInSidebar.title"),
        desc: t("settings.general.friendsInSidebar.desc"),
        keywords: "settings.general.friendsInSidebar.keywords",
        render: () => <Switch label={t("settings.general.friendsInSidebar.title")} checked={settings.friendsInSidebar} onChange={(v) => update({ friendsInSidebar: v })} />,
      },
      {
        section: "minecraft",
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
              section: "minecraft" as const,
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
        section: "minecraft",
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
        section: "privacy",
        title: t("settings.general.discord.title"),
        group: "settings.groups.discord",
        desc: discordNote ? `${t("settings.general.discord.desc")} ${t(discordNote)}` : t("settings.general.discord.desc"),
        keywords: "settings.general.discord.keywords",
        render: () => <Switch label={t("settings.general.discord.title")} checked={settings.discordPresence} onChange={(v) => update({ discordPresence: v })} />,
      },
      {
        section: "privacy",
        title: t("settings.general.discordDetails.title"),
        group: "settings.groups.discord",
        desc: t("settings.general.discordDetails.desc"),
        keywords: "settings.general.discordDetails.keywords",
        render: () => (
          <Switch label={t("settings.general.discordDetails.title")} checked={settings.discordDetails} disabled={!settings.discordPresence} onChange={(v) => update({ discordDetails: v })} />
        ),
      },
      {
        section: "about",
        title: t("settings.general.about.title"),
        group: "settings.groups.about",
        desc: t("settings.general.about.desc", { version: releaseLabel(store.info), system: systemLine(store.info.platform, store.info.arch) }),
        keywords: "settings.general.about.keywords",
        render: () => <AboutVersion version={store.info.version} />,
      },
      ...(notes
        ? [
            {
              section: "about" as const,
              title: notes.title,
              desc: notes.summary,
              keywords: "settings.about.notesKeywords" as const,
              render: () => (
                <Button size="sm" iconRight="external" onClick={() => void api.openExternal(notes.page_url).catch((e) => toast({ tone: "danger", title: t("settings.about.openFailed"), body: errorText(e) }))}>
                  {t("shell.update.whatsNew")}
                </Button>
              ),
            },
          ]
        : []),
      ...(store.info.discordUrl
        ? [
            {
              section: "about" as const,
              title: t("partners.kind.discord"),
              desc: t("settings.about.discordDesc"),
              keywords: "settings.general.discord.keywords" as const,
              render: () => (
                <Button size="sm" iconRight="external" onClick={() => void api.openExternal(store.info.discordUrl!).catch((e) => toast({ tone: "danger", title: t("settings.about.openFailed"), body: errorText(e) }))}>
                  {t("partners.menu.joinDiscord")}
                </Button>
              ),
            },
          ]
        : []),
      {
        section: "minecraft",
        group: "ai.goal.performance",
        title: t("settings.minecraft.performanceMods.title"),
        desc: t("settings.minecraft.performanceMods.desc"),
        keywords: "settings.minecraft.performanceMods.keywords",
        status: (
          <span className={`perf-mods ${settings.performanceMods ? "" : "is-off"}`}>{new Intl.ListFormat(formatLocale(), { type: "unit" }).format(PERFORMANCE_SET)}</span>
        ),
        render: () => <Switch label={t("settings.minecraft.performanceMods.title")} checked={settings.performanceMods} onChange={(v) => update({ performanceMods: v })} />,
      },
      {
        section: "minecraft",
        group: "ai.goal.performance",
        title: t("settings.minecraft.optimization.title"),
        desc: t("settings.minecraft.optimization.desc"),
        keywords: "settings.minecraft.optimization.keywords",
        render: () => <Switch label={t("settings.minecraft.optimization.title")} checked={settings.automaticOptimization} onChange={(v) => update({ automaticOptimization: v })} />,
      },
      ...(store.info.platform === "windows" || store.info.platform === "linux"
        ? [
            {
              section: "minecraft" as const,
              group: "ai.goal.performance" as const,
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
          <Button size="sm" onClick={() => void api.revealFolder("profiles").catch((e) => toast({ tone: "danger", title: t("settings.folder.openFailed"), body: errorText(e) }))}>
            {t("settings.folder.open")}
          </Button>
        ),
      },
      {
        // New UI or Old UI, part by part (1.9.1): first on the page, as the look everything else here sits in.
        section: "appearance",
        title: t("settings.appearance.look.title"),
        desc: t("settings.appearance.look.desc"),
        keywords: "settings.appearance.look.keywords",
        own: true,
        render: () => <LookSettings />,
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
        title: t("settings.appearance.typography.title"),
        desc: t("settings.appearance.typography.desc"),
        keywords: "settings.appearance.typography.keywords",
        block: true,
        render: () => <FontPicker value={settings.font} onChange={(v) => update({ font: v, fontChosen: true })} />,
      },
      // macOS draws the Dock icon from the app bundle and has no window icons, so the choice is Windows and Linux only.
      ...(store.info.platform !== "macos"
        ? [
            {
              section: "appearance" as const,
              title: t("settings.appearance.appIcon.title"),
              desc: t(store.info.platform === "windows" ? "settings.appearance.appIcon.desc" : "settings.appearance.appIcon.descWindow"),
              keywords: "settings.appearance.appIcon.keywords" as const,
              block: true,
              render: () => <AppIconPicker />,
            },
          ]
        : []),
      // The winter row shows only while the season's dates are on (Dec 1 to the end of Jan 1), or until a change made here is applied.
      ...(winterRow
        ? ([
            {
              section: "appearance",
              group: "settings.groups.motion",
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
        ] as RowDef[])
        : []),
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
        untitled: true,
        render: () => <AccountsControl />,
      },
      {
        section: "general",
        group: "settings.sections.sounds",
        title: t("settings.audio.sounds.title"),
        desc: t("settings.audio.sounds.desc"),
        keywords: "settings.audio.sounds.keywords",
        render: () => <Switch label={t("settings.audio.sounds.title")} checked={settings.sounds} onChange={(v) => update({ sounds: v })} />,
      },
      {
        section: "general",
        group: "settings.sections.sounds",
        title: t("settings.audio.volume.title"),
        desc: t("settings.audio.volume.desc"),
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
          <Button size="sm" onClick={() => void api.revealFolder("data").catch((e) => toast({ tone: "danger", title: t("settings.folder.openFailed"), body: errorText(e) }))}>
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
        status: <InUseNote kind="cache" />,
        render: () => <CleanupButton kind="cache" />,
      },
      {
        section: "storage",
        title: t("settings.rows.storage.temporary.title"),
        group: "settings.groups.cleanup",
        desc: t("settings.rows.storage.temporary.desc"),
        keywords: "settings.rows.storage.temporary.keywords",
        status: <InUseNote kind="temporary" />,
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
        title: t("settings.rows.troubleshooting.gameLogs.title"),
        desc: t("settings.rows.troubleshooting.gameLogs.desc"),
        keywords: "settings.rows.troubleshooting.gameLogs.keywords",
        render: () => <GameLogsButton />,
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
      // Development builds only (compiled out of releases), so it stays English and has no search words. A preview with a
      // release build number (?demo, the review captures) hides it too, so they show what players see.
      ...(import.meta.env.DEV && !store.info.build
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
    [settings, update, store.info, loginItem, toast, hasBackups, machineStartup, setMachineStartup, discordNote, notes, t, winterRow],
  );
  const languageRows = useMemo<RowDef[]>(
    () => [{ section: "general", group: "settings.sections.language", title: t("settings.language.title"), desc: t("settings.language.desc"), keywords: "settings.language.keywords", block: true, render: () => <LanguagePicker /> }],
    [t],
  );
  const all = [...rows, ...connectionRows, ...creatorLinkRows, ...languageRows, ...javaRows, ...syncRows, ...privacyRows, ...notificationRows];
  // Each section's cards in a set order (rows keep their order inside a card); sections without one keep the list's order.
  const rank = (r: RowDef) => {
    const order = CARD_ORDER[r.section];
    const at = order ? order.indexOf(r.group) : 0;
    return at < 0 ? (order?.length ?? 0) : at;
  };
  return all
    .map((r, i) => ({ r, i, rank: rank(r) }))
    .sort((a, b) => a.rank - b.rank || a.i - b.i)
    .map((x) => x.r);
}

/** The cards of a section top to bottom, by their heading (`undefined`: the section's own first card). */
const CARD_ORDER: Partial<Record<SectionId, (MessageKey | undefined)[]>> = {
  general: [undefined, "settings.sections.language", "settings.sections.sounds"],
  minecraft: [undefined, "settings.groups.playing", "ai.goal.performance"],
};

/** Troubleshooting → Game logs: every profile's logs and crash reports in one window. */
function GameLogsButton() {
  const t = useT();
  const [open, setOpen] = useState(false);
  return (
    <>
      <Button size="sm" onClick={() => setOpen(true)}>
        {t("settings.rows.troubleshooting.gameLogs.open")}
      </Button>
      <GameLogsDialog open={open} onClose={() => setOpen(false)} />
    </>
  );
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
  // The game's Add offline account (its account menu) opens the dialog here; without a Microsoft account the lock note says why.
  const canAddOffline = useRef(hasMicrosoft);
  canAddOffline.current = hasMicrosoft;
  useEffect(() => takeOfflineAdd(() => canAddOffline.current && setOfflineOpen(true)), []);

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
                  {t("settings.accounts.offline.badge")}
                </span>
              )}
            </strong>
            {/* The raw UUID stays out of the way: hover the kind to see it. */}
            {a.offline ? <span className="faint">{t("settings.accounts.offline.kind")}</span> : <span className="faint" title={dashedUuid(a.uuid)}>{t("settings.accounts.microsoftKind")}</span>}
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
        <Button variant="ghost" disabled={!hasMicrosoft} onClick={() => setOfflineOpen(true)}>
          {t("settings.accounts.offline.add")}
        </Button>
      </div>
      {!hasMicrosoft && (
        <p className="faint accounts-note">
          {t("settings.accounts.offline.locked")}
        </p>
      )}
      <OfflineAccountDialog open={offlineOpen} onClose={() => setOfflineOpen(false)} />
      {adding && (
        <button type="button" className="ob-link" onClick={() => void api.cancelSignIn()}>
          {t("settings.accounts.cancelSignIn")}
        </button>
      )}
      <RemoveAccountDialog account={removing} onClose={() => setRemoving(null)} />
    </div>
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
                // The app icon lives outside the settings too (the window and Flint's shortcuts): put it back now, not at the next start.
                if (settings.appIcon !== DEFAULT_SETTINGS.appIcon) void api.appIconSet(DEFAULT_SETTINGS.appIcon, DEFAULT_SETTINGS.theme).catch(() => {});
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
