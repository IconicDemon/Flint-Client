import { lazy, memo, Suspense, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, useSyncExternalStore, type FormEvent, type ReactNode } from "react";
import { api, errorText, onFileDrop } from "../../lib/api";
import { attachErrorKey, codePoints, filesSwitch, guessByName, insertAtCaret, needsTrustNote, type Attachment, type CheckedFile, type UploadStore } from "../../lib/attachments";
import { privateParts, looksPrivate } from "../../lib/credentials";
import { formatLocale, useT } from "../../lib/i18n";
import { emojiOnly } from "../../lib/emoji";
import { dateFormat } from "../../lib/intlCache";
import { useSettings } from "../../lib/settings";
import {
  CHAT_WINDOW_STEP,
  chatItems,
  COUNTER_FROM,
  errorKey,
  isPending,
  MAX_MESSAGE,
  mergeMessages,
  sameChatRow,
  unsent,
  WINDOW_TOP,
  windowStart,
  type ChatItem,
  type ChatMessage,
  type Friend,
  type Me,
  type PendingFile,
  type PendingMessage,
} from "../../lib/social";
import { Button, IconButton, Spinner } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { Modal, Tooltip } from "../../ui/overlays";
import { AttachmentView, FileChip, Lightbox, PendingFileCard, TrustNote, useSaveAttachment } from "./ChatFiles";
import { FriendHead, useStatusText } from "./FriendHead";
import { openAtNewest } from "./chatOpen";
import { NewestJump, useNewestJump } from "./NewestJump";
import { useFriends } from "./FriendsProvider";

const PAGE = 50;

/** The emoji picker and its list: a chunk of their own, fetched the first time the picker is about to open. */
const loadEmojiPicker = () => import("./EmojiPicker");
const EmojiPicker = lazy(loadEmojiPicker);

export const timeText = (ms: number) => dateFormat(formatLocale(), { hour: "numeric", minute: "2-digit" }).format(ms);


