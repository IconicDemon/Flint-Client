import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { api, errorText, subscribe } from "../../lib/api";
import { attachErrorKey, createUploadStore, fileFailure, filesSwitch, type UploadStore, type UploadView } from "../../lib/attachments";
import { useT } from "../../lib/i18n";
import { useSettings } from "../../lib/settings";
import { asChatMessage, INVITES_CHANGED, type GroupMessage } from "../../lib/groups";
import { badgeCount, EMPTY_SNAPSHOT, errorKey, messagePreview, type ChatMessage, type PendingFile, type PendingMessage, type SocialEvent, type SocialSnapshot } from "../../lib/social";
import { sound } from "../../lib/sound";
import { useStoreSelect } from "../../lib/store";
import { useToast } from "../../ui/overlays";
import type { Navigate } from "../shell/Shell";
import { FriendHead } from "./FriendHead";

type View = { open: boolean; chat: string | null };

type FriendsContext = {
  snapshot: SocialSnapshot;
  /** The backend's snapshot arrived at least once. */
  loaded: boolean;
  badge: number;
  /** Sends on their way (or failed), per the friend they go to. */
  pending: PendingMessage[];
  /** Sends the server confirmed that the next snapshot may not have yet. */
  confirmed: ChatMessage[];
  /** The same for group sends (lib/groups.ts). */
  groupConfirmed: GroupMessage[];
  send: (to: string, body: string, sensitive: boolean) => void;
  /** A message to a group: `to` is the group's id (pending rows carry `group: true`). */
  sendToGroup: (group: string, body: string, sensitive: boolean) => void;
  sendFileToGroup: (group: string, file: PendingFile, body: string, sensitive: boolean) => void;
  /** A file (checked) with an optional message: uploaded with progress in `uploads`, then sent. */
  sendFile: (to: string, file: PendingFile, body: string, sensitive: boolean) => void;
  /** Stops a file on its way (its message disappears). */
  cancelUpload: (clientId: string) => void;
  /** Uploads' progress ("social:upload"), per send's clientId; read by the row that shows it. */
  uploads: UploadStore;
  retry: (key: string) => void;
  discard: (key: string) => void;
  /** The Friends page says whether it is open, and which chat. */
  setView: (view: View) => void;
  respond: (id: number | string, accept: boolean) => Promise<void>;
};

const Context = createContext<FriendsContext | null>(null);

/** The same, or null outside the window's Friends (a page shown before sign-in, a test). */
export function useFriendsMaybe(): FriendsContext | null {
  return useContext(Context);
}

export function useFriends(): FriendsContext {
  const ctx = useContext(Context);
  if (!ctx) throw new Error("FriendsProvider missing");
  return ctx;
}

/** "X is online" only matters now: one that waited behind other toasts longer than this is dropped unseen (message toasts wait). */
const ONLINE_STALE_MS = 5000;
/** Several messages in one sync from one friend make one note. */
const BATCH_MS = 80;

/**
 * A text send that didn't get through for a passing reason is tried again on its own, after these waits, before "Not sent"
 * shows (its client id makes a retry safe: the server never stores it twice).
 */
const QUIET_RETRIES_MS = [700, 2000];
const PASSING = new Set(["offline", "unavailable", "invalid"]);
const wait = (ms: number) => new Promise<void>((done) => window.setTimeout(done, ms));

/**
 * Friends for the whole window: the backend's state, the sidebar's count, and the notes and sounds for what happens while
 * Flint is open (a request, an accepted request, a message for a chat that isn't open, a friend coming online). The
 * backend never reports anything for its first sync, so opening Flint is silent.
 */
