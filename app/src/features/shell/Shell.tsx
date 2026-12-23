import { lazy, Suspense, useEffect, useMemo, useRef, useState, type ComponentType } from "react";
import { api, errorText, isOffline, releaseLabel, subscribe, type ImportResult, type Job, type Profile, type UpdateResult } from "../../lib/api";
import { isShownInPlace, resultSummary } from "../../lib/contentUpdates";
import { liveOutcome } from "../../lib/livePacks";
import { sessionSource } from "../../lib/contentSource";
import { prefetchLibrary } from "../../lib/libraryResults";
import { prefetchSkinProfile } from "../../lib/skinProfiles";
import { bytes } from "../../lib/format";
import { stageWord } from "../../lib/jobStage";
import { useT, type MessageKey } from "../../lib/i18n";
import { sidebarProfiles } from "../../lib/profileOrder";
import { useSettings } from "../../lib/settings";
import { jobActive, useStoreSelect } from "../../lib/store";
import { Button, IconButton, Progress, Spinner } from "../../ui/controls";
import { Icon, type IconName } from "../../ui/Icon";
import { FlintMark } from "../../ui/Logo";
import { PerfArea } from "../../lib/perf";
import { Menu, Popover, ToastRail, Tooltip, useToast } from "../../ui/overlays";
import { Avatar } from "../onboarding/steps";
import { Home } from "../home/Home";
import { ProfileIcon } from "../profiles/ProfileIcon";
import { usePinToggle } from "../profiles/usePinToggle";
import { WindowChrome } from "./WindowChrome";
import { SeasonExtras } from "../season/Season";
import { NotificationsBell } from "./NotificationsBell";
import { UpdateButton } from "./UpdateButton";
import { StatusChip } from "./StatusChip";
import { startUpdateChecks } from "../../lib/updater";
import { prefetchStore } from "../../lib/storePrefetch";
import { usePackOpenRequests } from "../../lib/flintpack";
import { outcome } from "../import/model";
import { importOnScreen } from "../import/useImportFlow";
import { requestOfflineAdd } from "../pages/accountsRequest";
import { FriendsBadge, FriendsProvider } from "../friends/FriendsProvider";
import { SignInWaitDialog } from "../signin/SignInHelp";
import { OfflineAccountDialog, RemoveAccountDialog } from "../accounts/AccountDialogs";

/**
 * A page loaded on demand. `preload` fetches it ahead of time; once loaded the page renders directly
 * instead of through lazy(), so a first visit never suspends (React holds a Suspense fallback on
 * screen for ~300 ms even when the code arrives a moment later).
 */
function pageChunk<P extends object>(load: () => Promise<{ default: ComponentType<P> }>) {
  let loaded: ComponentType<P> | null = null;
  const preload = () =>
    load().then((m) => {
      loaded = m.default;
      return m;
    });
  const Lazy = lazy(preload);
  const Page = (props: P) => {
    // Chosen once per visit: switching from Lazy to the loaded component later would remount the page.
    const [Component] = useState(() => loaded ?? Lazy);
    return <Component {...props} />;
  };
  return Object.assign(Page, { preload });
}

const LibraryPage = pageChunk(() => import("../library/LibraryPage"));
const SkinsPage = pageChunk(() => import("../pages/SkinsPage"));
const ProfilesPage = pageChunk(() => import("../profiles/ProfilesPage"));
const StorePage = pageChunk(() => import("../pages/StorePage"));
const SettingsPage = pageChunk(() => import("../pages/SettingsPage"));
const ImportPage = pageChunk(() => import("../pages/ImportPage"));
const FriendsPage = pageChunk(() => import("../friends/FriendsPage"));
const ServersPage = pageChunk(() => import("../servers/ServersPage"));
const NewsPage = pageChunk(() => import("../news/NewsPage"));
/** Fetched one after another once start-up has settled, in the order people usually open them. */
const PRELOAD = [ProfilesPage, LibraryPage, ServersPage, SettingsPage, FriendsPage, SkinsPage, StorePage, NewsPage];

