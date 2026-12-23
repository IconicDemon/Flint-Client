import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { errorText } from "../../lib/api";
import { copyText } from "../../lib/clipboard";
import { list as listText } from "../../lib/format";
import { useT, type MessageKey } from "../../lib/i18n";
import {
  keepIcons,
  keptIcons,
  looksOffline,
  samples,
  visible,
  withIcons,
  type Community,
  type ServerEntry,
  type ServerList,
  type ServerStatus,
  type Sort,
  type View,
} from "../../lib/servers";
import { serversApi } from "../../lib/serversApi";
import { sound } from "../../lib/sound";
import { useStoreSelect } from "../../lib/store";
import { Button, EmptyState, IconButton, Spinner, TextField } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { Dropdown, Menu, Modal, Popover, Tooltip, useToast, type MenuItem } from "../../ui/overlays";
import { PageHeader } from "../pages/PageHeader";
import type { Navigate } from "../shell/Shell";
import { Motd, Ping, Players, Rating, ServerIcon, Trend } from "./serverUi";

/** How long a page visit trusts the last answers before asking every server again. */
const REFRESH_MS = 120_000;
/** The player-count history under each busy server: the last week. */
const HISTORY_DAYS = 7;

const SORTS: { value: Sort; label: MessageKey }[] = [
  { value: "players", label: "servers.sort.players" },
  { value: "ping", label: "servers.sort.ping" },
  { value: "name", label: "servers.sort.name" },
];

/**
 * Servers: Flint's list of popular public Java servers, ranked by the players online right now (each server is asked from
 * this computer with the game's own server-list ping), numbered under "Most played right now"; the player's own servers (their
 * profiles' Multiplayer lists and the ones added here); favourites; and one-click Play, which starts a profile that fits the
 * server and joins it (src-tauri/src/servers).
 */
