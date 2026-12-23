import { memo, useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { api, errorText, isOffline } from "../../lib/api";
import { copyText } from "../../lib/clipboard";
import { forAccount, linkStatus, showConnections, type ConnectionsView } from "../../lib/community";
import { whenText } from "../../lib/format";
import { useT } from "../../lib/i18n";
import { useSettings } from "../../lib/settings";
import {
  errorKey,
  friendSections,
  giftUrl,
  GIFTS_RULES,
  isPlayerName,
  LAST_SEEN_RULES,
  MY_STATUS_KEYS,
  sameFriend,
  type Friend,
  type FriendRequest,
  type GiftsRule,
  type LastSeenRule,
  type Me,
  type MyStatus,
  type SearchPlayer,
  type SocialSnapshot,
} from "../../lib/social";
import { sound } from "../../lib/sound";
import { useStoreSelect } from "../../lib/store";
import { Badge, Button, EmptyState, IconButton, Segmented, Switch, Tabs } from "../../ui/controls";
import { Icon, type IconName } from "../../ui/Icon";
import { Menu, Modal, Popover, Tooltip, useToast, type MenuItem } from "../../ui/overlays";
import type { Navigate } from "../shell/Shell";
import { ChatPanel } from "./Chat";
import { FriendHead, StatusDot, useStatusText } from "./FriendHead";
import { useFriends } from "./FriendsProvider";
import { GroupChat } from "./groups/GroupChat";
import { GroupsSection } from "./groups/GroupList";
import { InviteCard } from "./groups/InviteCard";
import { PickFriends } from "./groups/NewGroup";
import { RecentChats } from "./RecentChats";
import type { Group } from "../../lib/groups";

const FALLBACK_STORE = "https://store.flintclient.com";
let storeUrl: string | null = null;

/**
 * Friends: your card, the add field and the list on the left; on the right one card that is the open chat, the players
 * found for the add field, or the first-friend start. Friends settings open over the right card, the same grouped list
 * as the game's Friends page (Privacy, Notifications, Sounds, Linked accounts).
 */
export default function FriendsPage({ navigate, target }: { navigate: Navigate; target?: string }) {
  const t = useT();
  const toast = useToast();
  const { snapshot, loaded, setView } = useFriends();
  const account = useStoreSelect((s) => s.activeAccount);
  const reloadAccounts = useStoreSelect((s) => s.reloadAccounts);
  const [chat, setChat] = useState<string | null>(target ?? null);
  const [removing, setRemoving] = useState<Friend | null>(null);
  const [signingIn, setSigningIn] = useState(false);
  const [retrying, setRetrying] = useState(false);
  const [query, setQuery] = useState("");
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [making, setMaking] = useState(false);
  // A group just made: its chat opens before the next snapshot lists it.
  const fresh = useRef<string | null>(null);

  // Opening the page signs in now if the background couldn't (a session only the player may ask for).
  useEffect(() => {
    void api.socialRefresh().catch(() => {});
  }, []);
  useEffect(() => {
    setView({ open: true, chat });
    // The fast chat poll only while the window can be seen: minimized or hidden, Friends syncs at the idle pace (the push
    // socket still brings messages at once); shown again, the chat is focused and synced right away.
    const apply = () => void api.socialFocus(document.visibilityState === "hidden" ? null : chat).catch(() => {});
    apply();
    document.addEventListener("visibilitychange", apply);
    return () => document.removeEventListener("visibilitychange", apply);
  }, [chat, setView]);
  useEffect(
    () => () => {
      setView({ open: false, chat: null });
      void api.socialFocus(null).catch(() => {});
    },
    [setView],
  );

  const friends = snapshot.friends;
  // Groups only while the server has them on (backend 8600 `social_groups_enabled`): off, nothing of them shows.
  const groups = snapshot.groups?.enabled ? snapshot.groups.list : null;
  const open = chat ? (friends.find((f) => f.uuid === chat) ?? null) : null;
  const openGroup = chat && groups ? (groups.find((g) => g.id === chat) ?? null) : null;
  // A friend removed (here or by them) closes their chat; a group left, or one the player was taken out of, closes too.
  useEffect(() => {
    if (chat && groups?.some((g) => g.id === chat)) fresh.current = null;
    if (!chat || snapshot.phase !== "ready" || chat === fresh.current) return;
    if (!friends.some((f) => f.uuid === chat) && !groups?.some((g) => g.id === chat)) setChat(null);
  }, [chat, friends, groups, snapshot.phase]);
  const groupMade = useCallback((group: Group) => {
    setMaking(false);
    setQuery("");
    fresh.current = group.id;
    setChat(group.id);
  }, []);

  const actions = useMemo(
    () => ({
      open: (uuid: string) => {
        setQuery("");
        setChat(uuid);
      },
      pin: (friend: Friend) =>
        void api.socialPin(friend.uuid, !friend.pinned).catch((e) => toast({ tone: "danger", title: t("friends.errors.title"), body: t(errorKey(errorText(e))) })),
      gift: async (friend: Friend) => {
        storeUrl ??= (await api.storeInfo().catch(() => null))?.storeUrl ?? FALLBACK_STORE;
        await api.openExternal(giftUrl(storeUrl, friend.uuid, friend.name)).catch((e) => toast({ tone: "danger", title: t("friends.gift.failed"), body: errorText(e) }));
      },
      remove: (friend: Friend) => setRemoving(friend),
    }),
    [t, toast],
  );

  const signIn = async () => {
    setSigningIn(true);
    try {
      const added = await api.signIn();
      await reloadAccounts();
      toast({ tone: "success", title: t("shell.account.signedInAs", { name: added.username }) });
    } catch (e) {
      toast({ tone: "danger", title: t("shell.account.signInFailed"), body: errorText(e) });
    } finally {
      setSigningIn(false);
    }
  };

  const retry = async () => {
    setRetrying(true);
    await api.socialRefresh(true).catch(() => {});
    setRetrying(false);
  };

  // What the page can show: an account is needed (not the offline test identity), and the backend's first answer.
  const state = !snapshot.configured ? "notConfigured" : !account || isOffline(account) ? "signedOut" : !loaded || snapshot.phase === "signed_out" ? "connecting" : snapshot.phase;

  if (state === "notConfigured" || state === "signedOut" || state === "unavailable" || state === "error") {
    const notice = {
      notConfigured: { icon: "users" as const, title: t("friends.notConfigured.title"), body: t("friends.notConfigured.body"), action: null },
      signedOut: {
        icon: "users" as const,
        title: t("friends.signedOut.title"),
        body: account?.offline ? t("friends.signedOut.offline", { name: account.username }) : account?.qa ? t("friends.signedOut.testIdentity") : t("friends.signedOut.body"),
        action: account?.offline ? (
          <Button variant="primary" onClick={() => navigate("settings", "accounts")}>
            {t("friends.signedOut.switchAccount")}
          </Button>
        ) : (
          <Button variant="primary" loading={signingIn} onClick={() => void signIn()}>
            {t("friends.signedOut.button")}
          </Button>
        ),
      },
      unavailable: { icon: "users" as const, title: t("friends.unavailable.title"), body: t("friends.unavailable.body"), action: null },
      error: {
        icon: snapshot.offline ? ("wifiOff" as const) : ("alert" as const),
        title: snapshot.offline ? t("friends.offline.title") : t("friends.error.title"),
        body: t(errorKey(snapshot.error)),
        action: (
          <Button loading={retrying} onClick={() => void retry()}>
            {t("common.tryAgain")}
          </Button>
        ),
      },
    }[state];
    return (
      <div className="page-body friends-page is-notice">
        <PageHead subtitle={null} />
        <div className="friends-notice">
          <EmptyState icon={notice.icon} title={notice.title} body={notice.body} action={notice.action ?? undefined} />
        </div>
      </div>
    );
  }

  if (state === "connecting") return <FriendsSkeleton />;

  const searching = query.trim().length > 0;
  return (
    <div className="page-body friends-page">
      <PageHead subtitle={<Summary snapshot={snapshot} />} />
      <div className="friends-cols">
        <FriendsSide
          snapshot={snapshot}
          chat={chat}
          actions={actions}
          query={query}
          onQuery={setQuery}
          settingsOpen={settingsOpen}
          onSettings={() => setSettingsOpen((o) => !o)}
          groups={groups}
          onNewGroup={() => setMaking(true)}
        />
        <section
          className={`friends-main ${settingsOpen ? "has-sheet" : ""}`}
          aria-label={open ? t("friends.chat.label", { name: open.name }) : openGroup ? t("groups.chatLabel", { name: openGroup.name }) : t("friends.title")}
        >
          {searching ? (
            <PlayerSearch query={query.trim()} snapshot={snapshot} onOpen={actions.open} />
          ) : openGroup && snapshot.me ? (
            <GroupChat key={openGroup.id} group={openGroup} me={snapshot.me} friends={friends} onClosed={() => setChat(null)} />
          ) : open && snapshot.me ? (
            <ChatPanel
              key={open.uuid}
              friend={open}
              me={snapshot.me}
              onGift={() => void actions.gift(open)}
              onPin={() => actions.pin(open)}
              extra={<ChatMore friend={open} actions={actions} />}
            />
          ) : friends.length === 0 ? (
            <FirstFriend me={snapshot.me} onFind={setQuery} />
          ) : (
            <div className="chat-empty scroll">
              <div className="chat-empty-stack">
                <p className="chat-empty-line">{groups ? t("groups.pickOne") : t("friends.chat.noneTitle")}</p>
                <RecentChats snapshot={snapshot} onOpen={actions.open} />
                <InviteCard />
              </div>
            </div>
          )}
          {settingsOpen && snapshot.me && <SettingsSheet me={snapshot.me} offline={snapshot.offline} navigate={navigate} onClose={() => setSettingsOpen(false)} />}
        </section>
      </div>
      <Modal
        open={!!removing}
        onClose={() => setRemoving(null)}
        title={t("friends.remove.title", { name: removing?.name ?? "" })}
        width={440}
        footer={
          <>
            <Button variant="ghost" onClick={() => setRemoving(null)}>
              {t("common.cancel")}
            </Button>
            <Button
              variant="danger"
              onClick={() => {
                const friend = removing;
                setRemoving(null);
                if (!friend) return;
                if (chat === friend.uuid) setChat(null);
                void api.socialRemove(friend.uuid).catch((e) => toast({ tone: "danger", title: t("friends.errors.title"), body: t(errorKey(errorText(e))) }));
              }}
            >
              {t("friends.remove.confirm")}
            </Button>
          </>
        }
      >
        <p className="muted">{t("friends.remove.body", { name: removing?.name ?? "" })}</p>
      </Modal>
      {groups && <PickFriends open={making} friends={friends} onClose={() => setMaking(false)} onDone={groupMade} />}
    </div>
  );
}

type Actions = { open: (uuid: string) => void; pin: (friend: Friend) => void; gift: (friend: Friend) => Promise<void>; remove: (friend: Friend) => void };

function PageHead({ subtitle }: { subtitle: ReactNode }) {
  const t = useT();
  return (
    <header className="friends-head">
      <h1>{t("friends.title")}</h1>
      {subtitle && <p>{subtitle}</p>}
    </header>
  );
}

/** "3 online · 2 requests waiting", "Nobody here yet". */
function Summary({ snapshot }: { snapshot: SocialSnapshot }) {
  const t = useT();
  if (snapshot.friends.length === 0 && snapshot.incoming.length === 0) return <>{t("friends.head.nobody")}</>;
  const online = snapshot.stale ? null : snapshot.friends.filter((f) => f.status !== "offline").length;
  const parts = [online === null ? null : online > 0 ? t("friends.head.online", { count: online }) : t("friends.head.nobodyOnline")];
  if (snapshot.incoming.length > 0) parts.push(t("friends.head.requests", { count: snapshot.incoming.length }));
  return <>{parts.filter(Boolean).join(" · ")}</>;
}

function FriendsSide({
  snapshot,
  chat,
  actions,
  query,
  onQuery,
  settingsOpen,
  onSettings,
  groups,
  onNewGroup,
}: {
  snapshot: SocialSnapshot;
  chat: string | null;
  actions: Actions;
  query: string;
  onQuery: (query: string) => void;
  settingsOpen: boolean;
  onSettings: () => void;
  /** Null while the server has groups off. */
  groups: Group[] | null;
  onNewGroup: () => void;
}) {
  const t = useT();
  const [tab, setTab] = useState<"friends" | "requests">(() => (snapshot.friends.length === 0 && snapshot.incoming.length > 0 ? "requests" : "friends"));
  const field = useRef<HTMLInputElement>(null);
  const alone = snapshot.friends.length === 0 && snapshot.incoming.length === 0 && snapshot.outgoing.length === 0 && !query && !(groups && groups.length > 0);
  if (alone)
    return <aside className="friends-side is-alone">{snapshot.me && <MeCard me={snapshot.me} offline={snapshot.offline} settingsOpen={settingsOpen} onSettings={onSettings} />}</aside>;
  return (
    <aside className="friends-side">
      {snapshot.me && <MeCard me={snapshot.me} offline={snapshot.offline} settingsOpen={settingsOpen} onSettings={onSettings} />}
      <div className={`friends-add ${query ? "has-text" : ""}`}>
        <Icon name="userPlus" size={17} className="friends-add-icon" />
        <input
          ref={field}
          className="friends-add-input"
          placeholder={t("friends.search.placeholder")}
          aria-label={t("friends.search.placeholder")}
          value={query}
          maxLength={16}
          spellCheck={false}
          autoComplete="off"
          onChange={(e) => onQuery(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "Escape" && query) {
              e.stopPropagation();
              onQuery("");
            }
          }}
        />
        {query && (
          <button
            type="button"
            className="friends-add-clear"
            aria-label={t("friends.search.clear")}
            onClick={() => {
              onQuery("");
              field.current?.focus();
            }}
          >
            <Icon name="x" size={15} />
          </button>
        )}
      </div>
      <div className="friends-tabs">
        <Tabs
          value={tab}
          onChange={setTab}
          label={t("friends.title")}
          tabs={[
            { value: "friends", label: t("friends.tabs.friends"), count: snapshot.friends.length },
            { value: "requests", label: t("friends.tabs.requests"), count: snapshot.incoming.length || undefined },
          ]}
        />
      </div>
      <div className="friends-list scroll">
        {tab === "friends" ? (
          <>
            {groups && snapshot.me && (groups.length > 0 || snapshot.friends.length > 0) && <GroupsSection groups={groups} chat={chat} me={snapshot.me.uuid} onOpen={actions.open} onNew={onNewGroup} />}
            <FriendList friends={snapshot.friends} chat={chat} actions={actions} stale={snapshot.stale} />
          </>
        ) : (
          <Requests snapshot={snapshot} />
        )}
      </div>
    </aside>
  );
}

