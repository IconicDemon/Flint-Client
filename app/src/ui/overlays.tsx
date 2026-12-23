import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  useSyncExternalStore,
  type ReactNode,
  type RefObject,
} from "react";
import { createPortal } from "react-dom";
import { useT } from "../lib/i18n";
import { sound, type Cue } from "../lib/sound";
import { Icon, type IconName } from "./Icon";

const FOCUSABLE = 'button:not([disabled]), [href], input:not([disabled]), select, textarea, [tabindex]:not([tabindex="-1"])';

export function useDismiss(open: boolean, onClose: () => void, refs: RefObject<HTMLElement | null>[]) {
  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        e.stopPropagation();
        onClose();
      }
    };
    const onDown = (e: PointerEvent) => {
      if (refs.some((r) => r.current?.contains(e.target as Node))) return;
      onClose();
    };
    document.addEventListener("keydown", onKey, true);
    document.addEventListener("pointerdown", onDown, true);
    return () => {
      document.removeEventListener("keydown", onKey, true);
      document.removeEventListener("pointerdown", onDown, true);
    };
  }, [open, onClose, refs]);
}

/** Must outlast --t-exit in tokens.css so the closing animation finishes before the overlay unmounts. */
const EXIT_MS = 140;

/**
 * Keeps an overlay mounted for a short exit animation after `open` turns false. Returns "open",
 * "closing" or null (unmounted). Reduced motion skips the exit.
 */
function usePresence(open: boolean): "open" | "closing" | null {
  const [shown, setShown] = useState(open);
  if (open && !shown) setShown(true);
  useEffect(() => {
    if (open || !shown) return;
    const reduced = document.documentElement.dataset.motion === "reduced";
    const timer = window.setTimeout(() => setShown(false), reduced ? 0 : EXIT_MS);
    return () => window.clearTimeout(timer);
  }, [open, shown]);
  return open ? "open" : shown ? "closing" : null;
}

/** The last value seen while open, so a closing overlay keeps showing what it showed (callers often clear their state on close). */
function useHeld<T>(value: T, open: boolean): T {
  const held = useRef(value);
  if (open) held.current = value;
  return open ? value : held.current;
}

type Placement = "bottom-start" | "bottom-end" | "top-start" | "top-end" | "right";
type Side = "top" | "bottom" | "right" | "left";

