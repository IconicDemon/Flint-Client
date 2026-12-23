/*
 * The chat's emoji picker. Loaded only when it is first opened (Chat.tsx imports it lazily), with its list
 * (src/data/emoji.json: unicode-emoji-json and emojilib, MIT). Search, the recent ones and the skin tone are kept on this
 * computer; arrows move through the grid, Enter picks, Esc closes. The emoji are the system's own (its emoji font); the
 * list leaves out the ones that font can't draw. The logic is lib/emoji.ts.
 */
import { memo, useCallback, useEffect, useMemo, useRef, useState, type KeyboardEvent, type MouseEvent } from "react";
import data from "../../data/emoji.json";
import { GROUPS, pushRecent, readRecent, readTone, RECENT_KEY, searchEmoji, shownEmoji, SKIN_TONES, supportedVersion, TONE_KEY, unpack, withSkinTone, type Emoji, type EmojiData, type GroupSlug, type SkinTone } from "../../lib/emoji";
import { useT, type MessageKey } from "../../lib/i18n";

/** The grid's width in emoji: fixed, so the arrows know the rows without measuring anything. */
const COLUMNS = 9;

const GROUP_KEYS: Record<GroupSlug | "recent", MessageKey> = {
  recent: "friends.emoji.groups.recent",
  smileys_emotion: "friends.emoji.groups.smileys",
  people_body: "friends.emoji.groups.people",
  animals_nature: "friends.emoji.groups.nature",
  food_drink: "friends.emoji.groups.food",
  travel_places: "friends.emoji.groups.travel",
  activities: "friends.emoji.groups.activities",
  objects: "friends.emoji.groups.objects",
  symbols: "friends.emoji.groups.symbols",
  flags: "friends.emoji.groups.flags",
};
const GROUP_ICONS: Record<GroupSlug | "recent", string> = {
  recent: "\u{1F552}",
  smileys_emotion: "\u{1F600}",
  people_body: "\u{1F44B}",
  animals_nature: "\u{1F43B}",
  food_drink: "\u{1F354}",
  travel_places: "\u{1F697}",
  activities: "\u26BD",
  objects: "\u{1F4A1}",
  symbols: "\u2764\uFE0F",
  flags: "\u{1F3F3}\uFE0F",
};
const TONE_KEYS: MessageKey[] = [
  "friends.emoji.tones.none",
  "friends.emoji.tones.light",
  "friends.emoji.tones.mediumLight",
  "friends.emoji.tones.medium",
  "friends.emoji.tones.mediumDark",
  "friends.emoji.tones.dark",
];

/**
 * Does this system draw `emoji` as one colour picture? Drawn twice in two ink colours: a colour emoji ignores the ink and
 * both copies match; a missing one (a box, or plain text) takes the ink. A sequence drawn as its parts side by side is
 * wider than one emoji. (The two inks are only for this test, never shown.)
 */
function canvasProbe(): ((emoji: string) => boolean) | null {
  try {
    const canvas = document.createElement("canvas");
    canvas.width = 64;
    canvas.height = 32;
    const g = canvas.getContext("2d", { willReadFrequently: true });
    if (!g) return null;
    g.font = '24px "Segoe UI Emoji", "Apple Color Emoji", "Noto Color Emoji", sans-serif';
    g.textBaseline = "top";
    const one = g.measureText("\u{1F600}").width;
    return (emoji) => {
      g.clearRect(0, 0, 64, 32);
      g.fillStyle = "#f00";
      g.fillText(emoji, 0, 2);
      g.fillStyle = "#00f";
      g.fillText(emoji, 32, 2);
      const a = g.getImageData(0, 0, 32, 32).data;
      const b = g.getImageData(32, 0, 32, 32).data;
      let ink = false;
      for (let i = 0; i < a.length; i += 4) {
        if (a[i + 3] === 0) continue;
        ink = true;
        if (a[i] !== b[i] || a[i + 2] !== b[i + 2]) return false;
      }
      return ink && g.measureText(emoji).width < one * 1.5;
    };
  } catch {
    return null;
  }
}

/** Worked out once a session, the first time the picker opens. */
let list: { all: Emoji[]; maxVersion: number } | null = null;
function emojiList() {
  if (!list) {
    const probe = canvasProbe();
    const maxVersion = probe ? supportedVersion(probe) : Infinity;
    list = { all: unpack(data as unknown as EmojiData, maxVersion), maxVersion };
  }
  return list;
}

const readStored = (key: string) => {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
};
const store = (key: string, value: string) => {
  try {
    localStorage.setItem(key, value);
  } catch {
    // Without storage, recents and the tone last until Flint closes.
  }
};

type Section = { id: GroupSlug | "recent" | "results"; emoji: Emoji[]; start: number };

