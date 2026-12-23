import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { api, errorText } from "../../../lib/api";
import type { Attachment } from "../../../lib/attachments";
import { useT } from "../../../lib/i18n";
import { asChatMessage, canRemove, cleanGroupName, GROUP_MAX_MEMBERS, GROUP_NAME_MAX, groupNameOk, mergeGroupMessages, seenBy, systemLine, type Group, type GroupMember, type GroupMessage } from "../../../lib/groups";
import { useSettings } from "../../../lib/settings";
import { chatItems, unsent, type Friend, type Me } from "../../../lib/social";
import { Button, IconButton, Spinner } from "../../../ui/controls";
import { Icon } from "../../../ui/Icon";
import { Menu, Modal, Popover, Tooltip, useToast, type MenuItem } from "../../../ui/overlays";
import { Composer, DaySeparator, MessageRow, timeText } from "../Chat";
import { Lightbox, useSaveAttachment } from "../ChatFiles";
import { FriendHead } from "../FriendHead";
import { useFriends } from "../FriendsProvider";
import { GroupAvatar } from "./GroupAvatar";
import { systemWords } from "./systemWords";
import { groupErrorKey } from "./groupErrors";
import { openAtNewest } from "../chatOpen";
import { NewestJump, useNewestJump } from "../NewestJump";
import { PickFriends } from "./NewGroup";

const PAGE = 30;

/**
 * One group's chat: the DM chat's rows (the same bubbles, days and files), with each sender's head and name over their
 * messages, the group's own lines ("Alex added Kai") in between, and "Seen by" under the player's newest message. The
 * members panel opens over the right of the chat.
 */