export default function ServersPage({ navigate }: { navigate: Navigate }) {
  const t = useT();
  const toast = useToast();
  const account = useStoreSelect((s) => s.activeAccount);
  const [data, setData] = useState<ServerList | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [statuses, setStatuses] = useState<Record<string, ServerStatus | undefined>>({});
  const [community, setCommunity] = useState<Record<string, Community>>({});
  const [view, setView] = useState<View>("all");
  const [sort, setSort] = useState<Sort>("players");
  const [query, setQuery] = useState("");
  const [adding, setAdding] = useState(false);
  const [refreshing, setRefreshing] = useState(false);
  const asked = useRef(0);
  const uuid = account && !account.offline ? account.uuid : null;
  const uuidRef = useRef(uuid);
  uuidRef.current = uuid;
  // Each server's last picture, so a server that's down keeps its own icon (kept on this computer: lib/servers.ts).
  const iconsRef = useRef<Record<string, string> | null>(null);
  const [icons, setIcons] = useState(() => (iconsRef.current = keptIcons()));
  const remember = useCallback((got: Record<string, ServerStatus | undefined>) => {
    const kept = iconsRef.current ?? {};
    const next = withIcons(kept, got);
    if (next === kept) return;
    iconsRef.current = next;
    setIcons(next);
    keepIcons(next);
  }, []);

  /**
   * Asks every server for its status; each answer shows as it comes (the launcher asks a few at a time). The answers of
   * a round that finished (null when a newer round started meanwhile).
   */
  const ping = useCallback(async (entries: ServerEntry[], fresh: boolean) => {
    const round = ++asked.current;
    const got: Record<string, ServerStatus> = {};
    if (fresh) setRefreshing(true);
    await Promise.all(
      entries.map((e) =>
        serversApi
          .status(e.id, fresh)
          .then((s) => {
            got[e.id] = s;
            if (round === asked.current) setStatuses((all) => ({ ...all, [e.id]: s }));
          })
          .catch(() => {}),
      ),
    );
    remember(got);
    if (round !== asked.current) return null;
    setRefreshing(false);
    return got;
  }, [remember]);

  const load = useCallback(
    async (fresh = false) => {
      setLoadError(null);
      try {
        const next = await serversApi.list();
        setData(next);
        const got = await ping(next.entries, fresh);
        // This launcher's counts, for the Store's hourly history (only while it has one; at most once an hour a server).
        const due = got ? samples(next.entries, got) : [];
        if (next.community && uuidRef.current && due.length) void serversApi.report(uuidRef.current, due).catch(() => {});
      } catch (e) {
        setLoadError(errorText(e));
      }
    },
    [ping],
  );

  useEffect(() => {
    void load(false);
    const timer = window.setInterval(() => {
      if (document.visibilityState === "visible") void load(true);
    }, REFRESH_MS);
    return () => window.clearInterval(timer);
  }, [load]);

  // Ratings and the week's history (only while the Store has them: `community`), once the list is known; again only
  // when the listed servers or the account change (not on every favourite or refresh).
  const communityOn = data?.community ?? false;
  const catalogIds = useMemo(() => (data?.entries ?? []).filter((e) => e.source === "catalog").map((e) => e.id).join(","), [data]);
  useEffect(() => {
    if (!communityOn || !catalogIds) return;
    void serversApi
      .community(uuid, catalogIds.split(","), HISTORY_DAYS)
      .then(setCommunity)
      .catch(() => {});
  }, [communityOn, catalogIds, uuid]);

  const entries = data?.entries ?? [];
  const shown = useMemo(() => visible(entries, statuses, view, query, sort), [entries, statuses, view, query, sort]);
  // The Popular view by players online, unfiltered, is the ranking: numbered, under "Most played right now".
  const ranked = view === "all" && sort === "players" && !query;
  const answers = entries.map((e) => statuses[e.id]);
  const offline = looksOffline(answers.filter(Boolean)) && answers.every((s) => !s || !s.online);
  const yoursCount = entries.filter((e) => e.source !== "catalog" || e.profiles.length > 0).length;
  const favoritesCount = entries.filter((e) => e.favorite).length;

  const update = (id: string, change: Partial<ServerEntry>) =>
    setData((d) =>
      d
        ? {
            ...d,
            entries: d.entries.map((e) => (e.id === id ? { ...e, ...change } : e)),
          }
        : d,
    );

  const setFavorite = (e: ServerEntry, favorite: boolean) => {
    update(e.id, { favorite });
    void serversApi.favorite(e.id, favorite).catch((err) => {
      update(e.id, { favorite: !favorite });
      toast({ tone: "danger", title: errorText(err) });
    });
  };

  const rate = (e: ServerEntry, stars: number) => {
    if (!uuid) return;
    void serversApi
      .rate(uuid, e.id, stars)
      .then((c) =>
        setCommunity((all) => ({
          ...all,
          [e.id]: { ...c, history: all[e.id]?.history ?? c.history },
        })),
      )
      .catch((err) => toast({ tone: "danger", title: errorText(err) }));
  };

  const remove = (e: ServerEntry) => {
    void serversApi
      .remove(e.id)
      .then(() => setData((d) => (d ? { ...d, entries: d.entries.filter((x) => x.id !== e.id) } : d)))
      .catch((err) => toast({ tone: "danger", title: errorText(err) }));
  };

  const play = usePlay(navigate);

  const views: { value: View; label: string; count?: number }[] = [
    { value: "all", label: t("servers.view.all") },
    {
      value: "favorites",
      label: t("servers.view.favorites"),
      count: favoritesCount,
    },
    { value: "yours", label: t("servers.view.yours"), count: yoursCount },
  ];

  const header = (
    <PageHeader
      title={t("servers.title")}
      subtitle={t("servers.subtitle")}
      actions={
        <>
          <Tooltip label={t("servers.refresh")}>
            <IconButton
              icon="refresh"
              label={t("servers.refresh")}
              className={refreshing ? "is-spinning" : ""}
              onClick={() => void load(true)}
              disabled={!data}
            />
          </Tooltip>
          <Button icon="plus" onClick={() => setAdding(true)}>
            {t("servers.add")}
          </Button>
        </>
      }
    />
  );

  if (loadError && !data) {
    return (
      <div className="page-body servers-page">
        {header}
        <EmptyState
          icon="alert"
          title={t("servers.loadFailed")}
          body={t("servers.loadFailedBody")}
          action={
            <Button icon="refresh" onClick={() => void load(true)}>
              {t("common.tryAgain")}
            </Button>
          }
        />
      </div>
    );
  }

  return (
    <div className="page-body servers-page">
      {header}

      {offline ? (
        <EmptyState
          icon="wifiOff"
          title={t("servers.offline.title")}
          body={t("servers.offline.body")}
          action={
            <Button icon="refresh" onClick={() => void load(true)}>
              {t("common.tryAgain")}
            </Button>
          }
        />
      ) : (
        <>
          <div className="sv-toolbar">
            <div className="sv-chips" role="tablist" aria-label={t("servers.views")}>
              {views.map((v) => (
                <button
                  key={v.value}
                  type="button"
                  role="tab"
                  aria-selected={view === v.value}
                  className={`sv-chip ${view === v.value ? "is-active" : ""}`}
                  onClick={() => setView(v.value)}
                >
                  {v.label}
                  {v.count ? <span className="sv-chip-count">{v.count}</span> : null}
                </button>
              ))}
              <span className="sv-chips-sep" aria-hidden />
              {(data?.tags ?? []).map((tag) => (
                <button
                  key={tag}
                  type="button"
                  role="tab"
                  aria-selected={view === `tag:${tag}`}
                  className={`sv-chip is-tag ${view === `tag:${tag}` ? "is-active" : ""}`}
                  onClick={() => setView(view === `tag:${tag}` ? "all" : `tag:${tag}`)}
                >
                  {tagLabel(t, tag)}
                </button>
              ))}
            </div>
            <div className="sv-tools">
              <TextField
                className="sv-search"
                icon="search"
                placeholder={t("servers.search")}
                aria-label={t("servers.search")}
                value={query}
                onChange={(e) => setQuery(e.target.value)}
              />
              <Dropdown
                label={t("servers.sort.label")}
                value={sort}
                onChange={setSort}
                options={SORTS.map((s) => ({
                  value: s.value,
                  label: t(s.label),
                }))}
              />
            </div>
          </div>

          {!data ? (
            <ListSkeleton />
          ) : shown.length === 0 ? (
            query ? (
              <EmptyState compact icon="search" title={t("servers.empty.search", { query: query.trim() })} />
            ) : view === "favorites" ? (
              <EmptyState compact icon="star" title={t("servers.empty.favorites.title")} body={t("servers.empty.favorites.body")} />
            ) : (
              <EmptyState
                compact
                icon="globe"
                title={t("servers.empty.yours.title")}
                body={t("servers.empty.yours.body")}
                action={
                  <Button icon="plus" onClick={() => setAdding(true)}>
                    {t("servers.add")}
                  </Button>
                }
              />
            )
          ) : (
            <section className="sv-ranking" aria-label={ranked ? t("servers.featured") : undefined}>
              {ranked && <h2 className="sv-section-title">{t("servers.featured")}</h2>}
              <ol className="sv-list">
              {shown.map((e, i) => (
                <ServerRow
                  key={e.id}
                  entry={e}
                  status={statuses[e.id]}
                  kept={icons[e.id]}
                  rank={ranked && statuses[e.id]?.online ? i + 1 : null}
                  index={i}
                  community={data.community ? community[e.id] : undefined}
                  onPlay={play}
                  onFavorite={setFavorite}
                  onRetry={() =>
                    void serversApi.status(e.id, true).then((s) => {
                      setStatuses((all) => ({ ...all, [e.id]: s }));
                      remember({ [e.id]: s });
                    })
                  }
                  onRemove={remove}
                  onRate={data.community && uuid ? rate : undefined}
                />
              ))}
              </ol>
            </section>
          )}
        </>
      )}

      <AddServerDialog
        open={adding}
        onClose={() => setAdding(false)}
        onAdded={(e) => {
          setData((d) =>
            d
              ? {
                  ...d,
                  entries: d.entries.some((x) => x.id === e.id) ? d.entries : [...d.entries, e],
                }
              : d,
          );
          setView("yours");
          void serversApi.status(e.id, true).then((s) => {
            setStatuses((all) => ({ ...all, [e.id]: s }));
            remember({ [e.id]: s });
          });
        }}
      />
      {play.ui}
    </div>
  );
}