export function Popover({
  anchor,
  open,
  onClose,
  placement = "bottom-start",
  children,
  className = "",
  label,
  offset = 8,
  matchWidth = false,
}: {
  anchor: RefObject<HTMLElement | null>;
  open: boolean;
  onClose: () => void;
  placement?: Placement;
  children: ReactNode;
  className?: string;
  label?: string;
  offset?: number;
  /** At least as wide as its trigger (a select's menu). */
  matchWidth?: boolean;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const [pos, setPos] = useState<{ top: number; left: number; side: Side; origin: string; width: number } | null>(null);
  const refs = useRef([ref, anchor]).current;
  const presence = usePresence(open);
  const content = useHeld(children, open);
  useDismiss(open, onClose, refs);

  useLayoutEffect(() => {
    if (!open || !anchor.current || !ref.current) return;
    const place = () => {
      if (!anchor.current || !ref.current) return;
      const a = anchor.current.getBoundingClientRect();
      // offsetWidth/Height ignore the entrance transform, so measuring mid-animation stays exact.
      const w = matchWidth ? Math.max(ref.current.offsetWidth, a.width) : ref.current.offsetWidth;
      const h = ref.current.offsetHeight;
      const vw = window.innerWidth;
      const vh = window.innerHeight;
      const m = 8;
      // Prefer the requested side; flip to the opposite one when it doesn't fit there but does (or fits better) on the other.
      let side: Side = placement === "right" ? "right" : placement.startsWith("top") ? "top" : "bottom";
      const room = { top: a.top - offset - m, bottom: vh - a.bottom - offset - m, left: a.left - offset - m, right: vw - a.right - offset - m };
      if (side === "bottom" && h > room.bottom && room.top > room.bottom) side = "top";
      else if (side === "top" && h > room.top && room.bottom > room.top) side = "bottom";
      else if (side === "right" && w > room.right && room.left > room.right) side = "left";
      let top: number;
      let left: number;
      if (side === "right" || side === "left") {
        top = a.top;
        left = side === "right" ? a.right + offset : a.left - offset - w;
      } else {
        top = side === "top" ? a.top - h - offset : a.bottom + offset;
        left = placement.endsWith("end") ? a.right - w : a.left;
      }
      top = Math.max(m, Math.min(top, vh - h - m));
      left = Math.max(m, Math.min(left, vw - w - m));
      // Grow out of the trigger: the transform origin is the trigger's centre on the facing edge.
      const ox = Math.max(0, Math.min(w, a.left + a.width / 2 - left));
      const oy = Math.max(0, Math.min(h, a.top + a.height / 2 - top));
      const origin = side === "top" ? `${ox}px 100%` : side === "bottom" ? `${ox}px 0` : side === "right" ? `0 ${oy}px` : `100% ${oy}px`;
      const width = matchWidth ? a.width : 0;
      setPos((prev) => (prev && prev.top === top && prev.left === left && prev.side === side && prev.origin === origin && prev.width === width ? prev : { top, left, side, origin, width }));
    };
    place();
    // Stay attached when the window resizes, a scroller under the trigger moves, or either box changes size.
    window.addEventListener("resize", place);
    window.addEventListener("scroll", place, { capture: true, passive: true });
    const observer = typeof ResizeObserver === "undefined" ? null : new ResizeObserver(place);
    observer?.observe(ref.current);
    observer?.observe(anchor.current);
    return () => {
      window.removeEventListener("resize", place);
      window.removeEventListener("scroll", place, { capture: true });
      observer?.disconnect();
    };
  }, [open, anchor, placement, offset, matchWidth]);

  useEffect(() => {
    if (!open) return;
    const first = ref.current?.querySelector<HTMLElement>(FOCUSABLE);
    first?.focus({ preventScroll: true });
    const anchorEl = anchor.current;
    return () => anchorEl?.focus({ preventScroll: true });
  }, [open, anchor]);

  if (!presence) return null;
  return createPortal(
    <div
      ref={ref}
      role="dialog"
      aria-label={label}
      className={`popover ${className} ${presence === "closing" ? "is-closing" : ""}`}
      data-side={pos?.side}
      inert={presence === "closing"}
      style={{ top: pos?.top ?? -9999, left: pos?.left ?? -9999, transformOrigin: pos?.origin, minWidth: pos?.width || undefined }}
    >
      {content}
    </div>,
    document.body,
  );
}

export type MenuItem =
  | { type?: "item"; label: ReactNode; hint?: ReactNode; icon?: ReactNode; onSelect: () => void; danger?: boolean; disabled?: boolean; active?: boolean }
  | { type: "separator" }
  | { type: "heading"; label: string };

export function Menu({ items, onClose }: { items: MenuItem[]; onClose: () => void }) {
  const listRef = useRef<HTMLDivElement>(null);
  const move = (dir: 1 | -1) => {
    const buttons = Array.from(listRef.current?.querySelectorAll<HTMLButtonElement>("button:not([disabled])") ?? []);
    const i = buttons.indexOf(document.activeElement as HTMLButtonElement);
    buttons[(i + dir + buttons.length) % buttons.length]?.focus();
  };
  return (
    <div
      ref={listRef}
      className="menu"
      role="menu"
      onKeyDown={(e) => {
        if (e.key === "ArrowDown") {
          e.preventDefault();
          move(1);
        } else if (e.key === "ArrowUp") {
          e.preventDefault();
          move(-1);
        }
      }}
    >
      {items.map((item, i, all) => {
        if (item.type === "separator") return <div key={i} className="menu-sep" role="separator" />;
        if (item.type === "heading") return <div key={i} className="menu-heading">{item.label}</div>;
        return (
          <button
            key={i}
            type="button"
            role="menuitem"
            disabled={item.disabled}
            className={`menu-item ${item.danger ? "is-danger" : ""} ${item.active ? "is-active" : ""}`}
            onClick={() => {
              item.onSelect();
              onClose();
            }}
          >
            {item.icon && <span className="menu-icon">{item.icon}</span>}
            <span className="menu-label">{item.label}</span>
            {item.hint && <span className="menu-hint">{item.hint}</span>}
            {/* Where one row has the check, the others keep its room, so every row's hint ends in one column. */}
            {item.active ? <Icon name="check" size={15} className="menu-check" /> : all.some((o) => o.type !== "separator" && o.type !== "heading" && o.active) ? <span className="menu-check is-blank" aria-hidden /> : null}
          </button>
        );
      })}
    </div>
  );
}

export function Dropdown<T extends string>({
  value,
  options,
  onChange,
  label,
  className = "",
}: {
  value: T;
  /** `selected`: what the trigger says for that option, where the menu's group heading already names its kind. */
  options: { value: T; label: string; hint?: string; group?: string; selected?: string }[];
  onChange: (value: T) => void;
  label: string;
  className?: string;
}) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const [end, setEnd] = useState(false);
  const anchor = useRef<HTMLButtonElement>(null);
  const current = options.find((o) => o.value === value);
  return (
    <>
      <button
        ref={anchor}
        type="button"
        className={`dropdown-trigger ${className}`}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label={label}
        onClick={() => {
          // The menu is at least the trigger's width and lines up with it: by its right edge when the trigger sits in the
          // window's right half (a settings row's control), so a wider menu grows inwards and stays in the column.
          const r = anchor.current?.getBoundingClientRect();
          setEnd(!!r && r.left + r.width / 2 > window.innerWidth / 2);
          setOpen((o) => !o);
        }}
      >
        <span>{current?.selected ?? current?.label ?? t("ui.dropdown.placeholder")}</span>
        <Icon name="chevronDown" size={15} />
      </button>
      <Popover anchor={anchor} open={open} onClose={() => setOpen(false)} label={label} placement={end ? "bottom-end" : "bottom-start"} matchWidth>
        <Menu
          onClose={() => setOpen(false)}
          items={options.flatMap((o, i): MenuItem[] => [
            // A heading where a run of grouped options starts ("Profiles", "Versions").
            ...(o.group && o.group !== options[i - 1]?.group ? [{ type: "heading" as const, label: o.group }] : []),
            { label: o.label, hint: o.hint, active: o.value === value, onSelect: () => onChange(o.value) },
          ])}
        />
      </Popover>
    </>
  );
}