/** One conversation: its header, the messages (older ones load on scrolling up) and the composer. `extra`: the page's own header actions. */
export function ChatPanel({ friend, me, onGift, onPin, extra }: { friend: Friend; me: Me; onGift: () => void; onPin: () => void; extra?: ReactNode }) {
  const t = useT();
  const { motionOk } = useSettings();
  const statusText = useStatusText();
  const { snapshot, pending, confirmed, send, sendFile, cancelUpload, uploads, retry, discard } = useFriends();
  const save = useSaveAttachment();
  const [lightbox, setLightbox] = useState<Attachment | null>(null);
  const [dragging, setDragging] = useState(false);
  // The snapshot carries the focused chat in full (social.rs); while it briefly doesn't (the window hidden, a focus on
  // its way), the last copy stays on screen.
  const current = snapshot.conversations[friend.uuid];
  const kept = useRef(current);
  if (current) kept.current = current;
  const conversation = current ?? kept.current;
  const [older, setOlder] = useState<ChatMessage[]>([]);
  const [complete, setComplete] = useState(false);
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [revealed, setRevealed] = useState<Set<string>>(() => new Set());
  // What the backend has for this chat is here: its snapshot is focused on it (a focus publishes at once), or it came
  // with an earlier snapshot. A focus that never answers doesn't hold the chat up for long.
  const [waited, setWaited] = useState(false);
  useEffect(() => {
    const timer = window.setTimeout(() => setWaited(true), 1500);
    return () => window.clearTimeout(timer);
  }, []);
  const arrived = waited || snapshot.focus === friend.uuid || !!conversation;
  // The first page on its way: the "say hi" start shows only once it's known there is nothing to show.
  const [fetched, setFetched] = useState(false);
  const fetching = !conversation?.loaded && !fetched;
  // The first rendered row: a long chat renders only its newest rows until scrolled up (lib/social windowStart).
  const [firstKey, setFirstKey] = useState<string | null>(null);
  const scroller = useRef<HTMLDivElement>(null);
  const pinnedToBottom = useRef(true);
  const restore = useRef<number | null>(null);

  // The latest page, when the backend has none for this friend yet (a restart, or a chat never opened). Once per chat.
  const asked = useRef(false);
  useEffect(() => {
    if (!arrived || asked.current || conversation?.loaded) return;
    asked.current = true;
    void api
      .socialHistory(friend.uuid, null, PAGE)
      .then((page) => page.length < PAGE && setComplete(true))
      .catch(() => {})
      .finally(() => setFetched(true));
  }, [arrived, conversation?.loaded, friend.uuid]);

  const messages = useMemo(
    () => mergeMessages(older, conversation?.messages ?? [], confirmed.filter((m) => m.to === friend.uuid)),
    [older, conversation, confirmed, friend.uuid],
  );
  const mine = useMemo(() => unsent(pending, messages, friend.uuid), [pending, messages, friend.uuid]);
  const typing = snapshot.typing?.includes(friend.uuid) ?? false;
  // "Typing…" for them: at most every 3 s (the backend sends it only while live).
  const typedAt = useRef(0);
  const typed = useCallback(() => {
    const now = Date.now();
    if (now - typedAt.current < 3000) return;
    typedAt.current = now;
    void api.socialTyping(friend.uuid).catch(() => {});
  }, [friend.uuid]);
  const items = useMemo(() => chatItems([...messages, ...mine], me.uuid), [messages, mine, me.uuid]);
  const start = windowStart(items, firstKey);
  const shown = useMemo(() => (start > 0 ? items.slice(start) : items), [items, start]);
  // The window stays where it starts once the chat has rows: new messages add below, nothing above moves.
  useEffect(() => {
    if (firstKey === null && items.length > 0) setFirstKey(items[start].key);
  }, [firstKey, items, start]);
  const fewMessages = conversation?.loaded && messages.length < PAGE;

  // Where the list is against the newest message: the jump back down, and read receipts only for what was seen.
  const jump = useNewestJump(scroller);
  const { arrived: newArrived, atNewest, seesNewest, onScroll: measureNewest, reset: following } = jump;
  // Read: what they sent, once it is in view while this chat is in front of the player.
  const lastTheirs = useMemo(() => {
    for (let i = messages.length - 1; i >= 0; i--) if (messages[i].from === friend.uuid) return messages[i];
    return undefined;
  }, [messages, friend.uuid]);
  // Their messages that came in while the player was scrolled up: the count on the jump.
  const seenTheirs = useRef<number | null | undefined>(undefined);
  useEffect(() => {
    const before = seenTheirs.current;
    seenTheirs.current = lastTheirs?.id ?? null;
    if (before === undefined || !lastTheirs || before === lastTheirs.id || pinnedToBottom.current) return;
    const at = before === null ? -1 : messages.findIndex((m) => m.id === before);
    const n = messages.slice(at + 1).filter((m) => m.from === friend.uuid).length;
    if (n > 0) newArrived(n);
  }, [lastTheirs, messages, friend.uuid, newArrived]);
  useEffect(() => {
    if (!lastTheirs || !atNewest || (lastTheirs.read && friend.unread === 0)) return;
    const mark = () => {
      if (document.hasFocus() && seesNewest()) void api.socialRead(friend.uuid, lastTheirs.id).catch(() => {});
    };
    mark();
    window.addEventListener("focus", mark);
    return () => window.removeEventListener("focus", mark);
  }, [lastTheirs, atNewest, seesNewest, friend.uuid, friend.unread]);

  const opened = useRef(false);
  // Holds the opening position while pictures load; stopped by new messages, the player, or leaving the chat.
  const settle = useRef<(() => void) | null>(null);
  useEffect(() => () => settle.current?.(), []);
  const jumpToNewest = () => {
    const el = scroller.current;
    settle.current?.();
    jump.reset();
    pinnedToBottom.current = true;
    el?.scrollTo({ top: el.scrollHeight, behavior: motionOk ? "smooth" : "auto" });
  };
  // Stays at the newest message unless the player scrolled up; after older ones show, stays where it was.
  useLayoutEffect(() => {
    const el = scroller.current;
    if (!el) return;
    if (restore.current !== null) {
      el.scrollTop = el.scrollHeight - restore.current;
      restore.current = null;
    } else if (pinnedToBottom.current) {
      // Following the newest: no jump while the list scrolls down to it.
      following();
      // The first time there is something to show, open on the newest message; after that, follow new messages.
      if (!opened.current && shown.length > 0) {
        opened.current = true;
        settle.current = openAtNewest(el);
      } else {
        settle.current?.();
        el.scrollTo({ top: el.scrollHeight, behavior: shown.length > 0 && motionOk && el.scrollTop > 0 ? "smooth" : "auto" });
      }
    }
    // Rows came or went: where the newest message is now (no scroll event when the list did not move).
    measureNewest();
  }, [shown, motionOk, measureNewest, following]);

  const loadOlder = async () => {
    const first = messages[0];
    if (!first || complete || loadingOlder || fewMessages) return;
    setLoadingOlder(true);
    try {
      const page = await api.socialHistory(friend.uuid, first.id, PAGE);
      if (page.length < PAGE) setComplete(true);
      const el = scroller.current;
      if (el) restore.current = el.scrollHeight - el.scrollTop;
      setOlder((list) => mergeMessages(page, list));
      setFirstKey(WINDOW_TOP);
    } catch {
      // Tried again on the next scroll.
    } finally {
      setLoadingOlder(false);
    }
  };

  const onScroll = () => {
    const el = scroller.current;
    if (!el) return;
    pinnedToBottom.current = el.scrollHeight - el.scrollTop - el.clientHeight < 80;
    jump.onScroll();
    if (start > 0) {
      // Rows already here first, a screen ahead of reaching them (a few at a time: no hitch); then the server's older pages.
      if (el.scrollTop >= 600) return;
      restore.current = el.scrollHeight - el.scrollTop;
      setFirstKey(items[Math.max(0, start - CHAT_WINDOW_STEP)].key);
    } else if (el.scrollTop < 120) void loadOlder();
  };

  const toggle = useCallback(
    (key: string) =>
      setRevealed((set) => {
        const next = new Set(set);
        if (next.has(key)) next.delete(key);
        else next.add(key);
        return next;
      }),
    [],
  );

  const stickToBottom = useCallback(() => {
    pinnedToBottom.current = true;
  }, []);

  const playing = friend.inGame && friend.status !== "offline";
  return (
    <>
      <header className="chat-head">
        <FriendHead uuid={friend.uuid} name={friend.name} size={44} status={friend.status} />
        <div className="chat-who">
          <strong>{friend.name}</strong>
          <span className={`friend-sub ${playing ? "is-playing" : ""}`}>{statusText(friend)}</span>
        </div>
        <div className="chat-actions">
          <Button variant="ghost" size="sm" onClick={onGift}>
            {t("friends.menu.gift")}
          </Button>
          <Tooltip label={friend.pinned ? t("friends.menu.unpin") : t("friends.menu.pin")} side="bottom">
            <IconButton icon="pin" size="sm" className={`chat-pin ${friend.pinned ? "is-on" : ""}`} aria-pressed={friend.pinned} label={friend.pinned ? t("friends.menu.unpin") : t("friends.menu.pin")} onClick={onPin} />
          </Tooltip>
          {extra}
        </div>
      </header>

      <div className={`chat-list ${jump.shown ? "has-jump" : ""}`}>
        <div ref={scroller} className="chat-scroll scroll" onScroll={onScroll} role="log" aria-live="polite" aria-label={t("friends.chat.label", { name: friend.name })}>
          {items.length === 0 ? (
            fetching ? (
              <div className="chat-loading">
                <Spinner size={16} />
              </div>
            ) : (
              <div className="chat-start">
                <FriendHead uuid={friend.uuid} name={friend.name} size={56} />
                <strong>{t("friends.chat.startTitle", { name: friend.name })}</strong>
                <span className="faint">{t("friends.chat.startBody")}</span>
              </div>
            )
          ) : (
            <>
              {start === 0 && (complete || fewMessages) && <p className="chat-beginning faint">{t("friends.chat.beginning", { name: friend.name })}</p>}
              {loadingOlder && (
                <div className="chat-older">
                  <Spinner size={14} />
                </div>
              )}
              {shown.map((item) =>
                item.type === "day" ? (
                  <DaySeparator key={item.key} at={item.at} />
                ) : (
                  <MessageRow
                    key={item.key}
                    item={item}
                    hidden={item.message.sensitive && !revealed.has(item.key)}
                    uploads={uploads}
                    onToggle={toggle}
                    onRetry={retry}
                    onDiscard={discard}
                    onCancel={cancelUpload}
                    onOpen={setLightbox}
                    onSave={save}
                  />
                ),
              )}
            </>
          )}
        </div>
        <NewestJump shown={jump.shown} count={jump.fresh} onJump={jumpToNewest} />
      </div>

      <div className={`chat-typing faint ${typing ? "is-on" : ""}`} aria-live="polite">
        {typing && (
          <>
            <span className="typing-dots" aria-hidden>
              <i />
              <i />
              <i />
            </span>
            {t("friends.chat.typing", { name: friend.name })}
          </>
        )}
      </div>
      <Composer uuid={friend.uuid} name={friend.name} onSend={send} onSendFile={sendFile} onSent={stickToBottom} onTyping={typed} onDragging={setDragging} />
      <div className={`chat-drop ${dragging ? "is-on" : ""}`} aria-hidden={!dragging}>
        <span>
          <Icon name="upload" size={22} />
          {t("friends.files.drop", { name: friend.name })}
        </span>
      </div>
      {lightbox && <Lightbox attachment={lightbox} onClose={() => setLightbox(null)} onSave={save} />}
    </>
  );
}