/** The catalog's tags (servers/catalog.json `tags`) in the page's language; a tag Flint doesn't know shows as written. */
const TAGS: Record<string, MessageKey> = {
  PvP: "servers.tag.pvp",
  Practice: "servers.tag.practice",
  Minigames: "servers.tag.minigames",
  Survival: "servers.tag.survival",
  SMP: "servers.tag.smp",
  Skyblock: "servers.tag.skyblock",
  Prison: "servers.tag.prison",
  RPG: "servers.tag.rpg",
};

function tagLabel(t: ReturnType<typeof useT>, tag: string): string {
  const key = TAGS[tag];
  return key ? t(key) : tag;
}

/** A server's versions as people say them: "1.21.11+" reads "1.21.11 or newer" (each one in "up to 1.8.9, 1.21.4+"). */
function versionsText(t: ReturnType<typeof useT>, versions: string): string {
  return versions.replace(/(\d+(?:\.\d+)+)\+/g, (_, version: string) => t("servers.orNewer", { version }));
}

// ---------- one-click Play ----------

type PlayApi = ((e: ServerEntry, anchor?: HTMLElement | null, choose?: boolean) => void) & { ui: React.ReactNode };

/**
 * Play: asks the launcher which profile fits (the one played last when the server lets its version in, else the version
 * the server's players use, else the newest that fits) and starts it joining the server, in one click. The arrow beside
 * Play picks another profile; with none that fits, a short note offers a new profile.
 */