export function FriendsProvider({ navigate, children }: { navigate: Navigate; children: ReactNode }) {
  const t = useT();
  const toast = useToast();
  const { settings } = useSettings();
  const activeUuid = useStoreSelect((s) => s.activeAccount?.uuid ?? null);
  const [snapshot, setSnapshot] = useState<SocialSnapshot>(EMPTY_SNAPSHOT);
  const [loaded, setLoaded] = useState(false);
  const [pending, setPending] = useState<PendingMessage[]>([]);
  const [confirmed, setConfirmed] = useState<ChatMessage[]>([]);
  const [groupConfirmed, setGroupConfirmed] = useState<GroupMessage[]>([]);
  const pendingNow = useRef(pending);
  pendingNow.current = pending;
  /** Per friend or group, the send going now: the next one goes after it, so messages arrive in the order they were typed. */
  const lanes = useRef(new Map<string, Promise<void>>());
  const [uploads] = useState(createUploadStore);
  const view = useRef<View>({ open: false, chat: null });
  const prefs = useRef(settings);
  prefs.current = settings;
  const latest = useRef({ t, toast, navigate });
  latest.current = { t, toast, navigate };

  useEffect(() => {
    let live = true;
    void api
      .socialSnapshot()
      .then((s) => {
        if (!live) return;
        setSnapshot(s);
        setLoaded(true);
      })
      .catch(() => {});
    const off = subscribe<SocialSnapshot>("social:update", (s) => {
      setSnapshot(s);
      setLoaded(true);
    });
    return () => {
      live = false;
      off();
    };
  }, []);

  // Uploads' progress: kept outside React state, so only the row showing one re-renders as it moves. A finished one is
  // forgotten a little later (its message has arrived by then).
  useEffect(
    () =>
      subscribe<UploadView>("social:upload", (upload) => {
        uploads.set(upload);
        if (upload.state === "done") window.setTimeout(() => uploads.forget(upload.clientId), 10_000);
      }),
    [uploads],
  );

  // Another account chosen: Friends follows at once (the first one is picked up by the backend on its own).
  const firstAccount = useRef(true);
  useEffect(() => {
    if (firstAccount.current) {
      firstAccount.current = false;
      return;
    }
    void api.socialRefresh().catch(() => {});
  }, [activeUuid]);

  // Confirmed sends the snapshot now has are dropped.
  useEffect(() => {
    setConfirmed((list) => {
      const next = list.filter((m) => !snapshot.conversations[m.to]?.messages.some((x) => x.id === m.id));
      return next.length === list.length ? list : next;
    });
    setGroupConfirmed((list) => {
      const next = list.filter((m) => !snapshot.groups?.chats[m.group]?.messages.some((x) => x.id === m.id) && (snapshot.groups?.list.some((g) => g.id === m.group) ?? false));
      return next.length === list.length ? list : next;
    });
  }, [snapshot]);

  const respond = useCallback(async (id: number | string, accept: boolean) => {
    const { t, toast } = latest.current;
    try {
      await api.socialRespond(id, accept);
    } catch (e) {
      // Accepting when they have no room left: the request stays for later.
      const code = errorText(e);
      toast({ background: true, tone: "danger", title: t("friends.requests.failed"), body: t(accept && code === "not_accepting" ? "friends.errors.theyAreFull" : errorKey(code)) });
    }
  }, []);

  const attempt = useCallback(
    async (item: PendingMessage) => {
      for (let tries = 0; ; tries++) {
        try {
          // A file goes up first (a retry after it did only sends the message: the backend keeps the upload for its clientId).
          if (item.group) {
            const message = await (item.file ? api.socialGroupAttachSend(item.to, item.file.path, item.body, item.clientId, item.sensitive) : api.socialGroupSend(item.to, item.body, item.sensitive, item.clientId));
            setGroupConfirmed((list) => [...list.filter((m) => m.id !== message.id), message]);
          } else {
            const message = await (item.file ? api.socialAttachSend(item.to, item.file.path, item.body, item.clientId, item.sensitive) : api.socialSend(item.to, item.body, item.sensitive, item.clientId));
            // The client id stays with it, so its row stays the same row (lib/social rowKey).
            const sent = message.clientId ? message : { ...message, clientId: item.clientId };
            setConfirmed((list) => [...list.filter((m) => m.id !== sent.id), sent]);
          }
          setPending((list) => list.filter((x) => x.key !== item.key));
          return;
        } catch (e) {
          const code = errorText(e);
          if (!item.file && PASSING.has(code) && tries < QUIET_RETRIES_MS.length) {
            await wait(QUIET_RETRIES_MS[tries]);
            // Discarded meanwhile: nothing more to send.
            if (pendingNow.current.some((x) => x.key === item.key)) continue;
            return;
          }
          const outcome = item.file ? fileFailure(code) : { toast: true, filesOff: false, remove: false };
          if (outcome.remove) {
            setPending((list) => list.filter((x) => x.key !== item.key));
            uploads.forget(item.clientId);
            return;
          }
          setPending((list) => list.map((x) => (x.key === item.key ? { ...x, failed: true, error: code } : x)));
          // No attachment routes on the Store yet: the attach button goes away and the row says why; no toast.
          if (outcome.filesOff) filesSwitch.set(false);
          if (!outcome.toast) return;
          const { t, toast } = latest.current;
          toast({ background: true, tone: "danger", title: t("friends.chat.notSent"), body: t(item.file ? attachErrorKey(code, errorKey) : errorKey(code)) });
          return;
        }
      }
    },
    [uploads],
  );

  const deliver = useCallback(
    (item: PendingMessage) => {
      // A file's upload can take a while: it never holds up the text sent after it.
      if (item.file) {
        void attempt(item);
        return;
      }
      // Whatever happened to the one before, this one goes. (A group's lane and a friend's never share a key.)
      const key = `${item.group ? "group" : "friend"}:${item.to}`;
      const lane = (lanes.current.get(key) ?? Promise.resolve()).then(
        () => attempt(item),
        () => attempt(item),
      );
      lanes.current.set(key, lane);
      void lane.finally(() => {
        if (lanes.current.get(key) === lane) lanes.current.delete(key);
      });
    },
    [attempt],
  );

  const queue = useCallback(
    (to: string, body: string, sensitive: boolean, file?: PendingFile, group?: boolean) => {
      const item: PendingMessage = { key: `p${Date.now().toString(36)}${Math.random().toString(36).slice(2, 7)}`, clientId: crypto.randomUUID(), to, body, sensitive, at: Date.now(), failed: false, file, ...(group ? { group } : {}) };
      setPending((list) => [...list, item]);
      if (prefs.current.friendsSounds) sound.play("sent");
      deliver(item);
    },
    [deliver],
  );
  const send = useCallback((to: string, body: string, sensitive: boolean) => queue(to, body, sensitive), [queue]);
  const sendFile = useCallback((to: string, file: PendingFile, body: string, sensitive: boolean) => queue(to, body, sensitive, file), [queue]);
  const sendToGroup = useCallback((group: string, body: string, sensitive: boolean) => queue(group, body, sensitive, undefined, true), [queue]);
  const sendFileToGroup = useCallback((group: string, file: PendingFile, body: string, sensitive: boolean) => queue(group, body, sensitive, file, true), [queue]);
  const cancelUpload = useCallback((clientId: string) => void api.socialAttachCancel(clientId).catch(() => {}), []);

  const retry = useCallback(
    (key: string) => {
      setPending((list) => {
        const item = list.find((x) => x.key === key);
        if (item) queueMicrotask(() => deliver(item));
        return list.map((x) => (x.key === key ? { ...x, failed: false, error: undefined } : x));
      });
    },
    [deliver],
  );

  const discard = useCallback((key: string) => setPending((list) => list.filter((x) => x.key !== key)), []);

  const setView = useCallback((next: View) => {
    view.current = next;
  }, []);

  // What happened, as notes and sounds.
  const batch = useRef<Map<string, { name: string; messages: ChatMessage[]; group?: { title: string; from: string } }>>(new Map());
  const timer = useRef<number | undefined>(undefined);
  useEffect(() => {
    const head = (uuid: string, name: string) => <FriendHead uuid={uuid} name={name} size={30} />;
    const flushMessages = () => {
      const { t, toast, navigate } = latest.current;
      const quiet = !prefs.current.friendsSounds;
      for (const [from, { name, messages, group }] of batch.current) {
        const last = messages[messages.length - 1];
        const reading = view.current.open && view.current.chat === from && document.hasFocus();
        if (reading) {
          if (!quiet) sound.play("message");
          continue;
        }
        // Message notes off (Friends settings): no note, the sound still plays; the count in the list and the sidebar shows it.
        if (!prefs.current.friendsNotifyMessages) {
          if (!quiet) sound.play("message");
          continue;
        }
        const said = messagePreview(last);
        const text = "key" in said ? t(said.key) : said.text;
        // A group's note: the group's name, the sender before the text.
        const preview = group ? `${name || t("friends.toast.someone")}: ${text}` : text;
        toast({
          background: true,
          tone: "neutral",
          title: group ? group.title : name || t("friends.toast.someone"),
          body: messages.length > 1 ? t("friends.toast.messages", { count: messages.length, preview }) : preview,
          icon: group ? head(group.from, name) : head(from, name),
          sound: quiet ? null : "message",
          action: { label: t("friends.toast.reply"), onClick: () => navigate("friends", from) },
        });
      }
      batch.current.clear();
    };
    return subscribe<SocialEvent>("social:event", (event) => {
      const { t, toast, navigate } = latest.current;
      const quiet = !prefs.current.friendsSounds;
      switch (event.kind) {
        case "request":
          if (!prefs.current.friendsNotifyRequests) break;
          toast({
            background: true,
            tone: "neutral",
            title: t("friends.toast.request", { name: event.name }),
            name: event.name,
            body: t("friends.toast.requestBody"),
            // The bell lists the request from the friends list itself.
            listed: true,
            icon: head(event.uuid, event.name),
            // The kind stays visible when the crowded bar drops the words ("Ashwyn · Accept").
            badge: "userPlus",
            sound: quiet ? null : "request",
            actions: [
              { label: t("friends.requests.accept"), primary: true, onClick: () => void respond(event.id, true) },
              { label: t("friends.requests.decline"), onClick: () => void respond(event.id, false) },
            ],
          });
          break;
        case "accepted":
          if (!prefs.current.friendsNotifyRequests) break;
          toast({
            background: true,
            tone: "neutral",
            title: t("friends.toast.accepted", { name: event.name }),
            name: event.name,
            body: t("friends.toast.acceptedBody"),
            icon: head(event.uuid, event.name),
            sound: quiet ? null : "request",
            action: { label: t("friends.toast.sayHi"), onClick: () => navigate("friends", event.uuid) },
          });
          break;
        case "online":
          if (!prefs.current.friendsNotifyOnline) break;
          toast({ background: true, tone: "neutral", title: t("friends.toast.online", { name: event.name }), name: event.name, icon: head(event.uuid, event.name), sound: quiet ? null : "online", staleAfter: ONLINE_STALE_MS });
          break;
        case "message": {
          const from = event.message.from;
          const entry = batch.current.get(from) ?? { name: event.name, messages: [] };
          entry.messages.push(event.message);
          batch.current.set(from, entry);
          window.clearTimeout(timer.current);
          timer.current = window.setTimeout(flushMessages, BATCH_MS);
          break;
        }
        case "invite":
          // The invite card reads its view again; a friend signing up or counting is worth a note too.
          window.dispatchEvent(new Event(INVITES_CHANGED));
          if (event.state === "joined" || event.state === "counted") {
            toast({
              background: true,
              tone: event.state === "counted" ? "success" : "neutral",
              title: t(event.state === "counted" ? "groups.invite.toast.counted" : "groups.invite.toast.joined", { name: event.name }),
              icon: head(event.uuid, event.name),
              sound: quiet ? null : "request",
              action: { label: t("groups.invite.toast.open"), onClick: () => navigate("friends") },
            });
          }
          break;
        case "groupMessage": {
          // The backend sends none for a muted group, nor the player's own (groups.rs place_group_messages).
          const entry = batch.current.get(event.group) ?? { name: event.name, messages: [], group: { title: event.title, from: event.message.from ?? "" } };
          entry.name = event.name;
          entry.messages.push(asChatMessage(event.message));
          if (entry.group) entry.group.from = event.message.from ?? entry.group.from;
          batch.current.set(event.group, entry);
          window.clearTimeout(timer.current);
          timer.current = window.setTimeout(flushMessages, BATCH_MS);
          break;
        }
      }
    });
  }, [respond]);

  const value = useMemo<FriendsContext>(
    () => ({ snapshot, loaded, badge: badgeCount(snapshot), pending, confirmed, groupConfirmed, send, sendFile, sendToGroup, sendFileToGroup, cancelUpload, uploads, retry, discard, setView, respond }),
    [snapshot, loaded, pending, confirmed, groupConfirmed, send, sendFile, sendToGroup, sendFileToGroup, cancelUpload, uploads, retry, discard, setView, respond],
  );
  return <Context.Provider value={value}>{children}</Context.Provider>;
}

/** The number on the sidebar's Friends button: pending requests and unread messages, hidden at 0. */
export function FriendsBadge() {
  const { badge } = useFriends();
  if (badge <= 0) return null;
  return (
    <span className="rail-badge" aria-hidden>
      {badge > 9 ? "9+" : badge}
    </span>
  );
}