export function GroupChat({ group, me, friends, onClosed }: { group: Group; me: Me; friends: Friend[]; onClosed: () => void }) {
  const t = useT();
  const toast = useToast();
  const { motionOk } = useSettings();
  const { snapshot, pending, groupConfirmed, sendToGroup, sendFileToGroup, cancelUpload, uploads, retry, discard } = useFriends();
  const save = useSaveAttachment();
  const [lightbox, setLightbox] = useState<Attachment | null>(null);
  const [members, setMembers] = useState(false);
  const [older, setOlder] = useState<GroupMessage[]>([]);
  const [complete, setComplete] = useState(false);
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [fetched, setFetched] = useState(false);
  const [revealed, setRevealed] = useState<Set<string>>(() => new Set());
  const [, setDragging] = useState(false);
  const scroller = useRef<HTMLDivElement>(null);
  const pinnedToBottom = useRef(true);
  const restore = useRef<number | null>(null);

  const kept = snapshot.groups?.chats[group.id];
  const asked = useRef(false);
  useEffect(() => {
    if (asked.current || kept?.loaded) return;
    asked.current = true;
    void api
      .socialGroupHistory(group.id, null, PAGE)
      .then((page) => {
        if (page.length < PAGE) setComplete(true);
        setOlder((list) => mergeGroupMessages(page, list));
      })
      .catch(() => {})
      .finally(() => setFetched(true));
  }, [group.id, kept?.loaded]);

  const messages = useMemo(() => mergeGroupMessages(older, kept?.messages ?? [], groupConfirmed.filter((m) => m.group === group.id)), [older, kept, groupConfirmed, group.id]);
  const byId = useMemo(() => new Map(messages.map((m) => [m.id, m])), [messages]);
  const asChat = useMemo(() => messages.map(asChatMessage), [messages]);
  const mine = useMemo(() => unsent(pending, asChat, group.id), [pending, asChat, group.id]);
  const items = useMemo(() => chatItems([...asChat, ...mine], me.uuid), [asChat, mine, me.uuid]);
  const fetching = !kept?.loaded && !fetched;

  // Where the list is against the newest message: the jump back down, and read receipts only for what was seen.
  const jump = useNewestJump(scroller);
  const { arrived, atNewest, seesNewest, onScroll: measureNewest, reset: following } = jump;
  // Read: the others' newest message, once it is in view while this chat is in front of the player.
  const lastTheirs = useMemo(() => {
    for (let i = messages.length - 1; i >= 0; i--) if (messages[i].from !== me.uuid) return messages[i];
    return undefined;
  }, [messages, me.uuid]);
  // The others' messages that came in while the player was scrolled up: the count on the jump.
  const seenTheirs = useRef<number | null | undefined>(undefined);
  useEffect(() => {
    const before = seenTheirs.current;
    seenTheirs.current = lastTheirs?.id ?? null;
    if (before === undefined || !lastTheirs || before === lastTheirs.id || pinnedToBottom.current) return;
    const at = before === null ? -1 : messages.findIndex((m) => m.id === before);
    const n = messages.slice(at + 1).filter((m) => m.kind === "text" && m.from !== me.uuid).length;
    if (n > 0) arrived(n);
  }, [lastTheirs, messages, me.uuid, arrived]);
  const myRead = group.members.find((m) => m.uuid === me.uuid)?.readUpTo ?? 0;
  useEffect(() => {
    if (!lastTheirs || !atNewest || (myRead >= lastTheirs.id && group.unread === 0)) return;
    const mark = () => {
      if (document.hasFocus() && seesNewest()) void api.socialGroupRead(group.id, lastTheirs.id).catch(() => {});
    };
    mark();
    window.addEventListener("focus", mark);
    return () => window.removeEventListener("focus", mark);
  }, [lastTheirs, atNewest, seesNewest, myRead, group.unread, group.id]);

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
      if (!opened.current && items.length > 0) {
        opened.current = true;
        settle.current = openAtNewest(el);
      } else {
        settle.current?.();
        el.scrollTo({ top: el.scrollHeight, behavior: items.length > 0 && motionOk && el.scrollTop > 0 ? "smooth" : "auto" });
      }
    }
    // Rows came or went: where the newest message is now (no scroll event when the list did not move).
    measureNewest();
  }, [items, motionOk, measureNewest, following]);

  const loadOlder = async () => {
    const first = messages[0];
    if (!first || complete || loadingOlder) return;
    setLoadingOlder(true);
    try {
      const page = await api.socialGroupHistory(group.id, first.id, PAGE);
      if (page.length < PAGE) setComplete(true);
      const el = scroller.current;
      if (el) restore.current = el.scrollHeight - el.scrollTop;
      setOlder((list) => mergeGroupMessages(page, list));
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
    if (el.scrollTop < 120) void loadOlder();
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
  const noTyping = useCallback(() => {}, []);

  // "Seen by": under the player's newest message, when it is the chat's newest.
  const newest = messages[messages.length - 1];
  const seen = newest && newest.from === me.uuid && mine.length === 0 ? seenBy(group, newest.id, me.uuid) : [];
  const online = group.members.filter((m) => m.uuid !== me.uuid && friends.some((f) => f.uuid === m.uuid && f.status !== "offline")).length;

  const fail = (e: unknown) => toast({ tone: "danger", title: t("friends.errors.title"), body: t(groupErrorKey(errorText(e))) });

  return (
    <>
      <header className="chat-head group-head">
        <GroupAvatar group={group} me={me.uuid} size={44} />
        <div className="chat-who">
          <strong>{group.name}</strong>
          <span className="friend-sub">
            {t("groups.memberCount", { count: group.members.length })}
            {online > 0 && ` · ${t("groups.onlineCount", { count: online })}`}
          </span>
        </div>
        <div className="chat-actions">
          <Tooltip label={t("groups.members.title")} side="bottom">
            <IconButton icon="users" size="sm" className={`chat-pin ${members ? "is-on" : ""}`} aria-pressed={members} label={t("groups.members.title")} onClick={() => setMembers((o) => !o)} />
          </Tooltip>
          <GroupMore group={group} onMembers={() => setMembers(true)} onLeft={onClosed} onFail={fail} />
        </div>
      </header>

      <div className={`chat-list ${jump.shown ? "has-jump" : ""}`}>
        <div ref={scroller} className="chat-scroll scroll group-scroll" onScroll={onScroll} role="log" aria-live="polite" aria-label={t("groups.chatLabel", { name: group.name })}>
          {items.length === 0 ? (
            fetching ? (
              <div className="chat-loading">
                <Spinner size={16} />
              </div>
            ) : (
              <div className="chat-start">
                <GroupAvatar group={group} me={me.uuid} size={64} />
                <strong>{t("groups.startTitle", { name: group.name })}</strong>
                <span className="faint">{t("groups.startBody")}</span>
              </div>
            )
          ) : (
            <>
              {complete && <p className="chat-beginning faint">{t("groups.beginning", { name: group.name })}</p>}
              {loadingOlder && (
                <div className="chat-older">
                  <Spinner size={14} />
                </div>
              )}
              {items.map((item) => {
                if (item.type === "day") return <DaySeparator key={item.key} at={item.at} />;
                const original = "key" in item.message ? null : byId.get(item.message.id);
                if (original?.kind === "system") return <SystemRow key={item.key} message={original} me={me.uuid} />;
                const sender = !item.mine && item.first && original ? original : null;
                return (
                  <div key={item.key} className={`gmsg ${item.mine ? "is-mine" : "is-theirs"}`}>
                    {sender && (
                      <div className="gsender">
                        <FriendHead uuid={sender.from ?? ""} name={sender.fromName ?? "?"} size={22} />
                        <span>{sender.fromName ?? t("friends.toast.someone")}</span>
                      </div>
                    )}
                    <MessageRow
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
                  </div>
                );
              })}
              {seen.length > 0 && (
                <p className="gseen faint">
                  {seen.length === group.members.length - 1 ? t("groups.seenByAll") : t("groups.seenBy", { names: seen.length <= 3 ? seen.join(", ") : `${seen.slice(0, 3).join(", ")} +${seen.length - 3}` })}
                </p>
              )}
            </>
          )}
        </div>
        <NewestJump shown={jump.shown} count={jump.fresh} onJump={jumpToNewest} />
      </div>

      <div className="chat-typing" aria-hidden />
      <Composer uuid={group.id} name={group.name} onSend={sendToGroup} onSendFile={sendFileToGroup} onSent={stickToBottom} onTyping={noTyping} onDragging={setDragging} />
      {members && <MembersSheet group={group} me={me} friends={friends} onClose={() => setMembers(false)} onFail={fail} />}
      {lightbox && <Lightbox attachment={lightbox} onClose={() => setLightbox(null)} onSave={save} />}
    </>
  );
}

/** "Alex added Kai", centred and quiet, with its time on hover. */
function SystemRow({ message, me }: { message: GroupMessage; me: string }) {
  const t = useT();
  if (!message.system) return null;
  const line = systemLine(message.system, me, systemWords(t));
  return (
    <p className="gsystem" title={message.at ? timeText(message.at) : undefined}>
      {t(line.key, line.vars)}
    </p>
  );
}

/** The header's "…": rename (owner and admins), members, mute, leave. */
function GroupMore({ group, onMembers, onLeft, onFail }: { group: Group; onMembers: () => void; onLeft: () => void; onFail: (e: unknown) => void }) {
  const t = useT();
  const anchor = useRef<HTMLButtonElement>(null);
  const [open, setOpen] = useState(false);
  const [editing, setEditing] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const manager = group.role !== "member";
  const items: MenuItem[] = [
    ...(manager ? [{ label: t("groups.menu.edit"), onSelect: () => setEditing(true) }] : []),
    { label: t("groups.members.title"), onSelect: onMembers },
    {
      label: group.muted ? t("groups.menu.unmute") : t("groups.menu.mute"),
      onSelect: () => void api.socialGroupMute(group.id, !group.muted).catch(onFail),
    },
    { type: "separator" },
    { label: t("groups.menu.leave"), danger: true, onSelect: () => setLeaving(true) },
  ];
  return (
    <>
      <Tooltip label={t("groups.menu.label", { name: group.name })} side="bottom">
        <IconButton ref={anchor} icon="more" size="sm" label={t("groups.menu.label", { name: group.name })} aria-haspopup="menu" aria-expanded={open} onClick={() => setOpen((o) => !o)} />
      </Tooltip>
      <Popover anchor={anchor} open={open} onClose={() => setOpen(false)} placement="bottom-end" label={group.name}>
        <Menu onClose={() => setOpen(false)} items={items} />
      </Popover>
      <EditGroup open={editing} group={group} onClose={() => setEditing(false)} />
      <Modal
        open={leaving}
        onClose={() => setLeaving(false)}
        title={t("groups.leave.title", { name: group.name })}
        width={440}
        footer={
          <>
            <Button variant="ghost" onClick={() => setLeaving(false)}>
              {t("common.cancel")}
            </Button>
            <Button
              variant="danger"
              onClick={() => {
                setLeaving(false);
                void api.socialGroupLeave(group.id).then(onLeft, onFail);
              }}
            >
              {t("groups.leave.confirm")}
            </Button>
          </>
        }
      >
        <p className="muted">{group.role === "owner" && group.members.length > 1 ? t("groups.leave.bodyOwner") : t("groups.leave.body")}</p>
      </Modal>
    </>
  );
}

/** Rename. The group's picture is always its members' heads, so there is nothing else to edit. */
function EditGroup({ open, group, onClose }: { open: boolean; group: Group; onClose: () => void }) {
  const t = useT();
  const [name, setName] = useState(group.name);
  const [busy, setBusy] = useState(false);
  // A save the server turns down: said under the field, in the dialog (it stays open), never as a toast behind it.
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    if (open) {
      setName(group.name);
      setError(null);
    }
  }, [open, group.name]);
  const clean = cleanGroupName(name);
  const changed = clean !== group.name;
  const save = async () => {
    if (!changed || !groupNameOk(clean)) return;
    setBusy(true);
    setError(null);
    try {
      await api.socialGroupUpdate(group.id, { name: clean });
      onClose();
    } catch (e) {
      setError(t(groupErrorKey(errorText(e))));
    } finally {
      setBusy(false);
    }
  };
  return (
    <Modal
      open={open}
      onClose={onClose}
      title={t("groups.menu.edit")}
      width={440}
      footer={
        <>
          <Button variant="ghost" onClick={onClose}>
            {t("common.cancel")}
          </Button>
          <Button variant="primary" loading={busy} disabled={!changed || !groupNameOk(clean)} onClick={() => void save()}>
            {t("groups.edit.save")}
          </Button>
        </>
      }
    >
      <div className="field">
        <label htmlFor="edit-group-name">{t("groups.new.name")}</label>
        <input
          id="edit-group-name"
          data-autofocus
          value={name}
          maxLength={GROUP_NAME_MAX}
          spellCheck={false}
          autoComplete="off"
          aria-invalid={error ? true : undefined}
          aria-describedby={error ? "edit-group-error" : undefined}
          onChange={(e) => {
            setName(e.target.value);
            setError(null);
          }}
          onKeyDown={(e) => e.key === "Enter" && void save()}
        />
        {error && (
          <p id="edit-group-error" className="pick-error field-error" role="alert">
            {error}
          </p>
        )}
      </div>
    </Modal>
  );
}