export type RowProps = {
  item: Extract<ChatItem, { type: "message" }>;
  hidden: boolean;
  uploads: UploadStore;
  onToggle: (key: string) => void;
  onRetry: (key: string) => void;
  onDiscard: (key: string) => void;
  onCancel: (clientId: string) => void;
  onOpen: (a: Attachment) => void;
  onSave: (a: Attachment) => void;
};

/** One message. Memoized: a push (a new message, typing, a friend's status) re-renders only rows whose look changed. */
export const MessageRow = memo(
  function MessageRow({ item, hidden, uploads, onToggle, onRetry, onDiscard, onCancel, onOpen, onSave }: RowProps) {
    const t = useT();
    const message = item.message;
    const pendingOne = isPending(message);
    const failed = pendingOne && (message as PendingMessage).failed;
    const at = message.at ?? Date.now();
    const attachment = pendingOne ? null : (message as ChatMessage).attachment;
    const file = pendingOne ? (message as PendingMessage).file : undefined;
    const error = pendingOne ? (message as PendingMessage).error : undefined;
    const hasText = message.body.trim() !== "";
    // One to three emoji and nothing else: shown big, as other chats do.
    const big = !message.sensitive && !attachment && !file ? emojiOnly(message.body) : 0;
    return (
      <div className={`msg ${item.mine ? "is-mine" : "is-theirs"} ${item.first ? "is-first" : ""} ${item.last ? "is-last" : ""}`}>
        {file && <PendingFileCard file={file} clientId={(message as PendingMessage).clientId} uploads={uploads} failed={failed} onCancel={onCancel} />}
        {attachment && <AttachmentView attachment={attachment} onOpen={onOpen} onSave={onSave} />}
        {!hasText ? null : message.sensitive ? (
          <button type="button" className={`bubble is-private ${hidden ? "is-hidden" : ""}`} aria-label={hidden ? t("friends.chat.show") : t("friends.chat.hide")} onClick={() => onToggle(item.key)}>
            <span className="bubble-text">{message.body}</span>
            {hidden && (
              <span className="bubble-veil">
                <Icon name="lock" size={12} />
                {t("friends.chat.clickToShow")}
              </span>
            )}
          </button>
        ) : (
          <div className={`bubble ${pendingOne && !failed ? "is-sending" : ""} ${big ? "is-emoji" : ""}`} title={pendingOne ? undefined : timeText(at)}>
            <span className="bubble-text">{message.body}</span>
          </div>
        )}
        {failed ? (
          <span className="msg-meta is-failed">
            {t("friends.chat.notSent")}
            {file && error ? ` (${t(attachErrorKey(error, errorKey))})` : ""} ·{" "}
            <button type="button" onClick={() => onRetry((message as PendingMessage).key)}>
              {t("friends.chat.retry")}
            </button>{" "}
            ·{" "}
            <button type="button" onClick={() => onDiscard((message as PendingMessage).key)}>
              {t("friends.chat.discard")}
            </button>
          </span>
        ) : (
          item.last && (
            <span className={`msg-meta ${pendingOne ? "is-sending" : ""}`}>
              {pendingOne ? (
                t("friends.chat.sending")
              ) : item.mine ? (
                <>
                  <Icon name="check" size={12} />
                  {t("friends.chat.sentAt", { time: timeText(at) })}
                </>
              ) : (
                timeText(at)
              )}
            </span>
          )
        )}
      </div>
    );
  },
  (a, b) =>
    a.hidden === b.hidden &&
    a.uploads === b.uploads &&
    a.onToggle === b.onToggle &&
    a.onRetry === b.onRetry &&
    a.onDiscard === b.onDiscard &&
    a.onCancel === b.onCancel &&
    a.onOpen === b.onOpen &&
    a.onSave === b.onSave &&
    sameChatRow(a.item, b.item),
);