export function Modal({
  open,
  onClose,
  title,
  children,
  footer,
  width = 520,
  titleIcon,
  className = "",
}: {
  open: boolean;
  onClose: () => void;
  title: string;
  children: ReactNode;
  footer?: ReactNode;
  width?: number;
  /** A mark before the title (the Microsoft logo on its sign-in dialog). */
  titleIcon?: ReactNode;
  /** `is-top`: pinned to the top of the window instead of centred, for a dialog whose height changes while it's open. */
  className?: string;
}) {
  const t = useT();
  const ref = useRef<HTMLDivElement>(null);
  const presence = usePresence(open);
  const held = useHeld({ title, children, footer, titleIcon }, open);
  // Callers often pass a new onClose on every render (an inline arrow): kept in a ref, so the open sound, the focus and
  // the focus given back happen when the dialog opens and closes, not each time the page behind re-renders.
  const close = useRef(onClose);
  close.current = onClose;
  useEffect(() => {
    if (!open) return;
    const onClose = () => close.current();
    sound.play("open");
    const previous = document.activeElement as HTMLElement | null;
    const node = ref.current;
    (node?.querySelector<HTMLElement>("[data-autofocus]") ?? node?.querySelector<HTMLElement>(FOCUSABLE))?.focus();
    const onKey = (e: KeyboardEvent) => {
      // Escape in a menu opened from the dialog (a version picker, say) closes only the menu.
      if (e.key === "Escape" && !document.querySelector(".modal-backdrop ~ .popover:not(.is-closing)")) {
        e.stopPropagation();
        onClose();
      }
      if (e.key === "Tab" && node) {
        const items = Array.from(node.querySelectorAll<HTMLElement>(FOCUSABLE));
        if (!items.length) return;
        const first = items[0];
        const last = items[items.length - 1];
        if (e.shiftKey && document.activeElement === first) {
          e.preventDefault();
          last.focus();
        } else if (!e.shiftKey && document.activeElement === last) {
          e.preventDefault();
          first.focus();
        }
      }
    };
    document.addEventListener("keydown", onKey, true);
    return () => {
      document.removeEventListener("keydown", onKey, true);
      previous?.focus?.();
    };
  }, [open]);
  // While it's open the title bar shows no toast; its own feedback shows in it (ToastNotice).
  const host = useToastHold(open);
  if (!presence) return null;
  // While closing, the dialog is inert and lets clicks through, so the page behind is usable at once.
  return createPortal(
    <div
      className={`modal-backdrop ${presence === "closing" ? "is-closing" : ""}`}
      inert={presence === "closing"}
      onPointerDown={(e) => open && e.target === e.currentTarget && onClose()}
    >
      <div ref={ref} className={`modal ${className}`} role="dialog" aria-modal="true" aria-label={held.title} style={{ width }}>
        <header className="modal-head">
          <h2>
            {held.titleIcon && <span className="modal-title-icon">{held.titleIcon}</span>}
            {held.title}
          </h2>
          {/* One way out per dialog: a footer always carries its Cancel (or Close), so the × is only for dialogs without one. */}
          {!held.footer && (
            <button type="button" className="icon-btn icon-btn-sm icon-btn-ghost" aria-label={t("common.close")} onClick={onClose}>
              <Icon name="x" size={15} />
            </button>
          )}
        </header>
        <div className="modal-body">
          <ToastNotice host={host} />
          {held.children}
        </div>
        {held.footer && <footer className="modal-foot">{held.footer}</footer>}
      </div>
    </div>,
    document.body,
  );
}

/**
 * `describedId`: the label is also kept in the page (visually hidden) under this id, for the control inside to name in
 * aria-describedby, so screen readers and touch get what the hover shows. Above or below, the tooltip is kept inside
 * the window.
 */
export function Tooltip({ label, children, side = "top", describedId }: { label: string; children: ReactNode; side?: "top" | "right" | "bottom" | "left"; describedId?: string }) {
  const anchor = useRef<HTMLSpanElement>(null);
  const tip = useRef<HTMLSpanElement>(null);
  const [rect, setRect] = useState<DOMRect | null>(null);
  const timer = useRef<number | undefined>(undefined);
  const show = () => {
    window.clearTimeout(timer.current);
    timer.current = window.setTimeout(() => setRect(anchor.current?.getBoundingClientRect() ?? null), 380);
  };
  const hide = () => {
    window.clearTimeout(timer.current);
    setRect(null);
  };
  useEffect(() => () => window.clearTimeout(timer.current), []);
  useLayoutEffect(() => {
    const el = tip.current;
    if (!el || !rect || (side !== "top" && side !== "bottom")) return;
    const width = el.offsetWidth;
    const centre = rect.left + rect.width / 2;
    el.style.left = `${Math.min(Math.max(centre, width / 2 + 8), window.innerWidth - width / 2 - 8)}px`;
  }, [rect, side]);
  const style =
    rect &&
    (side === "right"
      ? { top: rect.top + rect.height / 2, left: rect.right + 12 }
      : side === "left"
        ? { top: rect.top + rect.height / 2, left: rect.left - 8 }
        : side === "bottom"
        ? { top: rect.bottom + 8, left: rect.left + rect.width / 2 }
        : { top: rect.top - 8, left: rect.left + rect.width / 2 });
  return (
    <span ref={anchor} className="tooltip-anchor" onPointerEnter={show} onPointerLeave={hide} onFocus={show} onBlur={hide}>
      {children}
      {describedId && (
        <span id={describedId} className="sr-only">
          {label}
        </span>
      )}
      {rect &&
        createPortal(
          <span ref={tip} role="tooltip" aria-hidden={describedId ? true : undefined} className={`tooltip tooltip-${side}`} style={style!}>
            {label}
          </span>,
          document.body,
        )}
    </span>
  );
}