/** `keepOpen`: Shift was held (several in a row). */
export default function EmojiPicker({ onPick, onClose }: { onPick: (emoji: string, keepOpen: boolean) => void; onClose: () => void }) {
  const t = useT();
  const { all, maxVersion } = emojiList();
  const [query, setQuery] = useState("");
  const [tone, setTone] = useState<SkinTone>(() => readTone(readStored(TONE_KEY)));
  const [toneOpen, setToneOpen] = useState(false);
  const [recent, setRecent] = useState<string[]>(() => readRecent(readStored(RECENT_KEY)));
  const [active, setActive] = useState(0);
  const [hover, setHover] = useState<Emoji | null>(null);
  const root = useRef<HTMLDivElement>(null);
  const grid = useRef<HTMLDivElement>(null);
  const search = useRef<HTMLInputElement>(null);

  const byEmoji = useMemo(() => new Map(all.map((e) => [e.emoji, e])), [all]);
  const byGroup = useMemo(() => GROUPS.map((g) => [g, all.filter((e) => e.group === g)] as const), [all]);
  const sections = useMemo<Section[]>(() => {
    const out: Section[] = [];
    let start = 0;
    const add = (id: Section["id"], emoji: Emoji[]) => {
      if (emoji.length === 0) return;
      out.push({ id, emoji, start });
      start += emoji.length;
    };
    if (query.trim()) {
      add("results", searchEmoji(all, query));
      return out;
    }
    add("recent", recent.map((e) => byEmoji.get(e)).filter((e): e is Emoji => !!e));
    for (const [group, emoji] of byGroup) add(group, emoji);
    return out;
  }, [all, byEmoji, byGroup, query, recent]);
  const total = sections.reduce((n, s) => n + s.emoji.length, 0);
  const at = Math.min(active, Math.max(0, total - 1));
  const emojiAt = (i: number) => {
    for (const s of sections) if (i < s.start + s.emoji.length) return s.emoji[i - s.start];
    return undefined;
  };
  const shown = hover ?? emojiAt(at) ?? null;

  useEffect(() => search.current?.focus({ preventScroll: true }), []);
  useEffect(() => setActive(0), [query]);

  // A click anywhere else closes it (the composer's emoji button toggles it itself).
  useEffect(() => {
    const away = (e: PointerEvent) => {
      const target = e.target as Element | null;
      if (root.current?.contains(target) || target?.closest?.("[data-emoji-toggle]")) return;
      onClose();
    };
    document.addEventListener("pointerdown", away, true);
    return () => document.removeEventListener("pointerdown", away, true);
  }, [onClose]);

  // Stable, so a hover or a move re-renders only the groups whose look changed.
  const latest = useRef({ recent, tone, onPick });
  latest.current = { recent, tone, onPick };
  const pick = useCallback(
    (e: Emoji, keepOpen: boolean) => {
      const { recent, tone, onPick } = latest.current;
      const next = pushRecent(recent, e.emoji);
      setRecent(next);
      store(RECENT_KEY, JSON.stringify(next));
      onPick(shownEmoji(e, tone, maxVersion), keepOpen);
    },
    [maxVersion],
  );

  const chooseTone = (next: SkinTone) => {
    setTone(next);
    setToneOpen(false);
    store(TONE_KEY, String(next));
  };

  const focusAt = (i: number) => {
    const clamped = Math.max(0, Math.min(total - 1, i));
    setActive(clamped);
    const el = grid.current?.querySelector<HTMLElement>(`[data-i="${clamped}"]`);
    el?.focus({ preventScroll: true });
    el?.scrollIntoView({ block: "nearest" });
  };

  /** The index one row up or down: same column, into the next section's first (or the last section's last) row. */
  const rowMove = (i: number, down: boolean) => {
    const s = sections.find((x) => i < x.start + x.emoji.length);
    if (!s) return i;
    const local = i - s.start;
    const column = local % COLUMNS;
    if (down) {
      if (local + COLUMNS < s.emoji.length) return i + COLUMNS;
      const lastRowStart = Math.floor((s.emoji.length - 1) / COLUMNS) * COLUMNS;
      if (local < lastRowStart) return s.start + s.emoji.length - 1;
      const next = sections[sections.indexOf(s) + 1];
      return next ? next.start + Math.min(column, next.emoji.length - 1) : i;
    }
    if (local >= COLUMNS) return i - COLUMNS;
    const before = sections[sections.indexOf(s) - 1];
    if (!before) return -1;
    const lastRow = Math.floor((before.emoji.length - 1) / COLUMNS) * COLUMNS;
    return before.start + Math.min(lastRow + column, before.emoji.length - 1);
  };

  const onGridKey = (e: KeyboardEvent) => {
    const moves: Record<string, () => number> = {
      ArrowRight: () => at + 1,
      ArrowLeft: () => at - 1,
      ArrowDown: () => rowMove(at, true),
      ArrowUp: () => rowMove(at, false),
      Home: () => 0,
      End: () => total - 1,
    };
    const move = moves[e.key];
    if (!move) return;
    e.preventDefault();
    const next = move();
    if (next < 0) search.current?.focus();
    else focusAt(next);
  };

  const onKeyDown = (e: KeyboardEvent) => {
    if (e.key === "Escape") {
      e.stopPropagation();
      e.preventDefault();
      if (toneOpen) setToneOpen(false);
      else onClose();
    }
  };

  const jump = (id: Section["id"]) => {
    const el = grid.current?.querySelector<HTMLElement>(`[data-section="${id}"]`);
    if (!el || !grid.current) return;
    grid.current.scrollTop = el.offsetTop - grid.current.offsetTop;
    const s = sections.find((x) => x.id === id);
    if (s) setActive(s.start);
  };

  const noResults = query.trim() !== "" && total === 0;
  const toneSample = withSkinTone("\u270B", tone);
  return (
    <div ref={root} className="emoji-picker" role="dialog" aria-label={t("friends.emoji.button")} onKeyDown={onKeyDown}>
      <div className="emoji-top">
        <input
          ref={search}
          className="emoji-search"
          type="search"
          value={query}
          placeholder={t("friends.emoji.search")}
          aria-label={t("friends.emoji.search")}
          onChange={(e) => setQuery(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "ArrowDown" && total > 0) {
              e.preventDefault();
              focusAt(0);
            } else if (e.key === "Enter" && total > 0) {
              e.preventDefault();
              const first = emojiAt(0);
              if (first) pick(first, e.shiftKey);
            }
          }}
        />
        <button type="button" className="emoji-tone-btn" aria-label={t("friends.emoji.tone")} title={t("friends.emoji.tone")} aria-expanded={toneOpen} onClick={() => setToneOpen((o) => !o)}>
          {toneSample}
        </button>
        {toneOpen && (
          <div className="emoji-tones" role="radiogroup" aria-label={t("friends.emoji.tone")}>
            {SKIN_TONES.map((_, i) => (
              <button
                key={i}
                type="button"
                role="radio"
                aria-checked={tone === i}
                aria-label={t(TONE_KEYS[i])}
                title={t(TONE_KEYS[i])}
                className={`emoji-tone ${tone === i ? "is-on" : ""}`}
                autoFocus={tone === i}
                onClick={() => chooseTone(i as SkinTone)}
              >
                {withSkinTone("\u270B", i)}
              </button>
            ))}
          </div>
        )}
      </div>
      {!query.trim() && (
        <div className="emoji-tabs" role="toolbar" aria-label={t("friends.emoji.button")}>
          {sections.map((s) => (
            <button key={s.id} type="button" className="emoji-tab" tabIndex={-1} aria-label={t(GROUP_KEYS[s.id as GroupSlug])} title={t(GROUP_KEYS[s.id as GroupSlug])} onClick={() => jump(s.id)}>
              {GROUP_ICONS[s.id as GroupSlug]}
            </button>
          ))}
        </div>
      )}
      <div ref={grid} className="emoji-body scroll" onKeyDown={onGridKey} onMouseLeave={() => setHover(null)}>
        {noResults && <p className="emoji-none faint">{t("friends.emoji.none")}</p>}
        {sections.map((s) => (
          <EmojiSection key={s.id} section={s} active={at >= s.start && at < s.start + s.emoji.length ? at - s.start : -1} tone={tone} maxVersion={maxVersion} label={s.id === "results" ? null : t(GROUP_KEYS[s.id])} onPick={pick} onHover={setHover} onFocusAt={setActive} />
        ))}
      </div>
      <div className="emoji-foot" aria-hidden>
        {shown && (
          <>
            <span className="emoji-foot-glyph">{shownEmoji(shown, tone, maxVersion)}</span>
            <span className="emoji-foot-name">{shown.name}</span>
          </>
        )}
      </div>
    </div>
  );
}