export type Page = "play" | "servers" | "library" | "skins" | "profiles" | "friends" | "store" | "news" | "settings" | "import";
/** `param` carries page-specific targets: a settings section, a profile id, `profileId:tab`, or a friend to chat with. */
export type Navigate = (page: Page, param?: string) => void;

const NAV: { id: Page; label: MessageKey; icon: IconName }[] = [
  { id: "play", label: "shell.nav.play", icon: "play" },
  { id: "library", label: "shell.nav.library", icon: "library" },
  { id: "skins", label: "shell.nav.skins", icon: "shirt" },
  { id: "profiles", label: "shell.nav.profiles", icon: "layers" },
  { id: "servers", label: "shell.nav.servers", icon: "server" },
  { id: "friends", label: "shell.nav.friends", icon: "users" },
  { id: "store", label: "shell.nav.store", icon: "bag" },
  { id: "news", label: "shell.nav.news", icon: "news" },
  { id: "settings", label: "shell.nav.settings", icon: "gear" },
];

/** Pages that bring their own labelled sidebar (with a back arrow) in place of the rail. */
const isFocusPage = (page: Page) => page === "settings" || page === "store";

/** Import Profile: in the rail above Settings only when Settings → General shows it. No shortcut, so the others keep theirs. */
const IMPORT_ITEM: { id: Page; label: MessageKey; icon: IconName } = { id: "import", label: "shell.nav.import", icon: "import" };

/** A launcher import's job result (a `.flintpack` import is an "import" job too, with a single profile). */
const isImportResult = (result: unknown): result is ImportResult => Array.isArray((result as ImportResult | null)?.profiles);