type ToastAction = { label: string; onClick: () => void; primary?: boolean };

/**
 * `action`: one follow-up the toast offers (e.g. "Show in folder"); `actions`: two side by side (Accept and Decline). A
 * toast with either stays up a little longer. `icon` stands in for the tone's icon (a friend's head); `sound` for its
 * cue (null: none). `staleAfter`: news that only matters now ("Kestrel is online"): dropped if it is this old (ms) when it
 * comes to the front, and never kept in the notifications panel. `name`: the person the title is about ("{name} wants to
 * be friends"): where the title must give way, the words after the name go, never the name. `listed`: the notifications
 * panel already lists it from its own source (a friend request), so it isn't copied there. `background`: news from
 * elsewhere (friends, a download finishing): while a dialog is open it waits for the title bar. A toast without it,
 * raised while a dialog is open, is that dialog's own feedback and shows inside the dialog (ToastNotice).
 */
type Toast = {
  id: number;
  tone: "neutral" | "success" | "danger";
  title: string;
  body?: string;
  name?: string;
  action?: ToastAction;
  actions?: ToastAction[];
  icon?: ReactNode;
  /** A small mark on the icon that says what kind of toast it is (a friend request), seen at every squeeze step. */
  badge?: IconName;
  sound?: Cue | null;
  staleAfter?: number;
  listed?: boolean;
  background?: boolean;
};
type Shown = Toast & { ms: number; at: number; leaving?: boolean; deferred?: boolean };
/** A toast the notifications panel lists (it waited behind others when the panel opened). */
export type ListedToast = Shown;
type Notice = Shown & { host: number };
const ToastContext = createContext<(toast: Omit<Toast, "id">) => void>(() => {});

/** Toasts kept at most (the oldest go first). One shows at a time; the rest wait, counted as "+N" on it. */
const KEEP = 12;
/** The slide and fade in and out, from the bell's side (tokens: 160 ms). */
const LEAVE_MS = 160;
/** Waiting toasts the notifications panel keeps listed, newest first. */
const RECENT = 8;
/** A dialog's notice raised this shortly before it closed (its "done", as it closes) goes on to the title bar. */
const CLOSING_MS = 1500;
/** The notifications panel (shell/NotificationsBell.tsx) opens on this window event: "+N" sends it. */
export const OPEN_NOTES_EVENT = "flint:open-notes";

type Rail = {
  toast: Shown | null;
  waiting: number;
  dismiss: (id: number) => void;
  hold: (id: number, on: boolean) => void;
  mount: (delta: number) => void;
};
const RailContext = createContext<Rail | null>(null);

/** The notifications panel's side: the toasts it took from the queue (`recent`), how many wait (`waiting`: behind the
 * one shown; `held`: kept back while a dialog is open, counted on the bell), and the taking. */
type Inbox = { recent: ListedToast[]; waiting: number; held: number; take: () => void; clear: () => void };
const InboxContext = createContext<Inbox>({ recent: [], waiting: 0, held: 0, take: () => {}, clear: () => {} });

/** A dialog's own feedback, shown inside it (ToastNotice). */
type NoticeState = { notice: Notice | null; close: () => void };
const NoticeContext = createContext<NoticeState>({ notice: null, close: () => {} });

const reducedMotion = () => document.documentElement.dataset.motion === "reduced" || matchMedia("(prefers-reduced-motion: reduce)").matches;

/* Dialogs (Modal, the drawers, the Store panel, the chat lightbox), the last opened on top. While one is open the title
   bar shows no toast: news from elsewhere waits (the bell counts it) and plays when the last one closes; the dialog's own
   feedback shows inside it. */
let hostSeq = 0;
const hosts: number[] = [];
let hostsVersion = 0;
const hostWatchers = new Set<() => void>();
const watchHosts = (watcher: () => void) => {
  hostWatchers.add(watcher);
  return () => void hostWatchers.delete(watcher);
};
const hostsSnapshot = () => hostsVersion;
const hostsChanged = () => {
  hostsVersion++;
  hostWatchers.forEach((watcher) => watcher());
};
const topHost = () => hosts[hosts.length - 1] ?? null;

/** Marks a dialog open (`open`) for the toasts; returns its id, for its <ToastNotice host={id} />. */
export function useToastHold(open: boolean): number {
  const [id] = useState(() => ++hostSeq);
  useLayoutEffect(() => {
    if (!open) return;
    hosts.push(id);
    hostsChanged();
    return () => {
      hosts.splice(hosts.indexOf(id), 1);
      hostsChanged();
    };
  }, [open, id]);
  return id;
}