const STATUSES: MyStatus[] = ["online", "busy", "away", "invisible"];

function useSaveSettings() {
  const t = useT();
  const toast = useToast();
  return (patch: { status?: MyStatus; allowRequests?: boolean; lastSeen?: LastSeenRule; gifts?: GiftsRule }) =>
    void api.socialSettings(patch).catch((e) => toast({ tone: "danger", title: t("friends.errors.title"), body: t(errorKey(errorText(e))) }));
}

/** True while the media query matches (kept current as the window changes). */
function useMedia(query: string): boolean {
  const [on, setOn] = useState(() => window.matchMedia(query).matches);
  useEffect(() => {
    const media = window.matchMedia(query);
    const update = () => setOn(media.matches);
    update();
    media.addEventListener("change", update);
    return () => media.removeEventListener("change", update);
  }, [query]);
  return on;
}

/**
 * You: head, name, status as one compact control, and Friends settings. In a narrow window (the side column at its
 * slimmest) Settings is its gear alone, named and with a tooltip, so the name keeps its room.
 */
function MeCard({ me, offline, settingsOpen, onSettings }: { me: Me; offline: boolean; settingsOpen: boolean; onSettings: () => void }) {
  const t = useT();
  const narrow = useMedia("(max-width: 1100px)");
  const save = useSaveSettings();
  const statusAnchor = useRef<HTMLButtonElement>(null);
  const [picking, setPicking] = useState(false);
  return (
    <div className="me-card">
      <FriendHead uuid={me.uuid} name={me.name} size={40} status={offline ? "invisible" : me.status} />
      <div className="me-text">
        <strong>{me.name}</strong>
        <button ref={statusAnchor} type="button" className="me-status" aria-haspopup="menu" aria-expanded={picking} aria-label={t("friends.status.label")} onClick={() => setPicking((o) => !o)}>
          <StatusDot status={offline ? "invisible" : me.status} />
          {offline ? t("friends.offline.short") : t(MY_STATUS_KEYS[me.status])}
          <Icon name="chevronDown" size={13} />
        </button>
      </div>
      {narrow ? (
        <Tooltip label={t("friends.me.settings")} side="bottom">
          <IconButton icon="gear" size="sm" className={`me-settings ${settingsOpen ? "is-on" : ""}`} label={t("friends.me.settings")} aria-expanded={settingsOpen} onClick={onSettings} />
        </Tooltip>
      ) : (
        <Button variant="ghost" size="sm" className={`me-settings ${settingsOpen ? "is-on" : ""}`} aria-expanded={settingsOpen} onClick={onSettings}>
          {t("friends.me.settings")}
        </Button>
      )}
      <Popover anchor={statusAnchor} open={picking} onClose={() => setPicking(false)} label={t("friends.status.label")} className="status-pop">
        <Menu
          onClose={() => setPicking(false)}
          items={STATUSES.map(
            (status): MenuItem => ({
              label: t(MY_STATUS_KEYS[status]),
              hint: status === "invisible" ? t("friends.status.invisibleHint") : undefined,
              icon: <StatusDot status={status} />,
              active: me.status === status,
              onSelect: () => status !== me.status && save({ status }),
            }),
          )}
        />
      </Popover>
    </div>
  );
}

