import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import meritStar from "../../assets/brand/merit-star-23.png";
import meritStar2x from "../../assets/brand/merit-star-46.png";
import meritStar3x from "../../assets/brand/merit-star-69.png";
import wallpaper from "../../assets/wallpapers/26_3.jpg";
import { api, errorText, type Account } from "../../lib/api";
import { storeItemLink, storeLink } from "../../lib/storeLinks";
import { capeNoticeKey, type CapeConflict } from "../../lib/capeConflict";
import { NO_CAPE, type ShownCape } from "../../lib/capeSource";
import { joinRewards } from "../../lib/community";
import { useDisplayedCape } from "../../lib/displayedCape";
import { createEquipQueue, type EquipQueue, type Pick } from "../../lib/equipQueue";
import { useT } from "../../lib/i18n";
import { useSettings } from "../../lib/settings";
import { useStore, useStoreSelect } from "../../lib/store";
import { meritShown, storePhase, withEquipped, wornIn, type MeritShown } from "../../lib/storePage";
import {
  formatStoreMerit,
  isOlderView,
  meritText,
  storeFeed,
  storeHost,
  updatedText,
  viewFor,
  type StoreInfo,
  type StoreSlot,
  type StoreView,
} from "../../lib/storeSync";
import { Button, Callout, EmptyState, Spinner } from "../../ui/controls";
import { Icon, type IconName } from "../../ui/Icon";
import { FlintMark } from "../../ui/Logo";
import { Menu, Popover, Tooltip, useToast, type MenuItem } from "../../ui/overlays";
import type { Navigate } from "../shell/Shell";
import { CapeConflictDialog } from "../store/CapeConflictDialog";
import { StoreActivityPanel, type Activity, type ActivityTab } from "../store/StoreActivity";
import { StoreApproveDialog } from "../store/StoreApprove";
import { SupportCreator } from "../store/SupportCreator";
import { useItemCape } from "../store/storeCape";
import { useCommunity } from "../store/useCommunity";
import type { Wearing } from "../store/wearing";
import { createWheelSaver, wheelOf, type WheelEdit } from "../../lib/wardrobe";
import { kindOf } from "../../lib/cosmeticTypes";
import { keptStoreInfo, lastViews, preloadStore, storeDataWarm, storeInfo, storeInventoryQuiet } from "../wardrobe/useStoreData";
import { Wardrobe } from "../wardrobe/Wardrobe";

/**
 * The Flint Store for the active Minecraft account, laid out as a wardrobe: one header (the page's name, the Merit
 * balance, orders, opening the Store website and a menu for the rest), then the character in 3D beside the account's
 * items, one slot at a time. Orders and Merit history open in a side panel; approving a Store sign-in in a browser is in
 * the menu. Everything shown is the Store's answer (src-tauri/src/store); while the Store can't be reached the last answer
 * is shown as out of date and nothing can be changed. The page's rules are in lib/storePage.ts; its parts in
 * features/store.
 */
export default function StorePage({ navigate }: { navigate: Navigate }) {
  const t = useT();
  const account = useStoreSelect((s) => s.activeAccount);
  const [info, setInfo] = useState<StoreInfo | null>(keptStoreInfo);
  useEffect(() => {
    void storeInfo().then(setInfo).catch(() => {});
  }, []);
  // A development or isolated test run: its sign-ins, codes and items are that Store's, not the live one's.
  const test = !!info && !info.production;

  return (
    <div className="page-body store-page">
      {!account ? (
        <>
          <StoreHeader test={test} />
          <StoreHero icon="user" title={t("store.noAccount.title")} body={t("store.noAccount.body")}>
            <Button variant="primary" onClick={() => navigate("settings", "accounts")}>
              {t("store.noAccount.manageAccounts")}
            </Button>
          </StoreHero>
        </>
      ) : account.offline ? (
        <>
          <StoreHeader test={test} />
          <StoreHero icon="wifiOff" title={t("store.offlineAccount.title")} body={t("store.offlineAccount.body", { name: account.username })}>
            <Button variant="primary" onClick={() => navigate("settings", "accounts")}>
              {t("store.offlineAccount.switch")}
            </Button>
          </StoreHero>
        </>
      ) : account.qa ? (
        <>
          <StoreHeader test={test} />
          <StoreHero icon="lock" title={t("store.testIdentity.title")} body={t("store.testIdentity.body")} />
        </>
      ) : (
        // A new account is a new page: nothing of the previous account's Store page carries over, not even for a frame.
        <StoreAccount key={account.uuid} account={account} info={info} test={test} navigate={navigate} />
      )}
    </div>
  );
}