export const DaySeparator = memo(function DaySeparator({ at }: { at: number }) {
  const t = useT();
  const day = new Date(at);
  const today = new Date();
  const yesterday = new Date(today.getFullYear(), today.getMonth(), today.getDate() - 1);
  const same = (a: Date, b: Date) => a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
  const label = same(day, today)
    ? t("friends.chat.today")
    : same(day, yesterday)
      ? t("friends.chat.yesterday")
      : day.toLocaleDateString(formatLocale(), { weekday: "long", month: "long", day: "numeric", year: day.getFullYear() === today.getFullYear() ? undefined : "numeric" });
  return (
    <div className="chat-day" role="separator">
      <span>{label}</span>
    </div>
  );
});

/**
 * The message box: Enter sends, Shift+Enter starts a new line; anything that looks private is asked about first. A file
 * (the paperclip, or dropped on the chat) goes with the next message, whose text is then optional; emoji go in at the caret.
 */
type ComposerProps = {
  uuid: string;
  name: string;
  onSend: (to: string, body: string, sensitive: boolean) => void;
  onSendFile: (to: string, file: PendingFile, body: string, sensitive: boolean) => void;
  onSent: () => void;
  onTyping: () => void;
  onDragging: (on: boolean) => void;
};

export const Composer = memo(function Composer({ uuid, name, onSend, onSendFile, onSent, onTyping, onDragging }: ComposerProps) {
  const t = useT();
  const [draft, setDraft] = useState("");
  const [check, setCheck] = useState<string | null>(null);
  const [file, setFile] = useState<PendingFile | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const [checking, setChecking] = useState(false);
  const [picker, setPicker] = useState(false);
  const box = useRef<HTMLTextAreaElement>(null);
  const caret = useRef<number | null>(null);
  // Off while the Store has no attachment routes yet: no paperclip, and a dropped file says so. Emoji and text never depend on it.
  const filesOn = useSyncExternalStore(filesSwitch.subscribe, filesSwitch.get);
  const length = codePoints(draft.trim());
  const over = length > MAX_MESSAGE;
  const canSend = (length > 0 || file !== null) && !over && !checking;

  useLayoutEffect(() => {
    const el = box.current;
    if (!el) return;
    el.style.height = "auto";
    el.style.height = `${Math.min(el.scrollHeight, 168)}px`;
    // An emoji just went in: the caret goes after it.
    if (caret.current !== null) {
      el.focus({ preventScroll: true });
      el.setSelectionRange(caret.current, caret.current);
      caret.current = null;
    }
  }, [draft]);

  useEffect(() => box.current?.focus({ preventScroll: true }), [uuid]);

  // The backend knows whether the Store said it has no attachment routes (it asks again after 10 minutes, on a send).
  useEffect(() => {
    let live = true;
    void api
      .socialAttachAvailable()
      .then((on) => live && filesSwitch.set(on))
      .catch(() => {});
    return () => {
      live = false;
    };
  }, [uuid]);

  useEffect(() => {
    if (filesOn) return;
    setFile(null);
    onDragging(false);
  }, [filesOn, onDragging]);

  /** A checked file: kept for the next message, or its error shown. `more`: several came, only the first is taken. */
  const accept = useCallback((checked: CheckedFile | null | undefined, more = false) => {
    if (!checked) return;
    if (checked.error || !checked.kind || !checked.type || checked.size === undefined) {
      setFile(null);
      setFileError(checked.error ?? "blocked_type");
      return;
    }
    setFile({ path: checked.path, name: checked.name, size: checked.size, kind: checked.kind, type: checked.type });
    setFileError(more ? "one_at_a_time" : null);
    box.current?.focus({ preventScroll: true });
  }, []);

  /** Files dropped on the window: a program is refused by its name at once, anything else is checked by the backend. */
  const take = useCallback(
    async (paths: string[]) => {
      const path = paths[0];
      if (!path) return;
      if (!filesSwitch.get()) {
        setFile(null);
        setFileError("unavailable");
        return;
      }
      const fileName = path.split(/[\\/]/).pop() ?? path;
      if (guessByName(fileName).blocked) {
        setFile(null);
        setFileError("blocked_type");
        return;
      }
      setChecking(true);
      setFileError(null);
      try {
        const [checked] = await api.socialAttachCheck([path]);
        accept(checked, paths.length > 1);
      } catch (e) {
        setFileError(errorText(e));
      } finally {
        setChecking(false);
      }
    },
    [accept],
  );

  useEffect(
    () =>
      onFileDrop((drop) => {
        if (drop.type === "over") onDragging(drop.paths.length > 0 && filesSwitch.get());
        else if (drop.type === "leave") onDragging(false);
        else {
          onDragging(false);
          void take(drop.paths);
        }
      }),
    [onDragging, take],
  );

  const pickFile = async () => {
    setFileError(null);
    try {
      accept(await api.socialAttachPick());
    } catch (e) {
      setFileError(errorText(e));
    }
  };

  const insertEmoji = useCallback((emoji: string, keepOpen: boolean) => {
    const el = box.current;
    const start = el?.selectionStart ?? Number.MAX_SAFE_INTEGER;
    const end = el?.selectionEnd ?? start;
    setDraft((text) => {
      const next = insertAtCaret(text, start, end, emoji);
      caret.current = next.caret;
      return next.text;
    });
    if (!keepOpen) setPicker(false);
  }, []);

  const closePicker = useCallback(() => {
    setPicker(false);
    box.current?.focus({ preventScroll: true });
  }, []);

  const go = (body: string, sensitive: boolean) => {
    if (file) onSendFile(uuid, file, body, sensitive);
    else onSend(uuid, body, sensitive);
    onSent();
    setDraft("");
    setFile(null);
    setFileError(null);
    box.current?.focus({ preventScroll: true });
  };

  const submit = (e?: FormEvent) => {
    e?.preventDefault();
    const body = draft.trim();
    if (!canSend) return;
    if (body && looksPrivate(body)) setCheck(body);
    else go(body, false);
  };

  return (
    <>
      <div className="composer-area">
        {picker && (
          <Suspense fallback={null}>
            <EmojiPicker onPick={insertEmoji} onClose={closePicker} />
          </Suspense>
        )}
        {(file || fileError || checking) && (
          <div className="composer-files">
            {checking && <Spinner size={14} />}
            {file && <FileChip file={file} onRemove={() => setFile(null)} />}
            {file && needsTrustNote(file) && <TrustNote />}
            {fileError && (
              <p className="composer-error" role="alert">
                {t(attachErrorKey(fileError, errorKey))}
              </p>
            )}
          </div>
        )}
        <form className={`composer ${check !== null ? "is-checking" : ""}`} onSubmit={submit}>
          {filesOn && <IconButton icon="paperclip" type="button" size="sm" className="composer-tool" label={t("friends.files.attach")} onClick={() => void pickFile()} />}
          <textarea
            ref={box}
            rows={1}
            value={draft}
            placeholder={t("friends.chat.placeholder", { name })}
            aria-label={t("friends.chat.placeholder", { name })}
            onChange={(e) => {
              setDraft(e.target.value);
              if (e.target.value.trim()) onTyping();
            }}
            onKeyDown={(e) => {
              if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
                e.preventDefault();
                submit();
              }
            }}
          />
          {length >= COUNTER_FROM && (
            <span className={`composer-count ${over ? "is-over" : ""}`} aria-live="polite">
              {length}/{MAX_MESSAGE}
            </span>
          )}
          <IconButton
            icon="smile"
            type="button"
            size="sm"
            className={`composer-tool ${picker ? "is-on" : ""}`}
            label={t("friends.emoji.button")}
            aria-expanded={picker}
            data-emoji-toggle=""
            onPointerEnter={() => void loadEmojiPicker()}
            onFocus={() => void loadEmojiPicker()}
            onClick={() => (picker ? closePicker() : setPicker(true))}
          />
          <IconButton icon="send" type="submit" className={`composer-send ${canSend ? "is-ready" : ""}`} label={t("friends.chat.send")} disabled={!canSend} />
        </form>
      </div>
      <Modal
        open={check !== null}
        onClose={() => setCheck(null)}
        title={t("friends.private.title")}
        width={460}
        footer={
          <>
            <Button
              variant="ghost"
              onClick={() => {
                const body = check;
                setCheck(null);
                if (body) go(body, true);
              }}
            >
              {t("friends.private.sendAnyway")}
            </Button>
            <Button
              variant="primary"
              data-autofocus
              onClick={() => {
                setCheck(null);
                setDraft("");
              }}
            >
              {t("friends.private.dontSend")}
            </Button>
          </>
        }
      >
        <div className="private-check">
          <p className="private-preview">
            {privateParts(check ?? "").map((part, i) =>
              part.hidden ? (
                <span key={i} className="private-blur" aria-label={t("friends.private.hiddenPart")}>
                  {part.text}
                </span>
              ) : (
                <span key={i}>{part.text}</span>
              ),
            )}
          </p>
          <p className="private-warning">{t("friends.private.body")}</p>
        </div>
      </Modal>
    </>
  );
});
