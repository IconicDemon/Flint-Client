import { type Group } from "../../../lib/groups";
import { FriendHead } from "../FriendHead";

/**
 * A group's picture: two members' heads stacked corner to corner (the player's own last). Nothing else: no emoji, no
 * colour, no badge.
 */
export function GroupAvatar({ group, me, size = 40 }: { group: Pick<Group, "id" | "members">; me: string; size?: number }) {
  const others = group.members.filter((m) => m.uuid !== me);
  const shown = (others.length >= 2 ? others : [...others, ...group.members.filter((m) => m.uuid === me)]).slice(0, 2);
  const head = Math.round(size * 0.68);
  return (
    <span className="gavatar" style={{ width: size, height: size }} aria-hidden>
      {shown.map((m, i) => (
        <span key={m.uuid} className={`gavatar-head is-${shown.length === 1 ? "solo" : i === 0 ? "back" : "front"}`}>
          <FriendHead uuid={m.uuid} name={m.name} size={shown.length === 1 ? size : head} />
        </span>
      ))}
    </span>
  );
}