/**
 * Toasts live in the title bar (Shell renders <ToastRail /> there, just left of its chips and the bell): a band that
 * holds no page content, so a toast never covers anything a page shows. One shows at a time, newest first; a toast the
 * pointer or the keyboard is on stays (its time paused) until it is left. Before the shell, onboarding's header holds the
 * rail (its welcome step has none: the rail floats top right, under the window buttons). While a dialog is open no toast
 * shows (see useToastHold).
 */
export function ToastProvider({ children }: { children: ReactNode }) {
  // Newest first.
  const [toasts, setToasts] = useState<Shown[]>([]);
  const [recent, setRecent] = useState<ListedToast[]>([]);
  const [notice, setNotice] = useState<Notice | null>(null);
  // A toast the player is on (hovered or focused): it stays the one shown, and its time stands still.
  const [held, setHeld] = useState<number | null>(null);
  const [rails, setRails] = useState(0);
  useSyncExternalStore(watchHosts, hostsSnapshot, hostsSnapshot);
  const blocked = hosts.length > 0;
  const started = useRef(new Set<number>());
  // The latest list and hold, for callbacks that must not change with them.
  const latest = useRef({ toasts, held });
  latest.current = { toasts, held };

  // Every timeout the provider sets, cleared when it unmounts.
  const timers = useRef(new Set<number>());
  const later = useCallback((run: () => void, ms: number) => {
    const id = window.setTimeout(() => {
      timers.current.delete(id);
      run();
    }, ms);
    timers.current.add(id);
  }, []);
  useEffect(() => {
    const pending = timers.current;
    return () => {
      for (const id of pending) window.clearTimeout(id);
      pending.clear();
    };
  }, []);

  const drop = useCallback((id: number) => {
    started.current.delete(id);
    setToasts((prev) => prev.filter((x) => x.id !== id));
  }, []);
  /** Out with its slide (none with reduced motion), then gone. */
  const dismiss = useCallback(
    (id: number) => {
      if (reducedMotion()) return drop(id);
      setToasts((prev) => prev.map((x) => (x.id === id ? { ...x, leaving: true } : x)));
      later(() => drop(id), LEAVE_MS);
    },
    [drop, later],
  );
  const queue = useCallback(
    (shown: Shown) => {
      setToasts((prev) => {
        const next = [shown, ...prev];
        // Over the cap the oldest go, but never the one the player is on (its focus would fall to the page).
        for (let i = next.length - 1; i >= 0 && next.length > KEEP; i--) if (next[i].id !== latest.current.held) next.splice(i, 1);
        return next;
      });
      // Still waiting when it goes stale (its time starts only once it shows): dropped unseen.
      if (shown.staleAfter) later(() => !started.current.has(shown.id) && drop(shown.id), shown.staleAfter);
    },
    [drop, later],
  );
  const push = useCallback(
    (toast: Omit<Toast, "id">) => {
      const id = Date.now() + Math.random();
      // A plain notice is silent; only a result (done, failed) or a cue the caller picks is heard.
      const cue = toast.sound === undefined ? (toast.tone === "danger" ? "error" : toast.tone === "success" ? "success" : null) : toast.sound;
      if (cue) sound.play(cue);
      const ms = toast.tone === "danger" || toast.action || toast.actions?.length ? 7000 : 4200;
      const shown: Shown = { ...toast, id, ms, at: Date.now() };
      const host = topHost();
      // A dialog is open: its own feedback shows inside it; news from elsewhere waits for the title bar.
      if (host !== null && !toast.background) return setNotice({ ...shown, host });
      queue(host !== null ? { ...shown, deferred: true } : shown);
    },
    [queue],
  );
  // The browser dev mock only: screenshots raise toasts without a real event (FlintQA groups109 shots).
  useEffect(() => {
    if (!import.meta.env.DEV) return;
    const w = window as unknown as { __flintToast?: typeof push };
    w.__flintToast = push;
    return () => void delete w.__flintToast;
  }, [push]);

  // A dialog's notice goes with it; one raised as it closed (its "done") goes on to the title bar.
  useEffect(() => {
    if (!notice || hosts.includes(notice.host)) return;
    setNotice(null);
    if (Date.now() - notice.at < CLOSING_MS) {
      const { host, ...rest } = notice;
      void host;
      queue(topHost() !== null ? { ...rest, at: Date.now(), deferred: true } : { ...rest, at: Date.now() });
    }
  });
  const closeNotice = useCallback(() => setNotice(null), []);

  const front = toasts.find((x) => x.id === held) ?? toasts[0] ?? null;
  const toast = blocked ? null : front;
  const waiting = blocked ? 0 : toasts.filter((x) => !x.leaving).length - (toast && !toast.leaving ? 1 : 0);
  const heldBack = blocked ? toasts.filter((x) => x.deferred).length : 0;

  // Its time runs only while it shows and nobody is on it; what is left carries over a pause (a dialog, too).
  const left = useRef(new Map<number, number>());
  const shownId = useRef<number | null>(null);
  const interrupted = useRef<number | null>(null);
  const wasBlocked = useRef(false);
  // A dialog opened: the toast showing stops where it is. The last dialog closed: that toast goes on first, then what
  // came meanwhile, in the order it came.
  useLayoutEffect(() => {
    if (blocked === wasBlocked.current) return;
    wasBlocked.current = blocked;
    if (blocked) {
      interrupted.current = shownId.current;
      shownId.current = null;
      return;
    }
    const first = interrupted.current;
    setToasts((prev) => {
      const came = prev.filter((x) => x.deferred).reverse().map((x) => ({ ...x, deferred: false }));
      const rest = prev.filter((x) => !x.deferred);
      const at = rest.findIndex((x) => x.id === first);
      const resumed = at >= 0 ? rest.splice(at, 1) : [];
      return [...resumed, ...came, ...rest];
    });
  }, [blocked]);
  const paused = !!toast && held === toast.id;
  useEffect(() => {
    if (!toast || toast.leaving) return;
    if (shownId.current !== toast.id) {
      shownId.current = toast.id;
      // News that only matters now, back at the front after newer toasts or a dialog: gone unseen if it went stale.
      if (toast.staleAfter && !paused && Date.now() - toast.at > toast.staleAfter) return drop(toast.id);
    }
    if (paused) return;
    started.current.add(toast.id);
    const ms = left.current.get(toast.id) ?? toast.ms;
    const since = performance.now();
    const timer = window.setTimeout(() => dismiss(toast.id), ms);
    return () => {
      window.clearTimeout(timer);
      left.current.set(toast.id, Math.max(800, ms - (performance.now() - since)));
    };
  }, [toast, paused, dismiss, drop]);
  // What the list no longer holds (gone, or over the cap) is forgotten.
  useEffect(() => {
    const ids = new Set(toasts.map((x) => x.id));
    for (const id of left.current.keys()) if (!ids.has(id)) left.current.delete(id);
    for (const id of started.current) if (!ids.has(id)) started.current.delete(id);
    if (held !== null && !ids.has(held)) setHeld(null);
  }, [toasts, held]);

  /** The notifications panel opened: the toasts waiting behind the one shown move into its list and stop replaying. A
   * friend request is listed there from its source already; news that only matters now isn't kept. */
  const take = useCallback(() => {
    const { toasts: list, held: on } = latest.current;
    const shown = list.find((x) => x.id === on) ?? list[0];
    const moving = list.filter((x) => x !== shown && !x.leaving);
    if (!moving.length) return;
    const ids = new Set(moving.map((x) => x.id));
    setToasts((prev) => prev.filter((x) => !ids.has(x.id)));
    const kept = moving.filter((x) => !x.listed && !x.staleAfter);
    if (kept.length) setRecent((prev) => [...kept, ...prev.filter((x) => !ids.has(x.id))].slice(0, RECENT));
  }, []);
  const clear = useCallback(() => setRecent([]), []);

  const hold = useCallback((id: number, on: boolean) => setHeld((h) => (on ? id : h === id ? null : h)), []);
  const mount = useCallback((delta: number) => setRails((n) => n + delta), []);
  const rail = useMemo<Rail>(() => ({ toast, waiting, dismiss, hold, mount }), [toast, waiting, dismiss, hold, mount]);
  const inbox = useMemo<Inbox>(() => ({ recent, waiting, held: heldBack, take, clear }), [recent, waiting, heldBack, take, clear]);
  const notes = useMemo<NoticeState>(() => ({ notice, close: closeNotice }), [notice, closeNotice]);

  return (
    <RailContext.Provider value={rail}>
      <InboxContext.Provider value={inbox}>
        <NoticeContext.Provider value={notes}>
          <ToastContext.Provider value={push}>
            {children}
            {rails === 0 && <RailView rail={rail} floating />}
          </ToastContext.Provider>
        </NoticeContext.Provider>
      </InboxContext.Provider>
    </RailContext.Provider>
  );
}