const LAST_SEEN_KEYS = { friends: "friends.settings.choice.friends", nobody: "friends.settings.choice.nobody" } as const;
const GIFTS_KEYS = { everyone: "friends.settings.choice.everyone", friends: "friends.settings.choice.friends", nobody: "friends.settings.choice.nobody" } as const;

/**
 * Friends settings: the same rows, order and words as the game's Friends page. Privacy is saved on the Friends service
 * (so the game and the app agree); Last seen and Gifts only show when the server has them. Notifications and Sounds are
 * this computer's. Linked accounts shows Discord when the Flint Store has Discord linking for this account.
 */
function SettingsSheet({ me, offline, navigate, onClose }: { me: Me; offline: boolean; navigate: Navigate; onClose: () => void }) {
  const t = useT();
  const save = useSaveSettings();
  const { settings, update } = useSettings();
  const uuid = useStoreSelect((s) => (s.activeAccount && !isOffline(s.activeAccount) ? s.activeAccount.uuid : null));
  const [links, setLinks] = useState<ConnectionsView | null>(null);
  const panel = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!uuid) return;
    let live = true;
    void api
      .storeConnections(uuid)
      .then((view) => live && setLinks(forAccount(uuid, view)))
      .catch(() => {});
    return () => {
      live = false;
    };
  }, [uuid]);

  useEffect(() => {
    panel.current?.focus({ preventScroll: true });
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== "Escape" || e.defaultPrevented) return;
      e.preventDefault();
      onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  const discord = links && showConnections(links) ? links.discord : undefined;
  const discordState = discord ? linkStatus(discord) : null;
  return (
    <div ref={panel} className="friends-sheet" role="dialog" aria-label={t("friends.settings.title")} tabIndex={-1}>
      <header className="friends-sheet-head">
        <div>
          <h2>{t("friends.settings.title")}</h2>
          <p>{t("friends.settings.subtitle")}</p>
        </div>
        <IconButton icon="x" label={t("common.close")} onClick={onClose} />
      </header>
      <div className="friends-sheet-body scroll">
        <SheetGroup icon="lock" title={t("friends.settings.privacy")} note={t("friends.settings.privacyNote")}>
          <SheetRow title={t("friends.settings.allowRequests")} desc={t("friends.settings.allowRequestsDesc")}>
            <Switch checked={me.allowRequests} disabled={offline} onChange={(allowRequests) => save({ allowRequests })} label={t("friends.settings.allowRequests")} />
          </SheetRow>
          {me.lastSeen && (
            <SheetRow title={t("friends.settings.lastSeen")} desc={t("friends.settings.lastSeenDesc")} wide>
              <Segmented
                value={me.lastSeen}
                label={t("friends.settings.lastSeen")}
                onChange={(lastSeen) => lastSeen !== me.lastSeen && save({ lastSeen })}
                options={LAST_SEEN_RULES.map((value) => ({ value, label: t(LAST_SEEN_KEYS[value]) }))}
              />
            </SheetRow>
          )}
          {me.gifts && (
            <SheetRow title={t("friends.settings.gifts")} desc={t("friends.settings.giftsDesc")} wide>
              <Segmented
                value={me.gifts}
                label={t("friends.settings.gifts")}
                onChange={(gifts) => gifts !== me.gifts && save({ gifts })}
                options={GIFTS_RULES.map((value) => ({ value, label: t(GIFTS_KEYS[value]) }))}
              />
            </SheetRow>
          )}
        </SheetGroup>
        <SheetGroup icon="bell" title={t("friends.settings.notifications")} note={t("friends.settings.thisComputer")}>
          <SheetRow title={t("friends.settings.online")} desc={t("friends.settings.notifyOnlineDesc")}>
            <Switch checked={settings.friendsNotifyOnline} onChange={(friendsNotifyOnline) => update({ friendsNotifyOnline })} label={t("friends.settings.online")} />
          </SheetRow>
          <SheetRow title={t("friends.settings.messages")} desc={t("friends.settings.messagesDesc")}>
            <Switch checked={settings.friendsNotifyMessages} onChange={(friendsNotifyMessages) => update({ friendsNotifyMessages })} label={t("friends.settings.messages")} />
          </SheetRow>
          <SheetRow title={t("friends.settings.requests")} desc={t("friends.settings.requestsDesc")}>
            <Switch checked={settings.friendsNotifyRequests} onChange={(friendsNotifyRequests) => update({ friendsNotifyRequests })} label={t("friends.settings.requests")} />
          </SheetRow>
        </SheetGroup>
        <SheetGroup icon="volume" title={t("friends.settings.soundsGroup")} note={t("friends.settings.thisComputer")}>
          <SheetRow title={t("friends.settings.sounds")} desc={t("friends.settings.soundsDesc")}>
            <Switch checked={settings.friendsSounds} onChange={(friendsSounds) => update({ friendsSounds })} label={t("friends.settings.sounds")} />
          </SheetRow>
          {!settings.sounds && (
            <button
              type="button"
              className="friends-sheet-note"
              onClick={() => {
                onClose();
                navigate("settings", "audio");
              }}
            >
              {t("friends.settings.soundsOff")}
            </button>
          )}
        </SheetGroup>
        {discord !== undefined && (
          <SheetGroup icon="link" title={t("friends.settings.linked")} note={null}>
            <div className="sheet-row is-linked">
              <span className="sheet-discord">
                <Icon name="discord" size={18} />
              </span>
              <span className="sheet-row-text">
                <strong>{t("connections.discord.name")}</strong>
                <span>
                  {discord
                    ? `${t("friends.settings.linkedAs", { name: discord.displayName ?? discord.username })}${discordState ? ` · ${t(discordState.label)}` : ""}`
                    : t("friends.settings.linkHint")}
                </span>
              </span>
              {discord ? (
                <Badge tone="success">{t("connections.discord.connected")}</Badge>
              ) : (
                <Button
                  size="sm"
                  onClick={() => {
                    onClose();
                    navigate("settings", "accounts");
                  }}
                >
                  {t("friends.settings.linkInSettings")}
                </Button>
              )}
            </div>
          </SheetGroup>
        )}
      </div>
    </div>
  );
}