export function Shell() {
  const t = useT();
  const info = useStoreSelect((s) => s.info);
  const { importInSidebar: showImport, friendsInSidebar: showFriends } = useSettings().settings;
  // Friends in the sidebar is the player's choice (Settings → General, off by default); its notifications still open it.
  const nav = showFriends ? NAV : NAV.filter((n) => n.id !== "friends");
  const [qaPage, qaParam] = (info.qaStartPage ?? "").split(/:(.*)/s);
  const [page, setPage] = useState<Page>(NAV.some((n) => n.id === qaPage) || (qaPage === "import" && showImport) ? (qaPage as Page) : "play");
  const [param, setParam] = useState<string | undefined>(qaParam || undefined);
  const [visit, setVisit] = useState(0);
  // The profile open on the Profiles page (it changes there without navigating), for the sidebar to mark.
  const [openProfile, setOpenProfile] = useState<string | null>(null);
  // Focus pages (Settings, Cosmetics) show their own sidebar instead of the rail; their back arrow returns here.
  const focus = isFocusPage(page);
  const [backTo, setBackTo] = useState<Page>("play");

  const navigate: Navigate = (next, nextParam) => {
    if (isFocusPage(next) && !isFocusPage(page)) setBackTo(page);
    setParam(nextParam);
    setPage(next);
    setVisit((v) => v + 1);
  };
  const goBack = () => navigate(isFocusPage(backTo) ? "play" : backTo);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (!(e.metaKey || e.ctrlKey) || e.altKey) return;
      const index = Number(e.key) - 1;
      if (index >= 0 && index < nav.length) {
        e.preventDefault();
        navigate(nav[index].id);
      }
      if (e.key === ",") {
        e.preventDefault();
        navigate("settings");
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  });

  // Import Profile turned off in Settings while its page is open: back to Home. Imported profiles are unaffected.
  useEffect(() => {
    if (page === "import" && !showImport) navigate("play");
  });

  // Quiet update checks: a few seconds after start-up, then every few hours (never blocks the launcher).
  useEffect(() => startUpdateChecks(), []);

  // A double-clicked .flintpack opens its import preview on Profiles.
  usePackOpenRequests(() => navigate("profiles"));

  // The game's account menu: Manage accounts and Add offline account open Settings → Accounts (gamelink showAccounts).
  useEffect(
    () =>
      subscribe<{ addOffline?: boolean }>("game-show-accounts", (asked) => {
        if (asked?.addOffline) requestOfflineAdd();
        navigate("settings", "accounts");
      }),
    [],
  );

  // The Store page's data and first pictures, once start-up has settled (lib/storePrefetch.ts): the page then opens
  // with its capes already there. Once per account per run; never for the QA identity (it has no Store).
  const storeAccount = useStoreSelect((s) => (s.activeAccount && !isOffline(s.activeAccount) ? s.activeAccount.uuid : null));
  const prefetched = useRef(new Set<string>());
  useEffect(() => {
    if (!storeAccount || prefetched.current.has(storeAccount)) return;
    const uuid = storeAccount;
    const timer = window.setTimeout(() => {
      prefetched.current.add(uuid);
      void prefetchStore(uuid).catch(() => {});
    }, 1500);
    return () => window.clearTimeout(timer);
  }, [storeAccount]);

  // The profile Play would start: the Library opens on it, so its first page is fetched ahead for it.
  const selected = useRef<{ gameVersion: string; loader: string } | null>(null);
  selected.current = useStoreSelect((s) => s.selected);
  const account = useRef<{ uuid: string; qa?: boolean; offline?: boolean } | null>(null);
  account.current = useStoreSelect((s) => s.activeAccount);

  useEffect(() => {
    let cancelled = false;
    const timer = window.setTimeout(async () => {
      // The Library's first page as it opens, fetched now: the first visit then shows results at once, not placeholders.
      void prefetchLibrary(sessionSource(), selected.current, api.librarySearch);
      // And the Skins page's capes (the account's Minecraft profile), without asking for the saved sign-in.
      void prefetchSkinProfile(account.current?.uuid ?? null, isOffline(account.current), api.skinProfile);
      for (const chunk of PRELOAD) {
        if (cancelled) return;
        // A failed fetch is retried by lazy() when the page is opened.
        await chunk.preload().catch(() => {});
      }
    }, 1500);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, []);

  return (
    <FriendsProvider navigate={navigate}>
      <div className={`shell page-${page} platform-${info.platform}${focus ? " is-focus" : ""}`}>
        <nav className="rail" aria-label={t("shell.nav.label")} hidden={focus}>
          <span className="rail-logo" title="Flint Client">
            <FlintMark size={30} />
          </span>
          {/* The pages, then Settings on its own at the foot of the rail, just above the version (app3 review P2-26). */}
          {[
            (showImport ? [...nav.slice(0, -1), IMPORT_ITEM] : nav).filter((item) => item.id !== "settings"),
            nav.filter((item) => item.id === "settings"),
          ].map((group, g) => (
            <ul key={g} className={g ? "rail-foot" : undefined}>
              {group.map((item) => {
                const i = nav.indexOf(item);
                const label = t(item.label);
                const shortcut = `${info.platform === "macos" ? "⌘" : "Ctrl+"}${i + 1}`;
                const button = (
                  <Tooltip label={i < 0 ? label : t("shell.nav.withShortcut", { label, shortcut })} side="right">
                    <button
                      type="button"
                      className={`rail-item ${page === item.id ? "is-active" : ""}`}
                      aria-current={page === item.id ? "page" : undefined}
                      aria-label={label}
                      onClick={() => navigate(item.id)}
                    >
                      <Icon name={item.icon} size={20} />
                      {item.id === "friends" && <FriendsBadge />}
                    </button>
                  </Tooltip>
                );
                return item.id === "profiles" ? (
                  <li key={item.id} className="rail-profiles">
                    <SidebarProfiles button={button} active={page === "profiles"} navigate={navigate} openId={page === "profiles" ? (openProfile ?? undefined) : undefined} />
                  </li>
                ) : (
                  <li key={item.id} className={item.id === "import" ? "rail-import" : undefined}>
                    {button}
                  </li>
                );
              })}
            </ul>
          ))}
          <span className="rail-version" title={`Flint Client ${releaseLabel(info)}`}>
            {info.version}
          </span>
        </nav>

        <PerfArea id="topbar">
          <header className="topbar" data-tauri-drag-region data-toast-bar>
            <SeasonExtras />
            <div className="topbar-fill" data-tauri-drag-region />
            {/* Toasts: one at a time, in the title bar just left of its chips and the bell (ui/overlays.tsx). Not a drag
                region; it is empty (no width) while no toast shows, so the bar drags as before. */}
            <ToastRail />
            {/* A page's own controls in the top bar's row (Cosmetics: the streak and its actions, 1.0.9 v2). */}
            <div className="topbar-page" id="topbar-page" />
            <JobsTray navigate={navigate} />
            <StatusChip onManageAccounts={() => navigate("settings", "accounts")} />
            <UpdateButton />
            <NotificationsBell navigate={navigate} />
            <AccountMenu onManage={() => navigate("settings", "accounts")} />
            <WindowChrome />
          </header>
        </PerfArea>

        <SignInWaitDialog />
        <main className="stage">
          {/* Home stays mounted so its wallpaper and 3D character survive tab switches; it pauses while hidden. */}
          <div className={`page page-home ${page === "play" ? "" : "is-parked"}`} aria-hidden={page !== "play"} inert={page !== "play"}>
            <PerfArea id="home">
              <Home navigate={navigate} active={page === "play"} />
            </PerfArea>
          </div>
          {page !== "play" && (
            <div className="page" key={`${page}-${visit}`}>
              <Suspense
                fallback={
                  <div className="page-loading">
                    <Spinner />
                  </div>
                }
              >
                <PerfArea id={page}>
                  {page === "servers" && <ServersPage navigate={navigate} />}
                  {page === "library" && <LibraryPage navigate={navigate} target={param} />}
                  {page === "skins" && <SkinsPage navigate={navigate} />}
                  {page === "profiles" && <ProfilesPage navigate={navigate} target={param} onOpenChange={setOpenProfile} />}
                  {page === "store" && <StorePage navigate={navigate} onBack={goBack} />}
                  {page === "settings" && <SettingsPage initialSection={param} onBack={goBack} />}
                  {page === "import" && <ImportPage navigate={navigate} />}
                  {page === "friends" && <FriendsPage navigate={navigate} target={param} />}
                  {page === "news" && <NewsPage navigate={navigate} target={param} />}
                </PerfArea>
              </Suspense>
            </div>
          )}
        </main>
      </div>
    </FriendsProvider>
  );
}