/** Where the title bar (or onboarding's header) shows toasts. Counted in a layout effect, so the floating rail is gone
 * before a paint. */
export function ToastRail() {
  const rail = useContext(RailContext);
  const mount = rail?.mount;
  useLayoutEffect(() => {
    if (!mount) return;
    mount(1);
    return () => mount(-1);
  }, [mount]);
  return rail ? <RailView rail={rail} /> : null;
}

/** For the notifications panel: the toasts it lists, and taking the waiting ones when it opens. */
export const useToastInbox = () => useContext(InboxContext);

/** A dialog's own feedback (a toast raised while it is the top dialog), in its flow: a line with the tone's icon, the
 * words, its follow-up and ×. Read out at once (an error) or politely. */
export function ToastNotice({ host }: { host: number }) {
  const t = useT();
  const { notice, close } = useContext(NoticeContext);
  if (!notice || notice.host !== host) return null;
  const actions = notice.actions?.length ? notice.actions : notice.action ? [notice.action] : [];
  return (
    <div className={`toast-notice toast-${notice.tone}`} role={notice.tone === "danger" ? "alert" : "status"}>
      {notice.icon ? <span className="toast-media">{notice.icon}</span> : <Icon name={notice.tone === "danger" ? "alert" : notice.tone === "success" ? "check" : "info"} size={16} />}
      <span className="toast-notice-text">
        <strong>{notice.title}</strong>
        {notice.body && <span>{notice.body}</span>}
      </span>
      {actions.map((action) => (
        <button
          key={action.label}
          type="button"
          className={`toast-action ${action.primary ? "is-primary" : ""}`}
          onClick={() => {
            action.onClick();
            close();
          }}
        >
          {action.label}
        </button>
      ))}
      <button type="button" className="icon-btn icon-btn-sm icon-btn-ghost" aria-label={t("common.dismiss")} onClick={close}>
        <Icon name="x" size={14} />
      </button>
    </div>
  );
}

