import { useEffect, useMemo, useRef, useState } from "react";
import { api, errorText } from "../../../lib/api";
import { useT } from "../../../lib/i18n";
import { cleanGroupName, defaultGroupName, GROUP_MAX_MEMBERS, GROUP_MIN_PICKED, GROUP_NAME_MAX, groupNameOk, type Group } from "../../../lib/groups";
import { friendSections, type Friend } from "../../../lib/social";
import { Button } from "../../../ui/controls";
import { Icon } from "../../../ui/Icon";
import { Modal, useToast } from "../../../ui/overlays";
import { FriendHead } from "../FriendHead";
import { groupErrorKey } from "./groupErrors";

/**
 * Making a group (pick at least two friends and a name; the group's picture is its members' heads) or adding friends to one (`group` given: only friends
 * not in it, up to the room left). Online friends first, a filter for long lists.
 */
export function PickFriends({ open, friends, group, onClose, onDone }: { open: boolean; friends: Friend[]; group?: Group; onClose: () => void; onDone: (group: Group) => void }) {
  const t = useT();
  const toast = useToast();
  const [picked, setPicked] = useState<string[]>([]);
  const [name, setName] = useState("");
  const [filter, setFilter] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const nameField = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (!open) return;
    setPicked([]);
    setName("");
    setFilter("");
    setError(null);
  }, [open]);

  const inGroup = useMemo(() => new Set(group?.members.map((m) => m.uuid) ?? []), [group]);
  const room = group ? GROUP_MAX_MEMBERS - group.members.length : GROUP_MAX_MEMBERS - 1;
  const list = useMemo(() => {
    const { pinned, online, offline } = friendSections(friends);
    const q = filter.trim().toLowerCase();
    return [...pinned, ...online, ...offline].filter((f) => !inGroup.has(f.uuid) && (!q || f.name.toLowerCase().includes(q)));
  }, [friends, filter, inGroup]);
  const names = picked.map((uuid) => friends.find((f) => f.uuid === uuid)?.name ?? "?");
  const finalName = cleanGroupName(name) || defaultGroupName(names);
  const enough = group ? picked.length >= 1 : picked.length >= GROUP_MIN_PICKED;
  const canSubmit = enough && picked.length <= room && (group ? true : groupNameOk(finalName)) && !busy;

  const toggle = (uuid: string) =>
    setPicked((list) => (list.includes(uuid) ? list.filter((u) => u !== uuid) : list.length >= room ? list : [...list, uuid]));

  const submit = async () => {
    if (!canSubmit) return;
    setBusy(true);
    setError(null);
    try {
      const done = group ? await api.socialGroupAdd(group.id, picked) : await api.socialGroupCreate(finalName, picked, null);
      onDone(done);
      if (!group) toast({ tone: "success", title: t("groups.new.made", { name: done.name }) });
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
      title={group ? t("groups.add.title", { name: group.name }) : t("groups.new.title")}
      width={520}
      footer={
        <>
          <span className="pick-count faint">{group ? t("groups.add.room", { count: Math.max(0, room - picked.length) }) : enough ? t("groups.new.picked", { count: picked.length + 1 }) : t("groups.new.pickMore", { count: GROUP_MIN_PICKED - picked.length })}</span>
          <Button variant="ghost" onClick={onClose}>
            {t("common.cancel")}
          </Button>
          <Button variant="primary" loading={busy} disabled={!canSubmit} onClick={() => void submit()}>
            {group ? t("groups.add.button") : t("groups.new.button")}
          </Button>
        </>
      }
    >
      <div className="pick-friends">
        {!group && (
          <div className="field new-group-name">
            <label htmlFor="new-group-name">{t("groups.new.name")}</label>
            <input
              id="new-group-name"
              ref={nameField}
              data-autofocus
              value={name}
              maxLength={GROUP_NAME_MAX}
              placeholder={names.length >= 2 ? defaultGroupName(names) : t("groups.new.namePlaceholder")}
              spellCheck={false}
              autoComplete="off"
              onChange={(e) => setName(e.target.value)}
              onKeyDown={(e) => e.key === "Enter" && void submit()}
            />
          </div>
        )}
        {picked.length > 0 && (
          <div className="pick-chips">
            {picked.map((uuid, i) => (
              <button key={uuid} type="button" className="pick-chip" onClick={() => toggle(uuid)} aria-label={t("groups.new.unpick", { name: names[i] })}>
                <FriendHead uuid={uuid} name={names[i]} size={20} />
                {names[i]}
                <Icon name="x" size={12} />
              </button>
            ))}
          </div>
        )}
        <div className="pick-filter">
          <Icon name="search" size={15} />
          <input value={filter} placeholder={t("groups.new.filter")} aria-label={t("groups.new.filter")} spellCheck={false} autoComplete="off" onChange={(e) => setFilter(e.target.value)} />
        </div>
        <ul className="pick-list scroll" role="listbox" aria-multiselectable="true" aria-label={t("groups.new.friends")}>
          {list.length === 0 ? (
            <li className="pick-none faint">{friends.length === 0 ? t("groups.new.noFriends") : group && !filter ? t("groups.add.everyone") : t("groups.new.noMatch")}</li>
          ) : (
            list.map((friend) => {
              const on = picked.includes(friend.uuid);
              const full = !on && picked.length >= room;
              return (
                <li key={friend.uuid} role="option" aria-selected={on}>
                  <button type="button" className={`pick-row ${on ? "is-on" : ""}`} disabled={full} onClick={() => toggle(friend.uuid)}>
                    <FriendHead uuid={friend.uuid} name={friend.name} size={32} status={friend.status} />
                    <span className="pick-name">{friend.name}</span>
                    <span className="pick-box" aria-hidden>
                      {on && <Icon name="check" size={13} />}
                    </span>
                  </button>
                </li>
              );
            })
          )}
        </ul>
        {error && (
          <p className="pick-error" role="alert">
            {error}
          </p>
        )}
      </div>
    </Modal>
  );
}