function usePlay(navigate: Navigate): PlayApi {
  const t = useT();
  const toast = useToast();
  const anchorRef = useRef<HTMLElement | null>(null);
  const [menu, setMenu] = useState<{
    entry: ServerEntry;
    items: MenuItem[];
  } | null>(null);
  const [none, setNone] = useState<{
    entry: ServerEntry;
    versions: string | null;
    suggest: string | null;
    noProfiles: boolean;
  } | null>(null);

  const start = (entry: ServerEntry, profileId: string, profileName: string) => {
    sound.play("launch");
    toast({
      tone: "neutral",
      title: t("servers.starting", { profile: profileName }),
      body: t("servers.startingBody", { name: entry.name }),
      sound: null,
    });
    void serversApi
      .play(entry.id, profileId)
      .then((r) => {
        // One toast for one click: the server joining the game's Multiplayer list shows on its row instead.
        if (!r.added && r.problem)
          toast({
            tone: "neutral",
            title: t("servers.notAdded"),
            body: r.problem,
          });
      })
      .catch((e) => {
        const message = errorText(e);
        if (message !== "Installation paused.")
          toast({
            tone: "danger",
            title: t("servers.failed", { name: entry.name }),
            body: message,
          });
      });
  };

  const run = ((entry: ServerEntry, anchor?: HTMLElement | null, choose = false) => {
    anchorRef.current = anchor ?? null;
    void serversApi
      .plan(entry.id)
      .then((plan) => {
        const fitting = plan.profiles.filter((p) => p.fits);
        if (fitting.length === 0) {
          setNone({
            entry,
            versions: plan.versions,
            suggest: plan.suggest,
            noProfiles: plan.profiles.length === 0 || !plan.versions,
          });
          return;
        }
        const picked = plan.profiles.find((p) => p.id === plan.pick);
        if (!choose && picked) {
          start(entry, picked.id, picked.name);
          return;
        }
        const items: MenuItem[] = [
          { type: "heading", label: t("servers.playWith") },
          ...[...fitting, ...plan.profiles.filter((p) => !p.fits)].map((p) => ({
            label: p.name,
            hint: p.running ? t("servers.running") : p.fits ? p.version : t("servers.needs", { versions: versionsText(t, plan.versions ?? "") }),
            disabled: !p.fits || p.running,
            active: p.id === plan.pick,
            onSelect: () => start(entry, p.id, p.name),
          })),
        ];
        setMenu({ entry, items });
      })
      .catch((e) =>
        toast({
          tone: "danger",
          title: t("servers.failed", { name: entry.name }),
          body: errorText(e),
        }),
      );
  }) as PlayApi;

  run.ui = (
    <>
      <Popover anchor={anchorRef} open={!!menu} onClose={() => setMenu(null)} placement="bottom-end" label={t("servers.playWith")}>
        {menu && <Menu items={menu.items} onClose={() => setMenu(null)} />}
      </Popover>
      <Modal
        open={!!none}
        onClose={() => setNone(null)}
        title={none ? (none.noProfiles ? t("servers.noProfilesTitle") : t("servers.noneFitsTitle", { name: none.entry.name })) : ""}
        width={460}
        footer={
          <>
            <Button variant="ghost" onClick={() => setNone(null)}>
              {t("common.cancel")}
            </Button>
            <Button variant="primary" icon="plus" onClick={() => (setNone(null), navigate("profiles", "new"))} data-autofocus>
              {t("servers.newProfile")}
            </Button>
          </>
        }
      >
        {none && (
          <p className="sv-none">
            {none.noProfiles || !none.versions
              ? t("servers.noProfiles", { name: none.entry.name })
              : none.suggest && none.suggest !== "latest"
                ? t("servers.noneFitsVersion", {
                    name: none.entry.name,
                    versions: versionsText(t, none.versions),
                    version: none.suggest,
                  })
                : t("servers.noneFits", {
                    name: none.entry.name,
                    versions: versionsText(t, none.versions),
                  })}
          </p>
        )}
      </Modal>
    </>
  );
  return run;
}