/* The steps a toast and its bar take, in turn, where the bar is short of room, until the name is whole, nothing is
   clipped and the window buttons keep their place: the jobs, status and update chips keep only their icon; the account
   chip shows only its head; the preview goes (never a stub like "Ni…"); "+N" goes (the bell counts them too); a request's
   × goes, then its Decline shows only its icon; the words after the name go when only a stub of them would show
   ("Ashwyn …"); last the rail lets go of its 300 px floor. A step hides visually only: the screen-reader line always
   holds the whole message. */
type Step = "chips" | "account" | "preview" | "more" | "close" | "decline" | "words" | "floor";
const STUB_PX = 64;
const WORDS_STUB_PX = 48;

function squeeze(rail: HTMLElement, bar: HTMLElement | null) {
  const toast = rail.querySelector<HTMLElement>(":scope > .toast");
  const apply = (on: Step[]) => {
    if (toast) toast.dataset.squeeze = on.join(" ");
    if (bar) {
      const marks = on.filter((s) => s === "chips" || s === "account").join(" ");
      if (marks) bar.dataset.squeeze = marks;
      else delete bar.dataset.squeeze;
    }
    rail.toggleAttribute("data-floorless", on.includes("floor"));
  };
  apply([]);
  if (!toast) return;
  // The bar's own steps help only when the bar is what holds the rail back: below its 560 px most, or overflowing. A long
  // line (a German request at 1920) in a rail already at its most gives way inside the toast; the chips keep their words.
  const most = parseFloat(getComputedStyle(rail).maxWidth);
  const barTight = !!bar && (rail.getBoundingClientRect().width < most - 0.5 || bar.scrollWidth > bar.clientWidth + 0.5);
  const steps: Step[] = [];
  if (barTight && bar?.querySelector(".jobs-chip, .update-chip")) steps.push("chips");
  if (barTight && bar?.querySelector(".account-chip")) steps.push("account");
  if (toast.querySelector(".toast-preview")) steps.push("preview");
  if (toast.querySelector(".toast-more")) steps.push("more");
  if (toast.querySelectorAll(".toast-action").length > 1) steps.push("close", "decline");
  if (toast.querySelector(".toast-words.is-after")) steps.push("words");
  if (bar) steps.push("floor");
  const cut = (el: Element | null) => !!el && el.scrollWidth > el.clientWidth + 0.5;
  // `whole`: the words after the name must show whole (the chips never take their words back by cutting the title).
  const fits = (whole = false) => {
    if (cut(toast) || cut(toast.querySelector(".toast-name"))) return false;
    const preview = toast.querySelector<HTMLElement>(".toast-preview");
    if (preview && preview.offsetParent && cut(preview) && preview.clientWidth < STUB_PX) return false;
    const words = toast.querySelector<HTMLElement>(".toast-words.is-after");
    if (words && words.offsetParent && cut(words) && (whole || words.clientWidth < WORDS_STUB_PX)) return false;
    if (!bar) return true;
    // A chip squeezed by the bar's flex clips its own words (the update chips hide their overflow): never a hard cut.
    for (const chip of bar.querySelectorAll(".jobs-chip, .update-chip, .account-chip")) if (cut(chip)) return false;
    return bar.scrollWidth <= bar.clientWidth + 0.5;
  };
  let on: Step[] = steps;
  for (let n = 0; n <= steps.length; n++) {
    apply(steps.slice(0, n));
    if (fits()) {
      on = steps.slice(0, n);
      break;
    }
  }
  // Then the bar gets back what it no longer needs to give: once the toast's own steps have made room, the chips (then
  // the account chip) take their words back if everything still fits. The toast's own steps are never undone here.
  for (const step of ["chips", "account"] as const) {
    if (!on.includes(step) || !on.some((s) => s !== "chips" && s !== "account")) continue;
    // Title words that show whole with the step stay whole without it (no "befre…" for a chip's word).
    apply(on);
    const words = toast.querySelector<HTMLElement>(".toast-words.is-after");
    const whole = !!words?.offsetParent && !cut(words);
    const without = on.filter((s) => s !== step);
    apply(without);
    if (fits(whole)) on = without;
  }
  apply(on);
}

function splitName(title: string, name: string | undefined) {
  const at = name ? title.indexOf(name) : -1;
  if (!name || at < 0 || title === name) return null;
  return { before: title.slice(0, at), name, after: title.slice(at + name.length) };
}

