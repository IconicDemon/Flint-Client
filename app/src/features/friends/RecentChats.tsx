import { useLayoutEffect, useState } from "react";
import { relativeTime } from "../../lib/format";
import { useT } from "../../lib/i18n";
import { messagePreview, type SocialSnapshot } from "../../lib/social";
import { FriendHead } from "./FriendHead";

/**
 * How many rows the pane has room for, so the invite card's reward rows below are never cut: three; two when the pane
 * is under 720 px tall; none under 560 px (a small window: the rewards matter more than the shortcut).
 */
const rowsFor = (paneHeight: number) => (paneHeight < 560 ? 0 : paneHeight < 720 ? 2 : 3);

function usePaneRows(el: HTMLElement | null) {
  const [rows, setRows] = useState(3);
  useLayoutEffect(() => {
    const pane = el?.closest<HTMLElement>(".friends-main");
    if (!pane) return;
    const measure = () => setRows(rowsFor(pane.getBoundingClientRect().height));
    measure();
    const watch = new ResizeObserver(measure);
    watch.observe(pane);
    return () => watch.disconnect();
  }, [el]);
  return rows;
}

/**
 * The last few conversations, newest first (who, the last line, when), so the pane with nothing open picks up where the
 * player left off instead of standing empty. Nothing when there are none yet.
 */
export function RecentChats({ snapshot, onOpen }: { snapshot: SocialSnapshot; onOpen: (uuid: string) => void }) {
  const t = useT();
  const me = snapshot.me?.uuid;
  const [box, setBox] = useState<HTMLElement | null>(null);
  const room = usePaneRows(box);
  const rows = snapshot.friends
    .map((friend) => {
      const messages = snapshot.conversations[friend.uuid]?.messages ?? [];
      return { friend, last: messages[messages.length - 1] };
    })
    .filter((row): row is { friend: (typeof row)["friend"]; last: NonNullable<(typeof row)["last"]> } => !!row.last)
    .sort((a, b) => (b.last.at ?? 0) - (a.last.at ?? 0))
    .slice(0, Math.max(room, 1));
  if (rows.length === 0) return null;
  // No room: the section stays mounted (hidden) so it keeps measuring the pane and comes back when the window grows.
  if (room === 0) return <section ref={setBox} className="recent-chats" hidden aria-hidden />;
  return (
    <section ref={setBox} className="recent-chats" aria-label={t("friends.recent.title")}>
      <h4>{t("friends.recent.title")}</h4>
      <ul>
        {rows.map(({ friend, last }) => {
          const said = messagePreview(last);
          const text = "key" in said ? t(said.key) : said.text;
          return (
            <li key={friend.uuid}>
              <button type="button" className="recent-row" onClick={() => onOpen(friend.uuid)}>
                <FriendHead uuid={friend.uuid} name={friend.name} size={32} status={friend.status} />
                <span className="friend-text">
                  <strong>{friend.name}</strong>
                  <span className="friend-sub">{last.from === me ? `${t("groups.you")}: ${text}` : text}</span>
                </span>
                {last.at && <span className="recent-time">{relativeTime(last.at / 1000)}</span>}
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