const ROLE_ORDER = { owner: 0, admin: 1, member: 2 } as const;

/** Who is in the group: the owner, admins, then everyone else; the player's own row says "You". */
function MembersSheet({ group, me, friends, onClose, onFail }: { group: Group; me: Me; friends: Friend[]; onClose: () => void; onFail: (e: unknown) => void }) {
  const t = useT();
  const [adding, setAdding] = useState(false);
  const panel = useRef<HTMLDivElement>(null);
  const anchor = useRef<HTMLElement | null>(null);
  const [menuFor, setMenuFor] = useState<GroupMember | null>(null);
  const list = useMemo(() => [...group.members].sort((a, b) => ROLE_ORDER[a.role] - ROLE_ORDER[b.role] || a.name.localeCompare(b.name, undefined, { sensitivity: "base" })), [group.members]);
  const manager = group.role !== "member";
  const full = group.members.length >= GROUP_MAX_MEMBERS;

  useEffect(() => panel.current?.focus({ preventScroll: true }), []);
  // Esc closes the panel, unless a dialog or menu over it takes the key first.
  useEffect(() => {
    if (adding || menuFor) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== "Escape" || e.defaultPrevented) return;
      e.preventDefault();
      onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose, adding, menuFor]);

  const menu = (member: GroupMember): MenuItem[] => {
    const items: MenuItem[] = [];
    if (group.role === "owner" && member.role === "member") items.push({ label: t("groups.members.makeAdmin"), onSelect: () => void api.socialGroupRole(group.id, member.uuid, "admin").catch(onFail) });
    if (group.role === "owner" && member.role === "admin") items.push({ label: t("groups.members.removeAdmin"), onSelect: () => void api.socialGroupRole(group.id, member.uuid, "member").catch(onFail) });
    if (group.role === "owner") items.push({ label: t("groups.members.makeOwner"), onSelect: () => void api.socialGroupRole(group.id, member.uuid, "owner").catch(onFail) });
    if (canRemove(group.role, member, me.uuid)) {
      if (items.length) items.push({ type: "separator" });
      items.push({ label: t("groups.members.remove"), danger: true, onSelect: () => void api.socialGroupRemove(group.id, member.uuid).catch(onFail) });
    }
    return items;
  };

  return (
    <>
      {/* Under 1100 px the list lies over the chat on a scrim (a click on it closes); from 1100 px it is a third column and the scrim is hidden. */}
      <div className="group-members-scrim" aria-hidden onClick={onClose} />
      <div ref={panel} className="friends-sheet group-members" role="dialog" aria-label={t("groups.members.title")} tabIndex={-1}>
        <div className="friends-sheet-head">
          <div>
            <h2>{t("groups.members.title")}</h2>
            <p>{t("groups.members.count", { count: group.members.length, max: GROUP_MAX_MEMBERS })}</p>
          </div>
          <IconButton icon="x" size="sm" label={t("common.close")} onClick={onClose} />
        </div>
        <div className="friends-sheet-body">
          {manager && (
            <Button variant="secondary" size="sm" className="members-add" disabled={full} onClick={() => setAdding(true)}>
              {full ? t("groups.members.full") : t("groups.members.add")}
            </Button>
          )}
          <ul className="member-rows">
            {list.map((member) => {
              const friend = friends.find((f) => f.uuid === member.uuid);
              const isMe = member.uuid === me.uuid;
              const actions = isMe ? [] : menu(member);
              return (
                <li key={member.uuid} className="member-row">
                  <FriendHead uuid={member.uuid} name={member.name} size={32} status={isMe ? me.status : friend?.status} />
                  <span className="member-text">
                    <strong>
                      {member.name}
                      {isMe && <span className="faint"> · {t("groups.you")}</span>}
                    </strong>
                    {member.role !== "member" && (
                      <span className={`member-role is-${member.role}`}>
                        {member.role === "owner" ? t("groups.members.owner") : t("groups.members.admin")}
                      </span>
                    )}
                  </span>
                  {actions.length > 0 && (
                    <button
                      type="button"
                      className="friend-more member-more"
                      aria-label={t("groups.members.menu", { name: member.name })}
                      aria-haspopup="menu"
                      onClick={(e) => {
                        anchor.current = e.currentTarget;
                        setMenuFor(member);
                      }}
                    >
                      <Icon name="more" size={15} />
                    </button>
                  )}
                </li>
              );
            })}
          </ul>
        </div>
        <Popover anchor={anchor} open={!!menuFor} onClose={() => setMenuFor(null)} placement="bottom-end" label={menuFor?.name ?? ""}>
          {menuFor && <Menu onClose={() => setMenuFor(null)} items={menu(menuFor)} />}
        </Popover>
        <PickFriends open={adding} friends={friends} group={group} onClose={() => setAdding(false)} onDone={() => setAdding(false)} />
      </div>
    </>
  );
}