/**
 * Profiles in the sidebar, as one tile: the Profiles button, with the arrow in its lower edge that opens the player's
 * profiles inside the tile, under the arrow (pinned ones first, then the most played, five at most, then View more), each
 * as its icon. Open or closed is kept across restarts; Store and Settings move down while it is open.
 */
function SidebarProfiles({ button, active, navigate, openId }: { button: React.ReactNode; active: boolean; navigate: Navigate; openId?: string }) {
  const t = useT();
  const { settings, update } = useSettings();
  const profiles = useStoreSelect((s) => s.profiles);
  const open = settings.sidebarProfilesOpen;
  // As many as the rail has room for under its pages (about 650 px of them, 42 px a profile), so Settings at its foot
  // never has to scroll away: one at 720 px tall, five from about 900 px; the rest is behind View more.
  const [railRoom, setRailRoom] = useState(() => window.innerHeight);
  useEffect(() => {
    const onResize = () => setRailRoom(window.innerHeight);
    window.addEventListener("resize", onResize);
    return () => window.removeEventListener("resize", onResize);
  }, []);
  const limit = Math.floor((railRoom - 650) / 42);
  const { shown, more } = useMemo(() => sidebarProfiles(profiles, limit), [profiles, limit]);
  const has = profiles.length > 0;
  const toggleLabel = open ? t("shell.sidebar.hideProfiles") : t("shell.sidebar.showProfiles");
  // Right-click a profile: open it, or pin / unpin it (pinning also lives in its ••• menu).
  const pin = usePinToggle();
  const menuAnchor = useRef<HTMLButtonElement | null>(null);
  const [menuFor, setMenuFor] = useState<Profile | null>(null);
  return (
    <>
      <div className={`rail-combo ${active ? "is-active" : ""} ${has ? "has-toggle" : ""} ${has && open ? "is-open" : ""}`}>
        <div className="rail-combo-head">
          {button}
          {has && (
            <Tooltip label={toggleLabel} side="right">
              <button
                type="button"
                className="rail-combo-toggle"
                aria-expanded={open}
                aria-controls="rail-profile-list"
                aria-label={toggleLabel}
                onClick={() => update({ sidebarProfilesOpen: !open })}
              >
                <Icon name="chevronDown" size={13} />
              </button>
            </Tooltip>
          )}
        </div>
        {/* The profiles open inside the tile, under its arrow: the tile grows down around them. */}
        {has && (
          <div id="rail-profile-list" className={`rail-profile-list ${open ? "is-open" : ""}`} aria-hidden={!open} inert={!open}>
            <div className="rail-profile-inner">
              {shown.map((p, i) => (
                <Tooltip key={p.id} label={t(p.pinnedAt ? "shell.sidebar.profilePinned" : "shell.sidebar.profile", { name: p.name, version: p.gameVersion })} side="right">
                  <button
                    type="button"
                    className={`rail-profile ${p.id === openId ? "is-open-profile" : ""}`}
                    style={{ "--i": i } as React.CSSProperties}
                    aria-label={t("shell.sidebar.openProfile", { name: p.name })}
                    aria-haspopup="menu"
                    onClick={() => navigate("profiles", p.id)}
                    onContextMenu={(e) => {
                      e.preventDefault();
                      menuAnchor.current = e.currentTarget;
                      setMenuFor(p);
                    }}
                  >
                    <ProfileIcon profile={p} size={34} />
                    {p.pinnedAt ? <span className="rail-pin" aria-hidden /> : null}
                  </button>
                </Tooltip>
              ))}
              {more && (
                <Tooltip label={t("shell.sidebar.viewAll")} side="right">
                  <button
                    type="button"
                    className="rail-more"
                    style={{ "--i": shown.length } as React.CSSProperties}
                    aria-label={t("shell.sidebar.viewAll")}
                    onClick={() => navigate("profiles")}
                  >
                    <Icon name="more" size={16} />
                  </button>
                </Tooltip>
              )}
            </div>
          </div>
        )}
      </div>
      <Popover anchor={menuAnchor} open={!!menuFor} onClose={() => setMenuFor(null)} placement="right" label={menuFor?.name ?? t("shell.sidebar.menu.label")}>
        {menuFor && (
          <Menu
            onClose={() => setMenuFor(null)}
            items={[
              { type: "heading", label: menuFor.name },
              { label: t("shell.sidebar.menu.open"), icon: <Icon name="layers" size={15} />, onSelect: () => navigate("profiles", menuFor.id) },
              {
                label: menuFor.pinnedAt ? t("shell.sidebar.menu.unpin") : t("shell.sidebar.menu.pin"),
                icon: <Icon name="star" size={15} />,
                onSelect: () => pin(menuFor),
              },
            ]}
          />
        )}
      </Popover>
    </>
  );
}