function SheetGroup({ icon, title, note, children }: { icon: IconName; title: string; note: string | null; children: ReactNode }) {
  return (
    <section className="sheet-group">
      <h3 className="sheet-group-head">
        <Icon name={icon} size={15} />
        <span>{title}</span>
        {note && <small>{note}</small>}
      </h3>
      {children}
    </section>
  );
}

function SheetRow({ title, desc, wide, children }: { title: string; desc: string; wide?: boolean; children: ReactNode }) {
  return (
    <div className={`sheet-row ${wide ? "is-wide" : ""}`}>
      <span className="sheet-row-text">
        <strong>{title}</strong>
        <span>{desc}</span>
      </span>
      {children}
    </div>
  );
}

type Relation = "self" | "friend" | "incoming" | "outgoing" | "none";

/** The add field's results: players on Flint by that name, with Add, Accept, Pending or Message. */
function PlayerSearch({ query, snapshot, onOpen }: { query: string; snapshot: SocialSnapshot; onOpen: (uuid: string) => void }) {
  const t = useT();
  const toast = useToast();
  const { settings } = useSettings();
  const { respond } = useFriends();
  const [results, setResults] = useState<SearchPlayer[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [sent, setSent] = useState<Record<string, true>>({});
  const [again, setAgain] = useState(0);
  const asked = useRef(0);
  const valid = isPlayerName(query);
  // Flint's search starts at 2 characters (the backend refuses one, and counts it against the player's searches).
  const tooShort = valid && query.length < 2;

  useEffect(() => {
    const id = ++asked.current;
    setFailed(false);
    if (!valid || tooShort) {
      setResults([]);
      return;
    }
    setResults(null);
    const timer = window.setTimeout(() => {
      void api
        .socialSearch(query)
        .then((players) => id === asked.current && setResults(players))
        .catch(() => {
          if (id !== asked.current) return;
          setResults([]);
          setFailed(true);
        });
    }, 300);
    return () => window.clearTimeout(timer);
  }, [query, valid, tooShort, again]);

  const add = async (player: SearchPlayer) => {
    setBusy(player.uuid);
    try {
      const result = await api.socialRequest(player.name);
      if (settings.friendsSounds) sound.play("sent");
      if (result === "accepted") toast({ tone: "success", title: t("friends.search.nowFriends", { name: player.name }) });
      else setSent((s) => ({ ...s, [player.uuid]: true }));
    } catch (e) {
      toast({ tone: "danger", title: t("friends.search.failed", { name: player.name }), body: t(errorKey(errorText(e))) });
    } finally {
      setBusy(null);
    }
  };

  const friends = new Set(snapshot.friends.map((f) => f.uuid));
  const outgoing = new Set(snapshot.outgoing.map((r) => r.uuid));
  const incoming = new Map(snapshot.incoming.map((r) => [r.uuid, r]));
  // The snapshot is newer than the search when a request was answered meanwhile.
  const relation = (p: SearchPlayer): Relation =>
    p.relation === "self" ? "self" : friends.has(p.uuid) ? "friend" : incoming.has(p.uuid) ? "incoming" : outgoing.has(p.uuid) || sent[p.uuid] ? "outgoing" : p.relation === "friend" ? "none" : p.relation;

  const subOf = (rel: Relation, player: SearchPlayer) =>
    rel === "self"
      ? t("friends.search.you")
      : rel === "friend"
        ? t("friends.search.friend")
        : rel === "incoming"
          ? t("friends.search.wantsYou")
          : rel === "outgoing"
            ? t("friends.search.sent")
            : player.accepts
              ? t("friends.search.onFlint")
              : t("friends.search.notAccepting");

  return (
    <div className="player-search" aria-live="polite">
      <h2 className="main-heading">{t("friends.search.heading")}</h2>
      {results === null ? (
        <div className="friend-rows" aria-busy="true" aria-label={t("friends.search.searching")}>
          {[46, 38, 52].map((w, i) => (
            <div key={i} className="friend-row is-static is-skeleton is-big">
              <span className="sk fsk-head" />
              <span className="fsk-lines">
                <span className="sk sk-line" style={{ width: `${w}%` }} />
                <span className="sk sk-line" style={{ width: `${w / 2}%` }} />
              </span>
            </div>
          ))}
        </div>
      ) : failed ? (
        <div className="main-state">
          <EmptyState
            icon="wifiOff"
            title={t("friends.search.failedTitle")}
            body={t("friends.errors.offline")}
            action={
              <Button onClick={() => setAgain((n) => n + 1)}>
                {t("common.tryAgain")}
              </Button>
            }
          />
        </div>
      ) : results.length === 0 ? (
        !valid || tooShort ? (
          <p className="main-hint">
            <Icon name="info" size={15} />
            {valid ? t("friends.search.tooShort") : t("friends.search.notAName")}
          </p>
        ) : (
          <div className="main-state">
            <EmptyState icon="search" title={t("friends.search.nothing", { name: query })} body={t("friends.search.notOnFlint", { name: query })} />
          </div>
        )
      ) : (
        <>
          <ul className="friend-rows">
            {results.map((player) => {
              const rel = relation(player);
              const request = incoming.get(player.uuid);
              return (
                <li key={player.uuid} className={`friend-row is-static is-big ${rel === "self" ? "is-self" : ""}`}>
                  <div className="friend-main">
                    <FriendHead uuid={player.uuid} name={player.name} size={40} />
                    <span className="friend-text">
                      <strong>{player.name}</strong>
                      <span className="friend-sub">{subOf(rel, player)}</span>
                    </span>
                  </div>
                  <span className="friend-action">
                    {rel === "none" && (
                      <Button size="sm" variant={player.accepts ? "primary" : "secondary"} disabled={!player.accepts} loading={busy === player.uuid} onClick={() => void add(player)}>
                        {t("friends.search.add")}
                      </Button>
                    )}
                    {rel === "incoming" && request && (
                      <Button
                        size="sm"
                        variant="primary"
                        loading={busy === player.uuid}
                        onClick={() => {
                          setBusy(player.uuid);
                          void respond(request.id, true).finally(() => setBusy(null));
                        }}
                      >
                        {t("friends.requests.accept")}
                      </Button>
                    )}
                    {rel === "outgoing" && <span className="friend-pending">{t("friends.search.pending")}</span>}
                    {rel === "friend" && (
                      <Button size="sm" variant="secondary" onClick={() => onOpen(player.uuid)}>
                        {t("friends.menu.message")}
                      </Button>
                    )}
                  </span>
                </li>
              );
            })}
          </ul>
          <p className="main-hint">
            <Icon name="info" size={15} />
            {t("friends.search.notOnFlintHint")}
          </p>
        </>
      )}
    </div>
  );
}

/** No friends yet: what to do, right here. */
function FirstFriend({ me, onFind }: { me: Me | null; onFind: (query: string) => void }) {
  const t = useT();
  const toast = useToast();
  const [name, setName] = useState("");
  const input = useRef<HTMLInputElement>(null);
  const steps = [t("friends.first.step1"), t("friends.first.step2"), t("friends.first.step3")];
  const copyName = (value: string) =>
    void copyText(value).then(
      () => toast({ tone: "success", title: t("friends.first.copied") }),
      (e) => toast({ tone: "danger", title: errorText(e) }),
    );
  return (
    <div className="first-friend">
      {me && (
        <div className="first-heads" aria-hidden>
          <FriendHead uuid={me.uuid} name={me.name} size={64} />
        </div>
      )}
      <h2>{t("friends.empty.title")}</h2>
      <p className="first-body">
        {t("friends.first.body")}
        <span className="first-need">{t("friends.first.needFlint")}</span>
      </p>
      <form
        className="first-field"
        onSubmit={(e) => {
          e.preventDefault();
          if (name.trim()) onFind(name.trim());
          else input.current?.focus();
        }}
      >
        <Icon name="userPlus" size={18} />
        <input ref={input} autoFocus value={name} maxLength={16} spellCheck={false} autoComplete="off" placeholder={t("friends.first.placeholder")} aria-label={t("friends.first.placeholder")} onChange={(e) => setName(e.target.value)} />
        <Button type="submit" variant="primary" size="sm">
          {t("friends.search.add")}
        </Button>
      </form>
      {/* A plain numbered list, the same as the invite card's "How it works". */}
      <ol className="first-steps invite-how">
        {steps.map((step, i) => (
          <li key={i}>{step}</li>
        ))}
      </ol>
      <InviteCard compact />
      {me && (
        <p className="first-note">
          <Icon name="info" size={14} />
          <span>{t("friends.first.yourName", { name: me.name })}</span>
          <Button size="sm" variant="ghost" onClick={() => copyName(me.name)}>
            {t("friends.first.copy")}
          </Button>
        </p>
      )}
    </div>
  );
}

/** The open chat's "…": the same actions as the list's menu. */
function ChatMore({ friend, actions }: { friend: Friend; actions: Actions }) {
  const t = useT();
  const anchor = useRef<HTMLButtonElement>(null);
  const [open, setOpen] = useState(false);
  return (
    <>
      <Tooltip label={t("friends.menu.label", { name: friend.name })} side="bottom">
        <IconButton ref={anchor} icon="more" size="sm" label={t("friends.menu.label", { name: friend.name })} aria-haspopup="menu" aria-expanded={open} onClick={() => setOpen((o) => !o)} />
      </Tooltip>
      <Popover anchor={anchor} open={open} onClose={() => setOpen(false)} placement="bottom-end" label={friend.name}>
        <Menu
          onClose={() => setOpen(false)}
          items={[
            { label: friend.pinned ? t("friends.menu.unpin") : t("friends.menu.pin"), icon: <Icon name="pin" size={15} />, onSelect: () => actions.pin(friend) },
            { label: t("friends.menu.gift"), icon: <Icon name="gift" size={15} />, onSelect: () => void actions.gift(friend) },
            { type: "separator" },
            { label: t("friends.menu.remove"), icon: <Icon name="trash" size={15} />, danger: true, onSelect: () => actions.remove(friend) },
          ]}
        />
      </Popover>
    </>
  );
}

/** `stale`: the list is the last run's, until the first sync: no status shows, nothing is marked offline. */
function FriendList({ friends, chat, actions, stale }: { friends: Friend[]; chat: string | null; actions: Actions; stale: boolean }) {
  const t = useT();
  const anchor = useRef<HTMLElement | null>(null);
  const [menuFor, setMenuFor] = useState<Friend | null>(null);
  const { pinned, online, offline } = useMemo(() => friendSections(friends), [friends]);
  const openMenu = useCallback((friend: Friend, at: HTMLElement) => {
    anchor.current = at;
    setMenuFor(friend);
  }, []);

  if (friends.length === 0) {
    return (
      <section className="friends-section">
        <h2 className="friends-heading">
          {t("friends.tabs.friends")}
          <span className="friends-count">0</span>
        </h2>
        <p className="friends-hint">{t("friends.list.emptyHint")}</p>
      </section>
    );
  }

  let index = 0;
  const section = (key: "pinned" | "online" | "offline", list: Friend[]) =>
    list.length > 0 && (
      <section key={key} className="friends-section">
        <h2 className="friends-heading">
          {key === "pinned" ? t("friends.list.pinned") : key === "online" ? t("friends.list.online") : stale ? t("friends.list.everyone") : t("friends.list.offline")}
          <span className="friends-count">{list.length}</span>
        </h2>
        <ul className="friend-rows">
          {list.map((friend) => (
            <FriendRow key={friend.uuid} friend={friend} active={chat === friend.uuid} stale={stale} order={index++} onOpen={actions.open} onMenu={openMenu} />
          ))}
        </ul>
      </section>
    );

  return (
    <>
      {section("pinned", pinned)}
      {section("online", online)}
      {section("offline", offline)}
      <Popover anchor={anchor} open={!!menuFor} onClose={() => setMenuFor(null)} placement="bottom-end" label={menuFor?.name ?? t("friends.title")}>
        {menuFor && <FriendMenu friend={menuFor} actions={actions} onClose={() => setMenuFor(null)} />}
      </Popover>
    </>
  );
}

type RowProps = { friend: Friend; active: boolean; stale: boolean; order: number; onOpen: (uuid: string) => void; onMenu: (friend: Friend, at: HTMLElement) => void };

/** One friend in the list. Memoized: a push (a message, typing, another friend's status) re-renders only rows that changed. */
const FriendRow = memo(
  function FriendRow({ friend, active, stale, order, onOpen, onMenu }: RowProps) {
    const t = useT();
    const statusText = useStatusText();
    return (
      <li
        className={`friend-row ${active ? "is-active" : ""} ${!stale && friend.status === "offline" ? "is-offline" : ""}`}
        // The first six rows arrive 25 ms apart; the rest at once.
        style={order < 6 ? ({ "--i": order } as React.CSSProperties) : undefined}
        onContextMenu={(e) => {
          e.preventDefault();
          onMenu(friend, e.currentTarget.querySelector<HTMLElement>(".friend-more") ?? e.currentTarget);
        }}
      >
        <button type="button" className="friend-main" aria-current={active ? "true" : undefined} onClick={() => onOpen(friend.uuid)}>
          <FriendHead uuid={friend.uuid} name={friend.name} size={40} status={stale ? undefined : friend.status} />
          <span className="friend-text">
            <strong>{friend.name}</strong>
            <span className={`friend-sub ${!stale && friend.inGame && friend.status !== "offline" ? "is-playing" : ""}`}>
              {!stale && friend.inGame && friend.status !== "offline" && <Icon name="gamepad" size={14} />}
              {stale ? t("friends.list.connecting") : statusText(friend)}
            </span>
          </span>
          {friend.unread > 0 && (
            <span className="friend-unread" aria-label={t("friends.list.unread", { count: friend.unread })}>
              {friend.unread > 99 ? "99+" : friend.unread}
            </span>
          )}
        </button>
        <button type="button" className="friend-more" aria-label={t("friends.menu.label", { name: friend.name })} aria-haspopup="menu" onClick={(e) => onMenu(friend, e.currentTarget)}>
          <Icon name="more" size={15} />
        </button>
      </li>
    );
  },
  (a, b) => a.active === b.active && a.stale === b.stale && a.order === b.order && a.onOpen === b.onOpen && a.onMenu === b.onMenu && sameFriend(a.friend, b.friend),
);

export function FriendMenu({ friend, actions, onClose }: { friend: Friend; actions: Actions; onClose: () => void }) {
  const t = useT();
  return (
    <Menu
      onClose={onClose}
      items={[
        { label: t("friends.menu.message"), icon: <Icon name="chat" size={15} />, onSelect: () => actions.open(friend.uuid) },
        { label: friend.pinned ? t("friends.menu.unpin") : t("friends.menu.pin"), icon: <Icon name="pin" size={15} />, onSelect: () => actions.pin(friend) },
        { label: t("friends.menu.gift"), icon: <Icon name="gift" size={15} />, onSelect: () => void actions.gift(friend) },
        { type: "separator" },
        { label: t("friends.menu.remove"), icon: <Icon name="trash" size={15} />, danger: true, onSelect: () => actions.remove(friend) },
      ]}
    />
  );
}

function Requests({ snapshot }: { snapshot: SocialSnapshot }) {
  const t = useT();
  const toast = useToast();
  const { respond } = useFriends();
  const [busy, setBusy] = useState<string | null>(null);
  const run = async (key: string, work: () => Promise<void>) => {
    setBusy(key);
    try {
      await work();
    } finally {
      setBusy(null);
    }
  };
  const cancel = (request: FriendRequest) =>
    run(`cancel-${request.id}`, () => api.socialCancel(request.id).catch((e) => toast({ tone: "danger", title: t("friends.requests.failed"), body: t(errorKey(errorText(e))) })));

  if (snapshot.incoming.length === 0 && snapshot.outgoing.length === 0) {
    return (
      <section className="friends-section">
        <p className="friends-hint">{t("friends.requests.none")}</p>
      </section>
    );
  }

  // Long form ("2 days ago"): the row has the width for it, and "2 d" reads as shorthand.
  const when = (request: FriendRequest) => (request.at ? whenText(request.at / 1000) : null);
  return (
    <>
      {snapshot.incoming.length > 0 && (
        <section className="friends-section">
          <h2 className="friends-heading">
            {t("friends.requests.received")}
            <span className="friends-count">{snapshot.incoming.length}</span>
          </h2>
          <ul className="friend-rows">
            {snapshot.incoming.map((request) => {
              const at = when(request);
              return (
                <li key={`${request.uuid}-${request.id}`} className="friend-row is-static is-request">
                  <FriendHead uuid={request.uuid} name={request.name} size={40} />
                  <span className="friend-text">
                    <strong>{request.name}</strong>
                    <span className="friend-sub">{at ? t("friends.requests.wantsAt", { time: at }) : t("friends.requests.wants")}</span>
                    <span className="request-actions">
                      <Button size="sm" variant="primary" loading={busy === `yes-${request.id}`} disabled={!!busy} onClick={() => void run(`yes-${request.id}`, () => respond(request.id, true))}>
                        {t("friends.requests.accept")}
                      </Button>
                      <Button
                        size="sm"
                        variant="ghost"
                        aria-label={t("friends.requests.declineName", { name: request.name })}
                        loading={busy === `no-${request.id}`}
                        disabled={!!busy}
                        onClick={() => void run(`no-${request.id}`, () => respond(request.id, false))}
                      >
                        {t("friends.requests.decline")}
                      </Button>
                    </span>
                  </span>
                </li>
              );
            })}
          </ul>
        </section>
      )}
      {snapshot.outgoing.length > 0 && (
        <section className="friends-section">
          <h2 className="friends-heading">
            {t("friends.requests.sent")}
            <span className="friends-count">{snapshot.outgoing.length}</span>
          </h2>
          <ul className="friend-rows">
            {snapshot.outgoing.map((request) => {
              const at = when(request);
              return (
                <li key={`${request.uuid}-${request.id}`} className="friend-row is-static is-request">
                  <FriendHead uuid={request.uuid} name={request.name} size={40} />
                  <span className="friend-text">
                    <strong>{request.name}</strong>
                    <span className="friend-sub">{at ? t("friends.requests.sentAt", { time: at }) : t("friends.requests.waiting")}</span>
                    {/* Cancel on its own line, where Accept sits in a received request. */}
                    <span className="request-actions">
                      <Button size="sm" variant="secondary" loading={busy === `cancel-${request.id}`} disabled={!!busy} onClick={() => void cancel(request)}>
                        {t("friends.requests.cancel")}
                      </Button>
                    </span>
                  </span>
                </li>
              );
            })}
          </ul>
        </section>
      )}
    </>
  );
}

/** While Friends connects: the page's shape, quietly. */
function FriendsSkeleton() {
  const t = useT();
  return (
    <div className="page-body friends-page" aria-busy="true">
      <PageHead subtitle={t("friends.connecting")} />
      <div className="friends-cols">
        <aside className="friends-side">
          <div className="me-card is-skeleton">
            <span className="sk fsk-head" />
            <span className="fsk-lines">
              <span className="sk sk-line" style={{ width: "55%" }} />
              <span className="sk sk-line" style={{ width: "35%" }} />
            </span>
          </div>
          <span className="sk fsk-field" />
          <span className="sk fsk-field" />
          <div className="friends-list">
            {[62, 48, 70, 54, 40].map((w, i) => (
              <div key={i} className="friend-row is-static is-skeleton">
                <span className="sk fsk-head" />
                <span className="fsk-lines">
                  <span className="sk sk-line" style={{ width: `${w}%` }} />
                  <span className="sk sk-line" style={{ width: `${w / 2}%` }} />
                </span>
              </div>
            ))}
          </div>
        </aside>
        <section className="friends-main is-skeleton" aria-label={t("friends.connecting")} />
      </div>
    </div>
  );
}