/** Re-renders every `ms` so "Updated 4 min ago" stays true. */
function useNow(ms: number): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), ms);
    return () => window.clearInterval(timer);
  }, [ms]);
  return now;
}

/** The page's name, marked when Flint is connected to a test Store, and the actions on the right. */
function StoreHeader({ test, children }: { test: boolean; children?: ReactNode }) {
  const t = useT();
  return (
    <header className="store-head">
      <div className="store-head-text">
        <div className="store-head-title">
          <h1>{t("store.title")}</h1>
          {test && (
            <Tooltip label={t("store.chip.testStoreTip")} side="bottom">
              <span className="store-test-chip" tabIndex={0}>
                {t("store.chip.testStore")}
              </span>
            </Tooltip>
          )}
        </div>
        <p className="muted">{t("store.subtitle")}</p>
      </div>
      {children && <div className="store-head-actions">{children}</div>}
    </header>
  );
}

const PERKS: { icon: IconName; label: "store.signIn.perkWear" | "store.signIn.perkMerit" | "store.signIn.perkApprove" }[] = [
  { icon: "shirt", label: "store.signIn.perkWear" },
  { icon: "star", label: "store.signIn.perkMerit" },
  { icon: "link", label: "store.signIn.perkApprove" },
];

/** The page while there's nothing of the account's to show: what is going on, and the one thing to do about it. */
function StoreHero({
  title,
  body,
  children,
  icon,
  note,
  perks = false,
}: {
  title: string;
  body?: string;
  children?: ReactNode;
  icon?: IconName;
  note?: ReactNode;
  perks?: boolean;
}) {
  const t = useT();
  return (
    <section className={`store-hero ${icon === "alert" || icon === "wifiOff" || icon === "lock" ? "is-problem" : ""}`} aria-labelledby="store-hero-title">
      <div className="store-hero-content">
        <span className="store-hero-mark" aria-hidden>
          {icon ? <Icon name={icon} size={22} /> : <FlintMark size={26} />}
        </span>
        <h2 id="store-hero-title">{title}</h2>
        {body && <p className="store-hero-body">{body}</p>}
        {perks && (
          <ul className="store-hero-perks">
            {PERKS.map((perk) => (
              <li key={perk.label}>
                <Icon name={perk.icon} size={15} />
                {t(perk.label)}
              </li>
            ))}
          </ul>
        )}
        {children && <div className="store-hero-actions">{children}</div>}
        {note}
      </div>
      <div className="store-hero-art" aria-hidden>
        <img src={wallpaper} alt="" />
      </div>
    </section>
  );
}

type ActivityState = { data: Activity | null; at: number | null; loading: boolean; error: string | null };
const NO_ACTIVITY: ActivityState = { data: null, at: null, loading: false, error: null };

/**
 * The last answers per account, so the page opened again shows them at once (and asks again quietly) instead of a
 * skeleton and a cascade of late parts. The inventory view (`lastViews`, useStoreData.ts) is also kept across runs;
 * orders and Merit movements never are.
 */
const lastActivity = new Map<string, ActivityState>();
/** A cold start waits at most this long for the catalog, Home, creators and wallet before showing the page once. */
const COLD_WAIT_MS = 1500;
/** Whether the page opens on the account's own cosmetics (Wardrobe.tsx's first mode). */
const opensOnOwned = (view: StoreView | null) => !!view?.inventory?.owned.some((o) => kindOf(o.kind));

