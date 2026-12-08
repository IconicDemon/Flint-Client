import { useState } from "react";
import { EMOTE_SLOTS, kindOf } from "../../lib/cosmeticTypes";
import { useT } from "../../lib/i18n";
import { shownName } from "../../lib/storePage";
import type { StoreInventory, StoreItem } from "../../lib/storeSync";
import { wheelAdd, wheelOf, wheelWith, type WheelEdit } from "../../lib/wardrobe";
import { Button, Spinner } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { ItemArt } from "./ItemArt";

/**
 * The emote wheel: eight places around a circle, as the game's wheel shows them. With an emote selected below, a place
 * takes it; a filled place selects its emote, and its × empties it. The Store keeps the wheel (`PUT /me/emotes/`), so it is
 * the same in every game.
 */
export function EmoteWheel({
  uuid,
  inventory,
  selected,
  readOnly,
  motion,
  onSet,
  onSelect,
}: {
  uuid: string;
  inventory: StoreInventory;
  selected: StoreItem | null;
  readOnly: boolean;
  motion: boolean;
  /** Saves an edit, made on the wheel as last asked for (quick edits add up; lib/wardrobe.ts `createWheelSaver`). */
  onSet: (edit: WheelEdit) => Promise<void>;
  onSelect: (item: StoreItem | null) => void;
}) {
  const t = useT();
  const wheel = wheelOf(inventory);
  const [busy, setBusy] = useState<number | null>(null);
  const supported = inventory.emotes != null;
  const owned = new Map(inventory.owned.map((o) => [o.cosmeticId, o]));
  const placing = selected && kindOf(selected.kind) === "emote" && !selected.listed ? selected : null;

  const put = (place: number, id: string | null) => {
    if (readOnly || !supported) return;
    setBusy(place);
    void onSet((asked) => wheelWith(asked, place, id)).finally(() => setBusy((b) => (b === place ? null : b)));
  };

  return (
    <div className={`wd-wheel-card ${supported ? "" : "is-off"}`}>
      <div className="wd-wheel" role="group" aria-label={t("wardrobe.emotes.wheel")}>
        {Array.from({ length: EMOTE_SLOTS }, (_, place) => {
          const item = wheel[place] ? (owned.get(wheel[place]!) ?? null) : null;
          const angle = (place / EMOTE_SLOTS) * 360;
          return (
            <div key={place} className="wd-wheel-place" style={{ ["--a" as string]: `${angle}deg` }}>
              <button
                type="button"
                className={`wd-wheel-slot ${item ? "is-filled" : ""} ${placing ? "is-target" : ""} ${item && selected?.cosmeticId === item.cosmeticId ? "is-selected" : ""}`}
                aria-label={item ? t("wardrobe.emotes.placeFilled", { n: place + 1, name: shownName(item) }) : t("wardrobe.emotes.placeEmpty", { n: place + 1 })}
                disabled={!supported || (!placing && !item)}
                onClick={() => (placing ? put(place, placing.cosmeticId) : item && onSelect(item))}
                onKeyDown={(e) => {
                  if ((e.key === "Delete" || e.key === "Backspace") && item) {
                    e.preventDefault();
                    put(place, null);
                  }
                }}
              >
                {busy === place ? <Spinner size={14} /> : item ? <ItemArt uuid={uuid} item={item} motion={motion} small /> : <span className="wd-wheel-n">{place + 1}</span>}
              </button>
              {item && supported && !readOnly && (
                <button type="button" className="wd-wheel-clear" aria-label={t("wardrobe.emotes.clearPlace", { n: place + 1 })} onClick={() => put(place, null)}>
                  <Icon name="x" size={10} />
                </button>
              )}
            </div>
          );
        })}
        <div className="wd-wheel-hub" aria-live="polite">
          <Icon name="smile" size={18} />
          <span>{!supported ? t("wardrobe.emotes.notYet") : placing ? t("wardrobe.emotes.pickPlace", { name: shownName(placing) }) : t("wardrobe.emotes.hint")}</span>
        </div>
      </div>
    </div>
  );
}

/**
 * An owned emote's wheel action (the Store's item page and the Cosmetics panel): "Add to emote wheel" puts it in the first
 * empty place; with all eight full it opens the wheel's places to pick the one it replaces (nothing is replaced unasked);
 * on the wheel already, "Remove from wheel" takes it off. Edits go through the wheel saver (`createWheelSaver`).
 */
export function WheelButton({
  uuid,
  inventory,
  item,
  readOnly,
  motion,
  size,
  onSet,
}: {
  uuid: string;
  inventory: StoreInventory;
  item: StoreItem;
  readOnly: boolean;
  motion: boolean;
  size?: "lg";
  onSet: (edit: WheelEdit) => Promise<void>;
}) {
  const t = useT();
  const [busy, setBusy] = useState(false);
  const [picking, setPicking] = useState(false);
  const wheel = wheelOf(inventory);
  const onWheel = wheel.includes(item.cosmeticId);
  const supported = inventory.emotes != null;
  const owned = new Map(inventory.owned.map((o) => [o.cosmeticId, o]));
  const save = (edit: WheelEdit) => {
    setBusy(true);
    void onSet(edit).finally(() => setBusy(false));
  };
  const add = () => {
    if (wheelAdd(wheel, item.cosmeticId) === null) return setPicking((p) => !p);
    // On the wheel as last asked for, so it adds to edits still being saved (full by then: it waits for a pick).
    save((asked) => wheelAdd(asked, item.cosmeticId) ?? asked);
  };
  return (
    <>
      <Button
        variant={onWheel ? "secondary" : "primary"}
        size={size}
        icon={onWheel ? "x" : "plus"}
        disabled={readOnly || busy || (!onWheel && !supported)}
        loading={busy}
        aria-expanded={onWheel ? undefined : picking}
        onClick={() => (onWheel ? save((asked) => asked.map((id) => (id === item.cosmeticId ? null : id))) : add())}
      >
        {onWheel ? t("wardrobe.emotes.remove") : t("wardrobe.emotes.add")}
      </Button>
      {picking && !onWheel && (
        <div className="wd-wheel-pick" role="group" aria-label={t("wardrobe.emotes.pickPlace", { name: shownName(item) })}>
          <span className="faint">{t("wardrobe.emotes.pickPlace", { name: shownName(item) })}</span>
          <div className="wd-wheel-pick-places">
            {wheel.map((id, place) => {
              const there = id ? (owned.get(id) ?? null) : null;
              return (
                <button
                  key={place}
                  type="button"
                  className="wd-wheel-slot is-filled is-target"
                  title={there ? shownName(there) : undefined}
                  aria-label={there ? t("wardrobe.emotes.placeFilled", { n: place + 1, name: shownName(there) }) : t("wardrobe.emotes.placeEmpty", { n: place + 1 })}
                  disabled={readOnly || busy}
                  onClick={() => {
                    setPicking(false);
                    save((asked) => wheelAdd(asked, item.cosmeticId, place) ?? asked);
                  }}
                >
                  {there ? <ItemArt uuid={uuid} item={there} motion={motion} small /> : <span className="wd-wheel-n">{place + 1}</span>}
                </button>
              );
            })}
          </div>
        </div>
      )}
    </>
  );
}