function jobProgress(job: Job): number | null {
  if (job.state !== "running") return job.state === "done" ? 1 : null;
  if (job.bytesTotal) return Math.min(1, job.bytesDone / job.bytesTotal);
  if (job.itemsTotal) return Math.min(1, job.itemsDone / job.itemsTotal);
  return null;
}

function JobsTray({ navigate }: { navigate: Navigate }) {
  const t = useT();
  const store = useStoreSelect((s) => ({ jobs: s.jobs, dismissJob: s.dismissJob, clearFinishedJobs: s.clearFinishedJobs }));
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const anchor = useRef<HTMLButtonElement>(null);
  const seen = useRef(new Map<string, string>());
  const visible = store.jobs.filter((j) => j.kind !== "install" || j.title !== "Mods for your new profile");
  const active = visible.filter(jobActive);
  const finished = visible.length - active.length;

  useEffect(() => {
    for (const job of visible) {
      const previous = seen.current.get(job.id);
      seen.current.set(job.id, job.state);
      if (!previous || previous === job.state || isShownInPlace(job.id)) continue;
      // The Import Profile page showing this import says it itself.
      if (job.kind === "import" && importOnScreen(job.id)) continue;
      if (job.state === "done" && job.kind === "import" && isImportResult(job.result)) {
        const told = outcome(job.result, false);
        toast({
          background: true,
          tone: told.imported ? "success" : "danger",
          title: told.title,
          body: told.body,
          action: told.imported ? { label: t("shell.jobs.showInProfiles"), onClick: () => navigate("profiles") } : undefined,
        });
      } else if (job.state === "done") {
        const result = job.result as { installed?: string[]; mods?: number; path?: string; name?: string } | undefined;
        if (job.kind === "export" && result?.path) {
          const path = result.path;
          toast({
            background: true,
            tone: "success",
            title: t("shell.jobs.exported"),
            body: path.split(/[\\/]/).pop(),
            action: { label: t("common.showInFolder"), onClick: () => void api.packReveal(path).catch((e) => toast({ background: true, tone: "danger", title: t("shell.jobs.revealFailed"), body: errorText(e) })) },
          });
        } else if (job.kind === "install" && liveOutcome(result)) {
          // Packs that went into the running game (content/livepacks.rs): the game shows its own notice as they arrive.
          const names = result?.installed?.join(", ") ?? job.title;
          const told = liveOutcome(result);
          toast({
            background: true,
            tone: "success",
            title: t("shell.jobs.liveTitle"),
            body:
              told === "nextStart"
                ? t("shell.jobs.liveNextStart", { names })
                : told === "on"
                  ? t("shell.jobs.liveOn", { names })
                  : told === "datapack"
                    ? t("shell.jobs.liveDatapack", { names })
                    : t("shell.jobs.liveListed", { names }),
          });
        } else if (job.kind === "update" && result && "updated" in result) {
          // Some items may not have gone through; the summary says so instead of a plain "Updated".
          toast({ ...resultSummary(result as UpdateResult), background: true });
        } else if (job.kind === "import") {
          const body = result?.name ? t("shell.jobs.importedBody", { name: result.name }) : t("shell.jobs.importedBodyUnnamed");
          toast({ background: true, tone: "success", title: t("shell.jobs.imported"), body });
        } else {
          toast({
            background: true,
            tone: "success",
            title: job.kind === "modpack" ? t("shell.jobs.modpackReady") : job.kind === "update" ? t("shell.jobs.updated") : t("shell.jobs.installed"),
            // The backend titles a modpack job "Installing <name>" (in English).
            body: job.kind === "modpack" ? t("shell.jobs.modpackReadyBody", { name: job.title.replace(/^Installing /, "") }) : result?.installed?.join(", ") ?? job.title,
          });
        }
      } else if (job.state === "failed") {
        toast({ background: true, tone: "danger", title: t("shell.jobs.failed", { title: job.title }), body: job.message ?? undefined });
      }
    }
  }, [visible, toast, t]);

  if (visible.length === 0) return null;
  const lead = active[0];
  const chipText = active.length ? (active.length === 1 ? stageWord(lead.stage, t.locale, t) : t("shell.jobs.tasks", { count: active.length })) : t("shell.jobs.title");
  return (
    <>
      <button
        ref={anchor}
        type="button"
        className={`jobs-chip ${active.length ? "is-active" : ""}`}
        // Its words may give way to the toast rail (icon only): the name stays.
        aria-label={chipText}
        aria-haspopup="dialog"
        aria-expanded={open}
        onClick={() => setOpen((o) => !o)}
      >
        {active.length ? <Spinner size={14} /> : <Icon name="download" size={15} />}
        <span className="jobs-chip-label">{chipText}</span>
      </button>
      <Popover anchor={anchor} open={open} onClose={() => setOpen(false)} placement="bottom-end" label={t("shell.jobs.title")} className="jobs-pop">
        <header className="jobs-head">
          <span className="jobs-head-text">
            <strong>{t("shell.jobs.title")}</strong>
            <span className="faint">{t("shell.jobs.verified")}</span>
          </span>
          {/* The history only: installed files stay where they are. What is still working stays listed. */}
          {finished > 0 && (
            <Button size="sm" variant="ghost" className="jobs-clear" title={t("shell.jobs.clearAllHint")} onClick={store.clearFinishedJobs}>
              {t("shell.jobs.clearAll")}
            </Button>
          )}
        </header>
        <ul className="jobs-list">
          {visible
            .slice()
            .reverse()
            .map((job) => {
              const progress = jobProgress(job);
              return (
                <li key={job.id} className={`job job-${job.state}`}>
                  <div className="job-top">
                    <strong title={job.title}>{job.title}</strong>
                    {jobActive(job) ? (
                      <IconButton icon="x" size="sm" label={t("common.cancel")} onClick={() => void api.cancelJob(job.id).catch((e) => toast({ tone: "danger", title: t("shell.jobs.cancelFailed"), body: errorText(e) }))} />
                    ) : (
                      <IconButton icon="x" size="sm" label={t("common.dismiss")} onClick={() => store.dismissJob(job.id)} />
                    )}
                  </div>
                  <span className={`job-stage ${job.state === "failed" ? "is-danger" : ""}`}>
                    {job.state === "failed"
                      ? job.message
                      : job.state === "cancelled"
                        ? job.message ?? t("shell.jobs.cancelled")
                        : job.state === "running" && job.bytesTotal
                          ? t("shell.jobs.stageWithBytes", { stage: job.stage, done: bytes(job.bytesDone), total: bytes(job.bytesTotal) })
                          : job.stage}
                  </span>
                  {jobActive(job) && <Progress value={progress} label={job.title} />}
                  {job.state === "done" && job.kind === "export" && typeof (job.result as { path?: unknown } | null)?.path === "string" && (
                    <button type="button" className="job-link" onClick={() => void api.packReveal((job.result as { path: string }).path).catch((e) => toast({ tone: "danger", title: t("shell.jobs.revealFailed"), body: errorText(e) }))}>
                      {t("common.showInFolder")}
                    </button>
                  )}
                  {!jobActive(job) && isImportResult(job.result) && job.result.profiles.some((p) => p.state === "done") && (
                    <button
                      type="button"
                      className="job-link"
                      onClick={() => {
                        setOpen(false);
                        navigate("profiles");
                      }}
                    >
                      {t("shell.jobs.showInProfiles")}
                    </button>
                  )}
                  {job.state === "done" && job.kind !== "export" && job.profileId && (
                    <button
                      type="button"
                      className="job-link"
                      onClick={() => {
                        setOpen(false);
                        navigate("profiles", `${job.profileId}:content`);
                      }}
                    >
                      {t("shell.jobs.openProfile")}
                    </button>
                  )}
                </li>
              );
            })}
        </ul>
      </Popover>
    </>
  );
}