function RailView({ rail, floating = false }: { rail: Rail; floating?: boolean }) {
  const t = useT();
  const { toast, waiting, dismiss, hold } = rail;
  const box = useRef<HTMLDivElement>(null);

  // The squeeze steps after every change; and when the bar's room changes (a chip comes or goes, the account name loads,
  // the window resizes): one ResizeObserver on the bar and its parts.
  useLayoutEffect(() => {
    const node = box.current;
    if (node) squeeze(node, floating ? null : node.closest<HTMLElement>("[data-toast-bar]"));
  });
  useEffect(() => {
    const node = box.current;
    const bar = floating ? null : node?.closest<HTMLElement>("[data-toast-bar]");
    if (!node || !bar || typeof ResizeObserver === "undefined") return;
    let frame = 0;
    const observer = new ResizeObserver(() => {
      cancelAnimationFrame(frame);
      frame = requestAnimationFrame(() => squeeze(node, bar));
    });
    observer.observe(bar);
    for (const part of bar.children) observer.observe(part);
    return () => {
      cancelAnimationFrame(frame);
      observer.disconnect();
      delete bar.dataset.squeeze;
    };
  }, [floating]);

  // A keyboard dismissal inside a toast: focus moves to the next toast, or to the bell; never to the page's body. A mouse
  // dismissal leaves focus be, and focus gone elsewhere (an action opened a page) is let go.
  const hadFocus = useRef(false);
  useLayoutEffect(() => {
    if (!hadFocus.current) return;
    const active = document.activeElement;
    if (active && active !== document.body) {
      if (!box.current?.contains(active)) hadFocus.current = false;
      return;
    }
    hadFocus.current = false;
    const next = box.current?.querySelector<HTMLElement>(".toast:not(.is-leaving) button");
    (next ?? document.querySelector<HTMLElement>(".note-bell"))?.focus({ preventScroll: true });
  });
  const leave = (id: number, keyboard: boolean) => {
    hadFocus.current = keyboard && !!box.current?.contains(document.activeElement);
    dismiss(id);
  };
  const act = (id: number, action: ToastAction) => (
    <button
      key={action.label}
      type="button"
      className={`toast-action ${action.primary ? "is-primary" : "is-secondary"}`}
      aria-label={action.label}
      onClick={(e) => {
        if (action.primary) sound.play("tap");
        action.onClick();
        leave(id, e.detail === 0);
      }}
    >
      <span className="toast-action-label" aria-hidden>
        {action.label}
      </span>
      {!action.primary && <Icon name="x" size={14} className="toast-action-icon" />}
    </button>
  );
  const actions = toast ? (toast.actions?.length ? toast.actions : toast.action ? [toast.action] : []) : [];
  const title = toast ? splitName(toast.title, toast.name) : null;
  const said = toast ? (toast.body ? `${toast.title}: ${toast.body}` : toast.title) : "";
  return (
    // The one live region for toasts (polite): a toast's words are read once, when it comes up, always whole (the line
    // that gives way to the bar is for the eye only).
    <div
      ref={box}
      className={`toast-rail ${floating ? "is-floating" : ""}`}
      aria-live="polite"
      aria-atomic="false"
      onBlur={(e) => {
        if (e.relatedTarget && !e.currentTarget.contains(e.relatedTarget as Node)) hadFocus.current = false;
      }}
    >
      {toast && (
        <div
          key={toast.id}
          className={`toast toast-${toast.tone} ${toast.icon ? "has-media" : ""} ${toast.leaving ? "is-leaving" : ""}`}
          onPointerEnter={() => hold(toast.id, true)}
          onPointerLeave={() => !box.current?.contains(document.activeElement) && hold(toast.id, false)}
          onFocus={() => hold(toast.id, true)}
          onBlur={(e) => !e.currentTarget.contains(e.relatedTarget as Node | null) && !e.currentTarget.matches(":hover") && hold(toast.id, false)}
          onKeyDown={(e) => {
            if (e.key !== "Escape") return;
            e.stopPropagation();
            leave(toast.id, true);
          }}
        >
          {toast.icon ? (
            <span className="toast-media">
              {toast.icon}
              {toast.badge && (
                <span className="toast-badge" aria-hidden>
                  <Icon name={toast.badge} size={10} />
                </span>
              )}
            </span>
          ) : (
            <Icon name={toast.tone === "danger" ? "alert" : toast.tone === "success" ? "check" : "info"} size={16} />
          )}
          <span className="sr-only">{said}</span>
          <span className="toast-line" title={said} aria-hidden>
            {title ? (
              <strong className="toast-title has-name">
                {title.before && <span className="toast-words">{title.before}</span>}
                <span className="toast-name">{title.name}</span>
                {title.after && <span className="toast-words is-after">{title.after}</span>}
              </strong>
            ) : (
              <strong className="toast-title">{toast.title}</strong>
            )}
            {toast.body && <span className="toast-preview">: {toast.body.replace(/\s+/g, " ")}</span>}
          </span>
          {actions.length > 0 && <span className="toast-actions">{actions.map((action) => act(toast.id, action))}</span>}
          {waiting > 0 && (
            <button type="button" className="toast-more" aria-label={t("common.toastsWaiting", { count: waiting })} onClick={() => window.dispatchEvent(new Event(OPEN_NOTES_EVENT))}>
              <span aria-hidden>+{waiting}</span>
            </button>
          )}
          <button type="button" className="icon-btn icon-btn-sm icon-btn-ghost toast-close" aria-label={t("common.dismiss")} onClick={(e) => leave(toast.id, e.detail === 0)}>
            <Icon name="x" size={14} />
          </button>
        </div>
      )}
    </div>
  );
}

export const useToast = () => useContext(ToastContext);
