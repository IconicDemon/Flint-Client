import { memo } from "react";
import { relativeTime } from "../../../lib/format";
import { useT } from "../../../lib/i18n";
import { systemLine, type Group } from "../../../lib/groups";
import { systemWords } from "./systemWords";
import { messagePreview } from "../../../lib/social";
import { Icon } from "../../../ui/Icon";
import { Tooltip } from "../../../ui/overlays";
import { GroupAvatar } from "./GroupAvatar";

/** Groups, above the friends in the list: a heading with "New group", then each group (newest activity first). */
export function GroupsSection({ groups, chat, me, onOpen, onNew }: { groups: Group[]; chat: string | null; me: string; onOpen: (id: string) => void; onNew: () => void }) {
  const t = useT();
  return (
    <section className="friends-section groups-section">
      <h2 className="friends-heading groups-heading">
        {t("groups.title")}
        <span className="friends-count">{groups.length}</span>
        <Tooltip label={t("groups.new.title")} side="bottom">
          <button type="button" className="groups-new" aria-label={t("groups.new.title")} onClick={onNew}>
            <Icon name="plus" size={14} />
          </button>
        </Tooltip>
      </h2>
      {groups.length === 0 ? (
        <button type="button" className="groups-empty" onClick={onNew}>
          <span className="groups-empty-icon" aria-hidden>
            <Icon name="plus" size={16} />
          </span>
          <span className="friend-text">
            <strong>{t("groups.new.title")}</strong>
            <span className="friend-sub">{t("groups.emptyHint")}</span>
          </span>
        </button>
      ) : (
        <ul className="friend-rows">
          {groups.map((group, i) => (
            <GroupRow key={group.id} group={group} me={me} active={chat === group.id} order={i} onOpen={onOpen} />
          ))}
        </ul>
      )}
    </section>
  );
}

const GroupRow = memo(function GroupRow({ group, me, active, order, onOpen }: { group: Group; me: string; active: boolean; order: number; onOpen: (id: string) => void }) {
  const t = useT();
  const preview = useGroupPreview(group, me);
  const unread = !group.muted && group.unread > 0;
  return (
    <li className={`friend-row group-row ${active ? "is-active" : ""} ${unread ? "is-unread" : ""} ${group.muted ? "is-muted" : ""}`} style={order < 6 ? ({ "--i": order } as React.CSSProperties) : undefined}>
      <button type="button" className="friend-main" aria-current={active ? "true" : undefined} onClick={() => onOpen(group.id)}>
        <GroupAvatar group={group} me={me} size={40} />
        <span className="friend-text">
          <strong>{group.name}</strong>
          {/* A muted group says so, so its grey count doesn't read as "disabled". */}
          <span className="friend-sub">{group.muted ? `${t("groups.muted")} · ${preview}` : preview}</span>
        </span>
        <span className="group-side">
          {group.last?.at && <span className="group-time">{relativeTime(group.last.at / 1000)}</span>}
          {group.unread > 0 ? (
            <span className={`friend-unread ${group.muted ? "is-muted" : ""}`} aria-label={t("friends.list.unread", { count: group.unread })}>
              {group.unread > 99 ? "99+" : group.unread}
            </span>
          ) : (
            // The badge's line kept empty, so the time sits on the name's line in every row (read or not).
            <span className="friend-unread is-spacer" aria-hidden />
          )}
        </span>
      </button>
    </li>
  );
});

/** The row's second line: "Alex: gg", "You: on my way", a system line, or how many are in it. */
export function useGroupPreview(group: Group, me: string): string {
  const t = useT();
  const last = group.last;
  if (!last) return t("groups.memberCount", { count: group.members.length });
  if (last.kind === "system" && last.system) {
    const line = systemLine(last.system, me, systemWords(t));
    return t(line.key, line.vars);
  }
  const said = messagePreview({ body: last.body, sensitive: last.sensitive, attachment: last.attachment ?? null });
  const text = "key" in said ? t(said.key) : said.text;
  const who = last.from === me ? t("groups.you") : (last.fromName ?? "?");
  return `${who}: ${text}`;
}