/**
 * The account switcher: every Minecraft account with what it is (Microsoft or offline) and which one is active, Use to
 * switch, then add a Microsoft account (the browser sign-in; its waiting dialog shows on its own), add an offline account
 * (once a Microsoft account is signed in), Manage accounts, and sign out (or remove) the active account. `placement` lets
 * the chip live in the top bar (opens down) or at the foot of the sidebar (opens up).
 */
function AccountMenu({ onManage, placement = "bottom-end" }: { onManage: () => void; placement?: "bottom-end" | "top-start" }) {
  const t = useT();
  const store = useStoreSelect((s) => ({ accounts: s.accounts, activeAccount: s.activeAccount, reloadAccounts: s.reloadAccounts, switchAccount: s.switchAccount }));
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [adding, setAdding] = useState(false);
  const [offlineOpen, setOfflineOpen] = useState(false);
  const [removing, setRemoving] = useState<typeof store.activeAccount>(null);
  const anchor = useRef<HTMLButtonElement>(null);
  const account = store.activeAccount;
  // Offline accounts open once a Microsoft account (one that owns Minecraft) is signed in to Flint.
  const hasMicrosoft = store.accounts.some((a) => !isOffline(a));

  // An account added from a game's main menu (Flint ran the sign-in for it), or one a game's main menu signed out.
  useEffect(
    () =>
      subscribe<{ added: string | null; removed?: string | null }>("accounts-changed", (e) => {
        if (e.added) toast({ background: true, tone: "success", title: t("shell.account.signedInAs", { name: e.added }), body: t("shell.account.addedInGame") });
        if (e.removed) toast({ background: true, tone: "neutral", title: t("shell.account.signedOut", { name: e.removed }), body: t("shell.account.removedInGame") });
      }),
    [toast, t],
  );

  const add = async () => {
    setAdding(true);
    try {
      const added = await api.signIn();
      await store.reloadAccounts();
      toast({ tone: "success", title: t("shell.account.signedInAs", { name: added.username }) });
    } catch (e) {
      toast({ tone: "danger", title: t("shell.account.signInFailed"), body: errorText(e) });
    } finally {
      setAdding(false);
    }
  };

  return (
    <>
      <button ref={anchor} type="button" className="account-chip" aria-label={account?.username ?? t("shell.account.notSignedIn")} aria-haspopup="menu" aria-expanded={open} onClick={() => setOpen((o) => !o)}>
        <Avatar account={account} size={26} />
        <span className="account-name">{account?.username ?? t("shell.account.notSignedIn")}</span>
        {account?.offline && (
          <span className="account-chip-offline" title={t("shell.account.offlineAccount")} aria-label={t("shell.account.offlineAccount")}>
            <Icon name="wifiOff" size={12} />
          </span>
        )}
        <Icon name="chevronDown" size={14} />
      </button>
      <Popover anchor={anchor} open={open} onClose={() => setOpen(false)} placement={placement} label={t("shell.account.menuLabel")} className="account-pop am-pop">
        <Menu
          onClose={() => setOpen(false)}
          items={[
            { type: "heading", label: t("shell.account.heading") },
            ...store.accounts.map((a) => {
              const active = a.uuid === account?.uuid;
              return {
                label: (
                  <span className="am-account">
                    <Avatar account={a} size={32} />
                    <span className="am-account-text">
                      <strong>
                        {a.username}
                        {a.qa && <span className="faint"> · QA</span>}
                      </strong>
                      <span>
                        {active
                          ? a.offline
                            ? t("shell.account.activeOffline")
                            : t("shell.account.activeMicrosoft")
                          : a.offline
                            ? t("shell.account.offlineAccount")
                            : t("shell.account.kindMicrosoft")}
                      </span>
                    </span>
                  </span>
                ),
                hint: active ? undefined : <span className="am-use">{t("settings.accounts.use")}</span>,
                active,
                onSelect: () => {
                  if (!active) void store.switchAccount(a.uuid);
                },
              };
            }),
            { type: "separator" },
            { label: t("settings.accounts.add"), icon: <Icon name="microsoft" size={15} />, disabled: adding, onSelect: () => void add() },
            { label: t("settings.accounts.offline.add"), icon: <Icon name="wifiOff" size={15} />, disabled: !hasMicrosoft, onSelect: () => setOfflineOpen(true) },
            { type: "separator" },
            { label: t("shell.account.manage"), icon: <Icon name="gear" size={15} />, onSelect: onManage },
            ...(account
              ? [
                  {
                    label: account.offline ? t("settings.accounts.offline.remove", { name: account.username }) : t("settings.accounts.signOut", { name: account.username }),
                    icon: <Icon name={account.offline ? "trash" : "logout"} size={15} />,
                    onSelect: () => setRemoving(account),
                  },
                ]
              : []),
          ]}
        />
      </Popover>
      <OfflineAccountDialog open={offlineOpen} onClose={() => setOfflineOpen(false)} />
      <RemoveAccountDialog account={removing} onClose={() => setRemoving(null)} />
    </>
  );
}