type SectionProps = {
  section: Section;
  /** The focusable emoji's place in this group, -1 when it's in another. */
  active: number;
  tone: SkinTone;
  maxVersion: number;
  label: string | null;
  onPick: (e: Emoji, keepOpen: boolean) => void;
  onHover: (e: Emoji) => void;
  onFocusAt: (i: number) => void;
};

/** One group. Off-screen groups skip layout and paint (content-visibility), so the whole list costs one screen. */
const EmojiSection = memo(function EmojiSection({ section, active, tone, maxVersion, label, onPick, onHover, onFocusAt }: SectionProps) {
  const rows = Math.ceil(section.emoji.length / COLUMNS);
  return (
    <section className="emoji-group" data-section={section.id} style={{ containIntrinsicSize: `auto ${rows * 36 + (label ? 26 : 0)}px` }}>
      {label && <h3 className="emoji-group-title">{label}</h3>}
      <div className="emoji-grid" role="group" aria-label={label ?? undefined}>
        {section.emoji.map((e, k) => {
          const i = section.start + k;
          return (
            <button
              key={e.emoji}
              type="button"
              className="emoji-cell"
              data-i={i}
              tabIndex={active === k ? 0 : -1}
              aria-label={e.name}
              onClick={(ev: MouseEvent) => onPick(e, ev.shiftKey)}
              onKeyDown={(ev) => {
                if (ev.key === "Enter" || ev.key === " ") {
                  ev.preventDefault();
                  onPick(e, ev.shiftKey);
                }
              }}
              onMouseEnter={() => onHover(e)}
              onFocus={() => onFocusAt(i)}
            >
              {shownEmoji(e, tone, maxVersion)}
            </button>
          );
        })}
      </div>
    </section>
  );
});