/** Play and its profile arrow; `quiet` (a server that didn't answer) draws it as a secondary button until it answers. */
function PlayButton({ entry, onPlay, size = "md", disabled, quiet }: { entry: ServerEntry; onPlay: PlayApi; size?: "md" | "lg"; disabled?: boolean; quiet?: boolean }) {
  const t = useT();
  const ref = useRef<HTMLDivElement>(null);
  return (
    <div className={`sv-play is-${size} ${quiet ? "is-quiet" : ""}`} ref={ref}>
      <Button variant={quiet ? "secondary" : "primary"} icon="play" size={size} disabled={disabled} onClick={() => onPlay(entry, ref.current)}>
        {t("servers.play")}
      </Button>
      <Tooltip label={t("servers.playWith")}>
        <button
          type="button"
          className="sv-play-more"
          aria-label={t("servers.playWith")}
          aria-haspopup="menu"
          disabled={disabled}
          onClick={() => onPlay(entry, ref.current, true)}
        >
          <Icon name="chevronDown" size={15} />
        </button>
      </Tooltip>
    </div>
  );
}

// ---------- the list ----------

function ServerRow({
  entry,
  status,
  kept,
  rank,
  index,
  community,
  onPlay,
  onFavorite,
  onRetry,
  onRemove,
  onRate,
}: {
  entry: ServerEntry;
  status?: ServerStatus;
  kept?: string;
  rank: number | null;
  index: number;
  community?: Community;
  onPlay: PlayApi;
  onFavorite: (e: ServerEntry, on: boolean) => void;
  onRetry: () => void;
  onRemove: (e: ServerEntry) => void;
  onRate?: (e: ServerEntry, stars: number) => void;
}) {
  const t = useT();
  const toast = useToast();
  const moreRef = useRef<HTMLButtonElement>(null);
  const [more, setMore] = useState(false);
  const items: MenuItem[] = [
    {
      label: t("servers.copy"),
      icon: <Icon name="copy" size={15} />,
      onSelect: () =>
        void copyText(entry.address).then(() =>
          toast({
            tone: "success",
            title: t("servers.copied"),
            body: entry.address,
          }),
        ),
    },
    {
      label: t("servers.playWith"),
      icon: <Icon name="layers" size={15} />,
      onSelect: () => onPlay(entry, moreRef.current, true),
    },
    ...(entry.source === "added"
      ? [
          { type: "separator" as const },
          {
            label: t("servers.remove"),
            icon: <Icon name="trash" size={15} />,
            danger: true,
            onSelect: () => onRemove(entry),
          },
        ]
      : []),
  ];
  const checking = !status;
  const down = status && !status.online;
  return (
    <li className={`sv-row ${down ? "is-down" : ""}`} style={{ animationDelay: `${Math.min(index, 12) * 28}ms` }}>
      <span className="sv-rank" aria-label={rank ? t("servers.rank", { rank }) : undefined}>
        {rank ?? ""}
      </span>
      {checking && !entry.icon && !kept ? <span className="sk sv-icon-sk" /> : <ServerIcon entry={entry} status={status} kept={kept} size={48} />}
      <div className="sv-main">
        <div className="sv-name-line">
          <h3 title={entry.name}>{entry.name}</h3>
          {entry.tags.slice(0, 2).map((tag) => (
            <span key={tag} className="sv-tag">
              {tagLabel(t, tag)}
            </span>
          ))}
          {entry.source === "added" && <span className="sv-tag is-own">{t("servers.addedByYou")}</span>}
        </div>
        {checking ? (
          <span className="sk sk-line sv-motd-sk" />
        ) : down ? (
          <p className="sv-down">
            <Icon name="alert" size={14} />
            {t("servers.down")}
            <button type="button" className="sv-link" onClick={onRetry}>
              {t("servers.downRetry")}
            </button>
          </p>
        ) : (
          <Motd spans={status.motd} fallback={<p className="sv-blurb">{entry.blurb ?? entry.address}</p>} />
        )}
        <div className="sv-meta">
          <span className="sv-address">{entry.address}</span>
          {entry.versions && <span className="sv-versions">{t("servers.versions", { versions: entry.versions })}</span>}
          {entry.profiles.length > 0 && <span className="sv-in-lists">{t("servers.inProfiles", { profiles: listText(entry.profiles) })}</span>}
          {community && <Rating community={community} name={entry.name} onRate={onRate ? (s) => onRate(entry, s) : undefined} />}
        </div>
      </div>
      <div className="sv-live-col">
        {checking ? (
          <>
            <span className="sk sk-line" style={{ width: 84, height: 18 }} />
            <span className="sk sk-line" style={{ width: 60 }} />
          </>
        ) : status.online ? (
          <>
            <Players status={status} />
            <Ping ms={status.pingMs} />
            <Trend community={community} />
          </>
        ) : null}
      </div>
      <div className="sv-actions">
        <PlayButton entry={entry} onPlay={onPlay} quiet={!!down} />
        <Tooltip label={entry.favorite ? t("servers.unfavorite") : t("servers.favorite")}>
          <button
            type="button"
            className={`sv-fav ${entry.favorite ? "is-on" : ""}`}
            aria-pressed={entry.favorite}
            aria-label={entry.favorite ? t("servers.unfavorite") : t("servers.favorite")}
            onClick={() => onFavorite(entry, !entry.favorite)}
          >
            <Icon name={entry.favorite ? "starFill" : "star"} size={17} />
          </button>
        </Tooltip>
        <IconButton ref={moreRef} icon="more" label={t("servers.more", { name: entry.name })} aria-haspopup="menu" onClick={() => setMore(true)} />
        <Popover anchor={moreRef} open={more} onClose={() => setMore(false)} placement="bottom-end" label={t("servers.more", { name: entry.name })}>
          <Menu items={items} onClose={() => setMore(false)} />
        </Popover>
      </div>
    </li>
  );
}

