import { useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { api, isOffline } from "../../lib/api";
import { dailyWeek, DAILY_SCHEDULE } from "../../lib/dailyWeek";
import { relativeTime } from "../../lib/format";
import { useT } from "../../lib/i18n";
import { collectNotes, loadRead, markAllRead, markRead, saveRead, unreadCount, type GiftSource, type Note } from "../../lib/notifications";
import { rewardDayAt } from "../../lib/rewardDay";
import { useStoreSelect } from "../../lib/store";
import type { StoreWallet } from "../../lib/storeSync";
import { installAndRestart, startUpdate, useUpdates } from "../../lib/updater";
import { Button } from "../../ui/controls";
import { Icon, type IconName } from "../../ui/Icon";
import { MeritIcon } from "../../ui/MeritIcon";
import { FlintMark } from "../../ui/Logo";
import { OPEN_NOTES_EVENT, Popover, useToastInbox, type ListedToast } from "../../ui/overlays";
import { FriendHead } from "../friends/FriendHead";
import { useFriends } from "../friends/FriendsProvider";
import type { Navigate } from "./Shell";

/** The wallet (the daily reward's state) is asked again after this long, and each time the panel opens. */
const WALLET_EVERY_MS = 30 * 60 * 1000;

/** The Store's last answer for the account (its owned items, the gifts among them), kept by the Store page's data. */
async function giftsOf(uuid: string): Promise<GiftSource[]> {
  const { lastViews } = await import("../wardrobe/useStoreData");
  return lastViews.get(uuid)?.inventory?.owned ?? [];
}

/** The last wallet and gifts per account, so the bell keeps its count when the top bar is drawn again (the Store's
 * own top bar): it never drops to nothing for the first seconds of a page (review v4, P2-10). */
const lastSeen = new Map<string, { wallet: StoreWallet | null; gifts: GiftSource[] }>();

/**
 * The top bar's bell (1.0.9): friend requests, world invites, Store gifts, the daily reward waiting and a Flint update, in
 * one list; only what the launcher already receives (lib/notifications.ts). A dot with the count of unread ones; "Mark
 * all as read"; a note opened counts as read. What was read is kept on this computer, per account.
 */
export function NotificationsBell({ navigate }: { navigate: Navigate }) {
  const t = useT();
  const account = useStoreSelect((s) => s.activeAccount);
  const uuid = account && !isOffline(account) && !account.qa ? account.uuid : null;
  const { snapshot, respond } = useFriends();
  const update = useUpdates();
  const gameRunning = useStoreSelect((s) => Object.values(s.states).some((st) => st.state === "running" || st.state === "launching"));
  const [open, setOpen] = useState(false);
  const [read, setRead] = useState<string[]>(() => loadRead(uuid));
  const [wallet, setWalletState] = useState<StoreWallet | null>(() => (uuid ? (lastSeen.get(uuid)?.wallet ?? null) : null));
  const [gifts, setGiftsState] = useState<GiftSource[]>(() => (uuid ? (lastSeen.get(uuid)?.gifts ?? []) : []));
  const setWallet = (w: StoreWallet | null) => {
    setWalletState(w);
    if (uuid) lastSeen.set(uuid, { gifts: lastSeen.get(uuid)?.gifts ?? [], wallet: w });
  };
  const setGifts = (g: GiftSource[]) => {
    setGiftsState(g);
    if (uuid) lastSeen.set(uuid, { wallet: lastSeen.get(uuid)?.wallet ?? null, gifts: g });
  };
  const [answering, setAnswering] = useState<string | null>(null);
  const anchor = useRef<HTMLButtonElement>(null);
  // The toasts that waited behind the one shown: once the panel is open they're listed here and stop replaying.
  const inbox = useToastInbox();
  const { take, waiting } = inbox;
  useEffect(() => {
    if (open && waiting > 0) take();
  }, [open, waiting, take]);

  useEffect(() => setRead(loadRead(uuid)), [uuid]);
  // A toast's "+N" (the toasts waiting behind it) opens this panel.
  useEffect(() => {
    const show = () => setOpen(true);
    window.addEventListener(OPEN_NOTES_EVENT, show);
    return () => window.removeEventListener(OPEN_NOTES_EVENT, show);
  }, []);

  // The wallet and the gifts: a little after start-up, every half hour, and when the panel opens.
  useEffect(() => {
    setWalletState(uuid ? (lastSeen.get(uuid)?.wallet ?? null) : null);
    setGiftsState(uuid ? (lastSeen.get(uuid)?.gifts ?? []) : []);
    if (!uuid) return;
    let live = true;
    const load = () => {
      void api
        .storeWallet(uuid)
        .then((w) => live && setWallet(w))
        .catch(() => {});
      void giftsOf(uuid)
        .then((g) => live && setGifts(g))
        .catch(() => {});
    };
    const first = window.setTimeout(load, 4000);
    const every = window.setInterval(load, WALLET_EVERY_MS);
    return () => {
      live = false;
      window.clearTimeout(first);
      window.clearInterval(every);
    };
  }, [uuid]);
  useEffect(() => {
    if (!open || !uuid) return;
    void giftsOf(uuid)
      .then(setGifts)
      .catch(() => {});
  }, [open, uuid]);

  // Collected today: at the next 4:00 PM Pacific the list is worked out again, so "Daily reward ready" shows on time
  // instead of at the next wallet poll.
  const [turn, setTurn] = useState(0);
  const turnAt = useMemo(() => (wallet ? dailyWeek(wallet.ledger, new Date()).nextAt : null), [wallet, turn]);
  useEffect(() => {
    if (!turnAt) return;
    const wait = Math.max(0, turnAt - Date.now()) + 1000;
    if (wait > 2_147_000_000) return;
    const timer = window.setTimeout(() => setTurn((n) => n + 1), wait);
    return () => window.clearTimeout(timer);
  }, [turnAt]);

  const now = Date.now();
  const notes = useMemo(() => {
    const week = wallet ? dailyWeek(wallet.ledger, new Date(now)) : null;
    const nextDay = week ? week.days.find((d) => d.state === "today") : null;
    const names = Object.fromEntries(snapshot.friends.map((f) => [f.uuid, f.name]));
    return collectNotes({
      me: snapshot.me?.uuid ?? uuid,
      requests: snapshot.phase === "ready" ? snapshot.incoming : [],
      names,
      conversations: snapshot.phase === "ready" ? snapshot.conversations : {},
      gifts,
      rewardReady: week && !week.today && nextDay ? { day: rewardDayAt(now), amount: DAILY_SCHEDULE[nextDay.day - 1] } : null,
      // A Flint update is the top bar's Update chip only: one way in, never a second row here (launcher audit B2).
      update: null,
      now,
    });
    // `now` moves with each render; the list only needs to follow its sources.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [snapshot, gifts, wallet, update, uuid, turn]);
  const unread = unreadCount(notes, read);

  const keep = (next: string[]) => {
    setRead(next);
    saveRead(uuid, next);
  };
  const close = () => setOpen(false);
  const openNote = (note: Note) => {
    keep(markRead(note.id, read));
    close();
    if (note.kind === "invite") navigate("friends", note.uuid);
    else if (note.kind === "request") navigate("friends");
    else if (note.kind === "gift" || note.kind === "reward") navigate("store");
    else if (note.kind === "update") {
      // Downloaded already: restart into it (refused while Minecraft runs); otherwise the download starts and the top
      // bar's Update chip shows its progress.
      if (update.phase === "ready") void installAndRestart(gameRunning);
      else startUpdate();
    }
  };
  const answer = async (note: Extract<Note, { kind: "request" }>, accept: boolean) => {
    setAnswering(note.id);
    try {
      await respond(note.requestId, accept);
      keep(markRead(note.id, read));
    } finally {
      setAnswering(null);
    }
  };

  // Toasts held back while a dialog is open count on the bell too, until they play.
  const count = unread + inbox.held;
  const label = count > 0 ? t("notes.openCount", { count }) : t("notes.title");
  return (
    <>
      <button
        ref={anchor}
        type="button"
        className={`note-bell ${open ? "is-open" : ""} ${count > 0 ? "has-unread" : ""}`}
        aria-label={label}
        title={label}
        aria-haspopup="dialog"
        aria-expanded={open}
        onClick={() => setOpen((o) => !o)}
      >
        <Icon name="bell" size={17} />
        {count > 0 && <span className="note-bell-count">{count > 9 ? "9+" : count}</span>}
      </button>
      <Popover anchor={anchor} open={open} onClose={close} label={t("notes.title")} placement="bottom-end" className="note-panel">
        <header className="note-head">
          <h2>{t("notes.title")}</h2>
          <button type="button" className="note-markall" disabled={unread === 0} onClick={() => keep(markAllRead(notes, read))}>
            {t("notes.markAll")}
          </button>
        </header>
        {notes.length === 0 && inbox.recent.length === 0 ? (
          <div className="note-empty">
            <span className="note-empty-icon" aria-hidden>
              <Icon name="bell" size={20} />
            </span>
            <strong>{t("notes.empty.title")}</strong>
            <span>{t("notes.empty.body")}</span>
          </div>
        ) : (
          <ul className="note-list">
            {inbox.recent.length > 0 && (
              <li className="note-section">
                <span>{t("notes.recent")}</span>
                <button type="button" className="note-markall" onClick={inbox.clear}>
                  {t("notes.clearRecent")}
                </button>
              </li>
            )}
            {inbox.recent.map((toast) => (
              <li key={toast.id} className="note-row is-toast">
                <ToastRow toast={toast} onDone={close} />
              </li>
            ))}
            {notes.map((note) => (
              <li key={note.id} className={`note-row is-${note.kind} ${read.includes(note.id) ? "is-read" : "is-unread"}`}>
                <NoteRow note={note} updateReady={update.phase === "ready"} onOpen={() => openNote(note)} busy={answering === note.id} onAnswer={note.kind === "request" ? (accept) => void answer(note, accept) : undefined} />
              </li>
            ))}
          </ul>
        )}
      </Popover>
    </>
  );
}

/** A toast the panel took from the queue: what it said, and its follow-up (Reply, Say hi, Show in folder) on click. */
function ToastRow({ toast, onDone }: { toast: ListedToast; onDone: () => void }) {
  const actions = toast.actions?.length ? toast.actions : toast.action ? [toast.action] : [];
  const body = (
    <>
      <span className={`note-visual is-toast is-${toast.tone}`}>{toast.icon ?? <Icon name={toast.tone === "danger" ? "alert" : toast.tone === "success" ? "check" : "info"} size={17} />}</span>
      <span className="note-text">
        <span className="note-title">{toast.title}</span>
        {toast.body && <span className="note-meta">{toast.body}</span>}
      </span>
      <span className="note-dot" aria-hidden />
    </>
  );
  const run = (onClick: () => void) => {
    onClick();
    onDone();
  };
  if (actions.length > 1) {
    return (
      <div className="note-item">
        {body}
        <span className="note-actions">
          {actions.map((a) => (
            <Button key={a.label} size="sm" variant={a.primary ? "primary" : "secondary"} onClick={() => run(a.onClick)}>
              {a.label}
            </Button>
          ))}
        </span>
      </div>
    );
  }
  if (actions.length === 1) {
    return (
      <button type="button" className="note-item is-link" title={actions[0].label} onClick={() => run(actions[0].onClick)}>
        {body}
      </button>
    );
  }
  return <div className="note-item">{body}</div>;
}

function NoteVisual({ note }: { note: Note }) {
  if (note.kind === "request" || note.kind === "invite") return <FriendHead uuid={note.uuid} name={note.name} size={34} />;
  if (note.kind === "reward")
    return (
      <span className="note-visual is-merit">
        <MeritIcon size={18} />
      </span>
    );
  if (note.kind === "update")
    return (
      <span className="note-visual is-flint">
        <FlintMark size={20} />
      </span>
    );
  const icon: IconName = "gift";
  return (
    <span className="note-visual is-gift">
      <Icon name={icon} size={17} />
    </span>
  );
}

function NoteRow({
  note,
  onOpen,
  onAnswer,
  busy,
  updateReady,
}: {
  note: Note;
  onOpen: () => void;
  onAnswer?: (accept: boolean) => void;
  busy: boolean;
  updateReady: boolean;
}) {
  const t = useT();
  const when = note.at ? relativeTime(Math.floor(note.at / 1000)) : null;
  let title: ReactNode;
  let meta: string | null = when;
  switch (note.kind) {
    case "request":
      title = t("notes.request", { name: note.name });
      break;
    case "invite":
      title = t("notes.invite", { name: note.name || t("friends.toast.someone"), world: note.world });
      meta = [t("notes.inviteMeta", { version: note.mc }), when].filter(Boolean).join(" · ");
      break;
    case "gift":
      title = note.from ? t("notes.gift", { name: note.from, item: note.item }) : t("notes.giftAnon", { item: note.item });
      break;
    case "reward":
      title = t("cosm.daily.waiting");
      meta = t("cosm.daily.howTo");
      break;
    case "update":
      title = t("notes.update", { version: note.version });
      meta = updateReady ? t("shell.update.restart") : t("notes.updateMeta");
      break;
  }
  const body = (
    <>
      <NoteVisual note={note} />
      <span className="note-text">
        <span className="note-title">{title}</span>
        {meta && <span className="note-meta">{meta}</span>}
      </span>
      <span className="note-dot" aria-hidden />
    </>
  );
  if (onAnswer) {
    return (
      <div className="note-item">
        {body}
        <span className="note-actions">
          <Button size="sm" variant="primary" loading={busy} disabled={busy} onClick={() => onAnswer(true)}>
            {t("friends.requests.accept")}
          </Button>
          <Button size="sm" variant="secondary" disabled={busy} onClick={() => onAnswer(false)}>
            {t("friends.requests.decline")}
          </Button>
        </span>
      </div>
    );
  }
  return (
    <button type="button" className="note-item is-link" onClick={onOpen}>
      {body}
    </button>
  );
}