function StoreAccount({ account, info, test, navigate }: { account: Account; info: StoreInfo | null; test: boolean; navigate: Navigate }) {
  const t = useT();
  const toast = useToast();
  const { motionOk } = useSettings();
  const uuid = account.uuid;
  const skin = useStoreSelect((s) => s.skins[uuid] ?? null);
  const [view, setView] = useState<StoreView | null>(() => lastViews.get(uuid) ?? null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [pending, setPending] = useState<Wearing>(null);
  /** Every slot's pick on its way (an outfit's several), shown on the inventory together. */
  const [picks, setPicks] = useState<Pick[]>([]);
  /** The answer shown, for the equip queue and the version check (state is a render behind). One kept from an earlier
   * run is only a first frame: never a reason to turn this run's answer down as older. */
  const shownView = useRef<StoreView | null>(lastViews.ofThisRun(uuid) ? view : null);
  /** What is worn and on the wheel until this run's first answer: the shown copy, even one from an earlier run (an
   *  unequip compared with nothing was dropped as "already off", and a wheel edit built on an empty wheel cleared it). */
  const firstView = useRef<StoreView | null>(view);
  const basis = () => shownView.current ?? firstView.current;
  const [wearError, setWearError] = useState<{ slot: StoreSlot; text: string } | null>(null);
  const refreshSkin = useStore().refreshSkin;
  const [activity, setActivity] = useState<ActivityState>(() => lastActivity.get(uuid) ?? NO_ACTIVITY);
  // A cold start (nothing kept from an earlier visit) holds one skeleton until the parts are in, so nothing pops in after.
  const [holding, setHolding] = useState(() => !(lastViews.has(uuid) && storeDataWarm()));
  useEffect(() => {
    let live = true;
    const timer = window.setTimeout(() => live && setHolding(false), COLD_WAIT_MS);
    void preloadStore().then(() => live && activityReady.current && setHolding(false));
    return () => {
      live = false;
      window.clearTimeout(timer);
    };
  }, []);
  const activityReady = useRef(!!lastActivity.get(uuid)?.data);
  useEffect(() => {
    if (activity.data) {
      lastActivity.set(uuid, { ...activity, loading: false });
      if (!activityReady.current) {
        activityReady.current = true;
        // The page opens on the account's own cosmetics when it owns any (Wardrobe.tsx): the catalog, Store Home and
        // creators are the Store tab's, so they don't hold that first view.
        if (storeDataWarm() || opensOnOwned(shownView.current)) setHolding(false);
      }
    }
  }, [activity, uuid]);
  const [activityRun, setActivityRun] = useState(0);
  const [panel, setPanel] = useState<ActivityTab | null>(null);
  const [approving, setApproving] = useState(false);
  /** Profiles where a cape mod can hide the cape just put on (shown once per visit for the same mods in the same profiles). */
  const [capeConflicts, setCapeConflicts] = useState<CapeConflict[] | null>(null);
  const noticed = useRef(new Set<string>());
  const now = useNow(30_000);
  const storeUrl = view?.storeUrl ?? info?.storeUrl ?? "https://store.flintclient.com";
  const host = storeHost(storeUrl);
  const phase = storePhase({ account, view, loadError });

  /** Shows an answer only if it is for this account, and not older than the one shown (by the Store's inventory version). */
  const show = useCallback(
    (next: StoreView) => {
      const mine = viewFor(uuid, next);
      if (mine && !isOlderView(mine, shownView.current)) {
        shownView.current = mine;
        lastViews.set(uuid, mine);
        setView(mine);
        setLoadError(null);
      }
    },
    [uuid],
  );

  const reload = useCallback(
    async (interactive = false) => {
      try {
        // A quiet reload shares the idle prefetch's call when it is still on its way (useStoreData.ts).
        show(await (interactive ? api.storeInventory(uuid, true) : storeInventoryQuiet(uuid)));
      } catch (e) {
        setLoadError(errorText(e));
      }
    },
    [uuid, show],
  );

  useEffect(() => {
    void reload(false);
  }, [reload]);

  // Every Store answer the launcher gets for this account, wherever it was asked for: the change feed's reloads
  // (lib/capeSource.ts polls it for every account shown, this page's included), a game's equips, other pages.
  useEffect(() => storeFeed.listen((event) => event.kind === "view" && show(event.view)), [show]);

  // Orders and Merit movements: with the page, again when the inventory's version changes (a purchase, a refund) and on
  // Refresh. Only while the Store answers; they're never cached.
  const version = view?.inventory?.version ?? null;
  const live = phase === "ready";
  useEffect(() => {
    if (!live) return;
    let cancelled = false;
    setActivity((a) => (a.loading ? a : { ...a, loading: true }));
    Promise.all([api.storeWallet(uuid), api.storeOrders(uuid)]).then(
      ([wallet, orders]) => !cancelled && setActivity({ data: { wallet, orders }, at: Date.now(), loading: false, error: null }),
      (e) => !cancelled && setActivity((a) => ({ ...a, loading: false, error: errorText(e) })),
    );
    return () => {
      cancelled = true;
    };
  }, [uuid, live, version, activityRun]);

  const run = async (key: string, work: () => Promise<void>) => {
    setBusy(key);
    try {
      await work();
    } finally {
      setBusy(null);
    }
  };

  const signIn = () =>
    run("sign-in", async () => {
      try {
        show(await api.storeSignIn(uuid));
      } catch (e) {
        toast({ tone: "danger", title: t("store.signIn.failed"), body: errorText(e) });
      }
    });

  const signOut = () =>
    run("sign-out", async () => {
      try {
        await api.storeSignOut(uuid);
        lastViews.delete(uuid);
        lastActivity.delete(uuid);
        setActivity(NO_ACTIVITY);
        setPanel(null);
        await reload(false);
        toast({ tone: "neutral", title: t("store.signOut.done", { name: account.username }), body: t("store.signOut.doneBody") });
      } catch (e) {
        toast({ tone: "danger", title: t("store.signOut.failed"), body: errorText(e) });
      }
    });

  const refresh = () =>
    run("refresh", async () => {
      await reload(true);
      setActivityRun((n) => n + 1);
    });

  /**
   * Shown at once; the Store's answer then replaces it, or the previous state comes back with the reason. Picks made while
   * the Store answers replace each other, and only the last is sent (lib/equipQueue.ts): the latest pick wins. A cape put on
   * is the account's everywhere, but a mod that shows its own capes can hide it in its profile: once worn, a small notice
   * names those mods and profiles (lib/capeConflict.ts).
   */
  const settled = useRef<(pick: Pick, error: unknown | null) => void>(() => {});
  settled.current = (pick, error) => {
    if (error !== null) {
      const text = errorText(error);
      setWearError({ slot: pick.slot, text });
      toast({ tone: "danger", title: pick.cosmeticId ? t("store.wear.failed") : t("store.wear.takeOffFailed"), body: text });
      // What the Store says now (the shown answer is its last; this asks again in case it changed meanwhile).
      void reload(false);
      return;
    }
    if (pick.slot !== "cape" || !pick.cosmeticId) return;
    void api
      .capeModConflicts()
      .catch((): CapeConflict[] => [])
      .then((found) => {
        const key = capeNoticeKey(found);
        if (found.length && !noticed.current.has(key)) {
          noticed.current.add(key);
          setCapeConflicts(found);
        }
      });
  };
  const queue = useRef<EquipQueue | null>(null);
  if (!queue.current) {
    queue.current = createEquipQueue<StoreView>({
      send: (slot, cosmeticId) => api.storeEquip(uuid, slot, cosmeticId),
      worn: (slot) => basis()?.inventory?.equipped[slot] ?? null,
      answered: (answer) => show(answer),
      changed: (next) => {
        setPending(next);
        setPicks(queue.current?.pendingAll() ?? (next ? [next] : []));
      },
      settled: (pick, error) => settled.current(pick, error),
    });
  }
  /** The emote wheel: the Store decides; a refusal is said in a toast and the Store's wheel stays shown. Edits go out one
   *  save at a time, each on top of the one before (lib/wardrobe.ts `createWheelSaver`). */
  const wheelSaver = useRef<((edit: WheelEdit) => Promise<void>) | null>(null);
  if (!wheelSaver.current) {
    wheelSaver.current = createWheelSaver(
      () => wheelOf(basis()?.inventory),
      async (wheel) => {
        try {
          show(await api.storeSetEmotes(uuid, wheel));
        } catch (e) {
          toast({ tone: "danger", title: t("wardrobe.emotes.failed"), body: errorText(e) });
          void reload(false);
        }
      },
    );
  }
  const wear = (slot: StoreSlot, cosmeticId: string | null) => {
    setWearError(null);
    queue.current?.pick(slot, cosmeticId);
  };

  // A kind opens the Store's catalog for it (/cosmetics/?kind=wings), the page a shared link previews; none, the Store's home.
  const openStore = (kind?: string, slug?: string) =>
    void api
      .openExternal(slug ? storeItemLink(storeUrl, slug, kind) : storeLink(storeUrl, kind))
      .catch((e) => toast({ tone: "danger", title: t("store.openFailed"), body: errorText(e) }));

  // Every pick still on its way, not only the last: an outfit's other slots used to snap back until their answers came.
  const inventory = view?.inventory ? picks.reduce((inv, p) => withEquipped(inv, p.slot, p.cosmeticId), view.inventory) : null;
  // Community Rewards: the Store's public list joined with this account's standing (nothing at all from a Store without it).
  const community = useCommunity(uuid, live, version, reload);
  const cards = useMemo(() => joinRewards(community.catalog, community.rewards, inventory), [community.catalog, community.rewards, inventory]);
  const openInvite = (url: string) => void api.storeOpenDiscordInvite(url).catch((e) => toast({ tone: "danger", title: t("store.rewards.inviteFailed"), body: errorText(e) }));
  // The cape this account shows: the launcher-wide rule (lib/displayedCape.ts), as Home and the Skins page show it.
  const displayed = useDisplayedCape(uuid);
  // This page's inventory (with a wear on its way) is ahead of it for a moment after each wear: until they agree, the
  // stage shows the page's choice, so a cape never goes back to the previous one while the Store's answer travels.
  const wornItem = wornIn(inventory, "cape");
  const wornFlint = wornItem?.asset ? wornItem : null;
  const wornCape = useItemCape(uuid, wornFlint, motionOk);
  const minecraftCape = skin?.capeUrl ?? null;
  const worn = useMemo<ShownCape<ImageBitmap>>(() => {
    const agrees = wornFlint ? displayed.source === "flint" && displayed.cosmeticId === wornFlint.cosmeticId : displayed.source !== "flint";
    if (agrees) return displayed;
    if (wornFlint) return wornCape ?? displayed;
    return minecraftCape ? { source: "minecraft", url: minecraftCape } : NO_CAPE;
  }, [displayed, wornFlint, wornCape, minecraftCape]);
  const merit = meritShown(view, activity.data ? { balance: activity.data.wallet.balance, at: activity.at ?? 0 } : null);

  if (phase === "loading" || (holding && (phase === "ready" || phase === "offline"))) return <StoreSkeleton test={test} />;
  if (phase === "error")
    return (
      <>
        <StoreHeader test={test} />
        <StoreHero icon="alert" title={t("store.load.failed")} body={loadError ?? undefined}>
          <Button variant="primary" icon="refresh" onClick={() => void reload(true)}>
            {t("common.tryAgain")}
          </Button>
        </StoreHero>
      </>
    );
  if (phase === "locked" || phase === "signedOut") {
    const locked = phase === "locked";
    return (
      <>
        <StoreHeader test={test} />
        <StoreHero
          icon={locked ? "lock" : undefined}
          perks={!locked}
          title={locked ? t("store.signIn.lockedTitle") : t("store.signIn.title", { name: account.username })}
          body={locked ? (view?.problem ?? undefined) : undefined}
          note={
            !locked && (
              <>
                {view?.problem && (
                  <p className="store-hero-note" role="status">
                    <Icon name="info" size={14} /> {view.problem}
                  </p>
                )}
                <p className="store-hero-trust">
                  <Icon name="lock" size={13} />
                  {t("store.signIn.body")}
                </p>
              </>
            )
          }
        >
          {locked ? (
            <Button variant="primary" onClick={() => void reload(true)}>
              {t("common.tryAgain")}
            </Button>
          ) : (
            <Button variant="primary" size="lg" icon="bag" loading={busy === "sign-in"} onClick={() => void signIn()}>
              {t("store.signIn.button")}
            </Button>
          )}
          <Button variant="ghost" size={locked ? "md" : "lg"} iconRight="external" onClick={() => openStore()}>
            {t("store.summary.openStore")}
          </Button>
        </StoreHero>
      </>
    );
  }

  const offline = phase !== "ready";
  const menu: MenuItem[] = [
    { label: t("store.approve.title"), icon: <Icon name="link" size={16} />, disabled: offline, onSelect: () => setApproving(true) },
    { label: t("store.summary.refresh"), icon: <Icon name="refresh" size={16} />, onSelect: () => void refresh() },
    { type: "separator" },
    { label: t("store.summary.signOut"), icon: <Icon name="logout" size={16} />, onSelect: () => void signOut() },
  ];
  const header = (
    <StoreHeader test={test}>
      {merit.balance !== null && <MeritPill merit={merit} onOpen={() => setPanel("merit")} />}
      <SupportCreator />
      <Button variant="secondary" icon="history" onClick={() => setPanel("orders")}>
        {t("store.activity.orders")}
      </Button>
      <Button variant="primary" iconRight="external" onClick={() => openStore()}>
        {t("store.summary.openStore")}
      </Button>
      <MoreMenu items={menu} busy={busy === "refresh" || busy === "sign-out"} />
    </StoreHeader>
  );
  const overlays = (
    <>
      <StoreActivityPanel
        tab={panel}
        onTab={setPanel}
        onClose={() => setPanel(null)}
        data={activity.data}
        loading={activity.loading}
        error={activity.error}
        offline={offline}
        onRetry={() => setActivityRun((n) => n + 1)}
      />
      <StoreApproveDialog open={approving} onClose={() => setApproving(false)} uuid={uuid} name={account.username} host={host} disabled={offline} />
      <CapeConflictDialog conflicts={capeConflicts} onClose={() => setCapeConflicts(null)} />
    </>
  );

  if (phase === "unreachable")
    return (
      <>
        {header}
        <StoreHero icon="wifiOff" title={t("store.unreachable.title")} body={t("store.unreachable.body")}>
          <Button variant="primary" icon="refresh" loading={busy === "refresh"} onClick={() => void refresh()}>
            {t("common.tryAgain")}
          </Button>
        </StoreHero>
        {overlays}
      </>
    );

  const setEmotes = (edit: WheelEdit) => wheelSaver.current!(edit);

  return (
    <>
      {header}

      {offline && (
        <Callout
          tone="warn"
          icon="wifiOff"
          title={t("store.offline.title")}
          live
          className="store-offline"
          action={
            <Button size="sm" icon="refresh" loading={busy === "refresh"} onClick={() => void refresh()}>
              {t("common.tryAgain")}
            </Button>
          }
        >
          {t("store.offline.readOnly", { updated: updatedText(view?.fetchedAt, now) })}
        </Callout>
      )}

      {inventory ? (
        <Wardrobe
          account={account}
          skin={{ dataUrl: skin?.dataUrl ?? null, model: skin?.model ?? account.skinModel ?? "classic" }}
          inventory={inventory}
          pending={pending}
          error={wearError}
          readOnly={offline}
          motion={motionOk}
          wornCape={worn}
          onWear={(slot, id) => void wear(slot, id)}
          onSetEmotes={setEmotes}
          onOpenStore={openStore}
          storeUrl={storeUrl}
          wallet={activity.data?.wallet ?? null}
          onOpenUrl={(url) => void api.openExternal(url).catch((e) => toast({ tone: "danger", title: t("store.openFailed"), body: errorText(e) }))}
          onOpenMerit={() => setPanel("merit")}
          onBought={() => {
            // The purchase moves the item to COSMETICS: the inventory and the wallet again now, and once more shortly
            // after in case the Store's answer is a moment behind.
            void reload(false);
            setActivityRun((n) => n + 1);
            window.setTimeout(() => void reload(false), 1500);
          }}
          onSkinApplied={async () => {
            await refreshSkin(uuid).catch(() => null);
          }}
          community={
            cards.length
              ? {
                  cards,
                  rewards: community.rewards,
                  recheck: community.recheck,
                  onRecheck: () => void community.checkAgain(),
                  onConnect: () => navigate("settings", "connections"),
                  onInvite: openInvite,
                }
              : null
          }
        />
      ) : (
        <section className="store-items is-empty">
          <EmptyState icon="bag" title={t("store.items.title")} body={t("store.items.notHeard")} />
        </section>
      )}
      {overlays}
    </>
  );
}

/** The Merit balance: the star and the amount, "Merits" in the language's order. Opens the Merit history. */
function MeritPill({ merit, onOpen }: { merit: MeritShown; onOpen: () => void }) {
  const t = useT();
  const text = meritText(merit.balance);
  const value = formatStoreMerit(merit.balance);
  const at = text ? text.indexOf(value) : -1;
  return (
    <Tooltip label={t("store.merit.tooltip")} side="bottom">
      <button
        type="button"
        className={`store-merit ${merit.stale ? "is-stale" : ""}`}
        aria-label={text ? t("store.merit.balanceLabel", { amount: text }) : t("store.merit.balanceUnknown")}
        onClick={onOpen}
      >
        <img className="merit-star" src={meritStar} srcSet={`${meritStar} 1x, ${meritStar2x} 2x, ${meritStar3x} 3x`} alt="" />
        {text && at >= 0 ? (
          <span className="store-merit-text">
            {at > 0 && <span className="store-merit-unit">{text.slice(0, at)}</span>}
            <span className="store-merit-value">{value}</span>
            <span className="store-merit-unit">{text.slice(at + value.length)}</span>
          </span>
        ) : (
          <span className="store-merit-unit">—</span>
        )}
      </button>
    </Tooltip>
  );
}

/** "⋯": the Store's less frequent actions. Shows a spinner while one of them is under way. */
function MoreMenu({ items, busy }: { items: MenuItem[]; busy: boolean }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const anchor = useRef<HTMLButtonElement>(null);
  return (
    <>
      <button
        ref={anchor}
        type="button"
        className="icon-btn icon-btn-md icon-btn-solid store-more"
        aria-label={t("store.more")}
        title={t("store.more")}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-busy={busy || undefined}
        onClick={() => setOpen((o) => !o)}
      >
        {busy ? <Spinner size={16} /> : <Icon name="more" size={18} />}
      </button>
      <Popover anchor={anchor} open={open} onClose={() => setOpen(false)} placement="bottom-end" label={t("store.more")}>
        <Menu items={items} onClose={() => setOpen(false)} />
      </Popover>
    </>
  );
}

/** The signed-in page's shape while the first answer comes, so nothing moves when it does. */
function StoreSkeleton({ test }: { test: boolean }) {
  return (
    <div className="store-skeleton" aria-busy="true">
      <StoreHeader test={test}>
        <span className="sk" style={{ width: 118, height: 38, borderRadius: 999 }} />
        <span className="sk" style={{ width: 104, height: 38, borderRadius: 8 }} />
        <span className="sk" style={{ width: 168, height: 38, borderRadius: 8 }} />
        <span className="sk" style={{ width: 38, height: 38, borderRadius: 8 }} />
      </StoreHeader>
      <div className="store-main" aria-hidden>
        <div className="store-stage is-skeleton">
          <span className="store-stage-ghost">
            <span className="sk" />
            <span className="sk" />
          </span>
          <span className="store-stage-floor" />
        </div>
        <div className="store-items">
          <div className="store-items-bar">
            <span className="sk" style={{ width: 340, maxWidth: "100%", height: 40, borderRadius: 12 }} />
          </div>
          <div className="store-grid">
            {Array.from({ length: 8 }, (_, i) => (
              <span key={i} className="store-tile is-skeleton">
                <span className="store-tile-art">
                  <span className="sk" />
                </span>
                <span className="store-tile-body">
                  <span className="sk sk-line" style={{ width: "68%" }} />
                  <span className="sk sk-line" style={{ width: "36%" }} />
                </span>
              </span>
            ))}
          </div>
        </div>
      </div>
    </div>
  );
}