function ListSkeleton() {
  return (
    <ol className="sv-list" aria-busy="true">
      {Array.from({ length: 6 }, (_, i) => (
        <li key={i} className="sv-row is-skeleton">
          <span className="sv-rank" />
          <span className="sk sv-icon-sk" />
          <div className="sv-main">
            <span className="sk sk-line" style={{ width: "28%", height: 16 }} />
            <span className="sk sk-line" style={{ width: "58%" }} />
            <span className="sk sk-line" style={{ width: "36%" }} />
          </div>
          <div className="sv-live-col">
            <span className="sk sk-line" style={{ width: 84, height: 18 }} />
          </div>
          <div className="sv-actions">
            <span className="sk" style={{ width: 112, height: 38, borderRadius: 10 }} />
          </div>
        </li>
      ))}
    </ol>
  );
}

// ---------- adding a server ----------

function AddServerDialog({ open, onClose, onAdded }: { open: boolean; onClose: () => void; onAdded: (e: ServerEntry) => void }) {
  const t = useT();
  const [name, setName] = useState("");
  const [address, setAddress] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    if (open) {
      setName("");
      setAddress("");
      setError(null);
    }
  }, [open]);
  const submit = () => {
    if (!address.trim() || busy) return;
    setBusy(true);
    setError(null);
    void serversApi
      .add(name.trim() || address.trim(), address.trim())
      .then((e) => {
        onAdded(e);
        onClose();
      })
      .catch((e) => setError(errorText(e)))
      .finally(() => setBusy(false));
  };
  return (
    <Modal
      open={open}
      onClose={onClose}
      title={t("servers.addDialog.title")}
      width={440}
      footer={
        <>
          <Button variant="ghost" onClick={onClose}>
            {t("common.cancel")}
          </Button>
          <Button variant="primary" icon="plus" disabled={!address.trim()} loading={busy} onClick={submit}>
            {t("servers.addDialog.confirm")}
          </Button>
        </>
      }
    >
      <form
        className="sv-add"
        onSubmit={(e) => {
          e.preventDefault();
          submit();
        }}
      >
        <TextField
          label={t("servers.addDialog.address")}
          hint={error ? undefined : t("servers.addDialog.addressHint")}
          error={error ?? undefined}
          value={address}
          onChange={(e) => setAddress(e.target.value)}
          placeholder="play.example.net"
          data-autofocus
          spellCheck={false}
          autoCapitalize="off"
        />
        <TextField
          label={t("servers.addDialog.name")}
          value={name}
          onChange={(e) => setName(e.target.value)}
          placeholder={address.trim() || t("servers.addDialog.namePlaceholder")}
          maxLength={60}
        />
        <button type="submit" hidden />
      </form>
      {busy && <Spinner size={14} />}
    </Modal>
  );
}
