// Flint's seasonal look in the launcher (lib/season.ts decides when). While a season runs: the Village video behind Home
// (the only Home background then) with light pixel snow kept out of the UI, and the card on Christmas Day; no chip in
// the top bar (audit G8); the small extras (snowman, sleigh, New Year fireworks) play behind Home's UI, never over it.
// The UI itself is never dressed (audit G10). While it is off, nothing here
// renders, styles, listens or fetches: the old look exactly.
import { createContext, useCallback, useContext, useEffect, useLayoutEffect, useMemo, useRef, useState, type CSSProperties, type ReactNode, type RefObject } from "react";
import { createPortal } from "react-dom";
import { api } from "../../lib/api";
import { LoopWallpaper, useGameRunning, usePageVisible, useSettled, type LoopSource } from "../home/LoopWallpaper";
import { useT } from "../../lib/i18n";
import { useToast } from "../../ui/overlays";
import {
  DEFAULT_SEASON_CONFIG,
  celebratedYear,
  effectiveSeason,
  isChristmasDay,
  msToNextMinute,
  newYearMidnight,
  newYearPhase,
  parseConfig,
  parsePreview,
  seasonClock,
  seasonNear,
  snowMask,
  type Preview,
  type SeasonConfig,
  type SeasonId,
} from "../../lib/season";
import { useSettings } from "../../lib/settings";
import { useStoreSelect } from "../../lib/store";
import poster_1080 from "../../assets/season/village-poster.jpg";
import poster_720 from "../../assets/season/village-poster-720.jpg";
// The snowman and the sleigh: box models rendered to sprite sheets by scripts/season-art/render.mjs (frames side by side).
import ART from "../../assets/season/art/art.json";
import snowman1 from "../../assets/season/art/snowman@1x.png";
import snowman2 from "../../assets/season/art/snowman@2x.png";
import snowman3 from "../../assets/season/art/snowman@3x.png";
import sleigh1 from "../../assets/season/art/sleigh@1x.png";
import sleigh2 from "../../assets/season/art/sleigh@2x.png";
import sleigh3 from "../../assets/season/art/sleigh@3x.png";
import { createShow, draw, step, type Show } from "./fireworks";
import { snowFlakes } from "../../lib/snowfall";

type SeasonCtx = {
  id: SeasonId;
  /** The (possibly previewed) local time, as of the last minute tick. */
  now: Date;
  /** The clock itself, for components that tick faster (the countdown). */
  clock: () => Date;
  /** Settings → Seasonal effects: video and snow. */
  effects: boolean;
  /** Effects on, and animations allowed (Settings and the system's reduced motion). */
  motion: boolean;
  /** Ask for the season again now (the countdown reaching midnight). */
  retick: () => void;
  /** A QA preview (FLINT_SEASON_PREVIEW): what it shows is never remembered as seen. */
  previewing: boolean;
  /** A season's dates are on now (Dec 1 to the end of Jan 1), whether or not the player has its effects on: its settings row shows only then. */
  inCalendar: boolean;
};

const OFF: SeasonCtx = { id: "off", now: new Date(0), clock: () => new Date(), effects: false, motion: false, retick: () => {}, previewing: false, inCalendar: false };
/** Effects off while a season's dates are on: no season look, but its settings row stays so it can be switched back on. */
const OFF_IN_CALENDAR: SeasonCtx = { ...OFF, inCalendar: true };
const SeasonContext = createContext<SeasonCtx>(OFF);
export const useSeason = () => useContext(SeasonContext);

export function SeasonProvider({ children }: { children: ReactNode }) {
  const { settings, motionOk } = useSettings();
  const [config, setConfig] = useState<SeasonConfig>(DEFAULT_SEASON_CONFIG);
  const [preview, setPreview] = useState<Preview | null>(null);
  const clockRef = useRef<() => Date>(seasonClock(null));
  const [now, setNow] = useState(() => new Date());

  // The last good dates at once; Flint's public copy only near or inside a season (off costs no network).
  useEffect(() => {
    let live = true;
    void api
      .seasonGet()
      .then((answer) => {
        if (!live) return;
        const cfg = parseConfig(answer.config) ?? DEFAULT_SEASON_CONFIG;
        const p = parsePreview(answer.preview);
        clockRef.current = seasonClock(p);
        setConfig(cfg);
        setPreview(p);
        setNow(clockRef.current());
        if (p?.id === "off" || !seasonNear(clockRef.current(), p ? { ...cfg, enabled: true } : cfg)) return;
        void api
          .seasonRefresh()
          .then((fresh) => {
            const c = parseConfig(fresh.config);
            if (live && c) setConfig(c);
          })
          .catch(() => {});
      })
      .catch(() => {});
    return () => {
      live = false;
    };
  }, []);

  // Evaluated again at every minute (a session can cross midnight, or the end of January 1).
  useEffect(() => {
    let timer = 0;
    const tick = () => {
      const n = clockRef.current();
      setNow(n);
      timer = window.setTimeout(tick, msToNextMinute(n));
    };
    timer = window.setTimeout(tick, msToNextMinute(clockRef.current()));
    return () => window.clearTimeout(timer);
  }, [preview]);

  // Settings → Seasonal effects off is Flint's normal look: no season at all (no backdrop or chip). The logo never changes with a season.
  const seasonOn = settings.seasonalEffects !== false;
  const calendarId = effectiveSeason(now, config, preview);
  const id = seasonOn ? calendarId : "off";
  const inCalendar = calendarId !== "off";
  const xmasDay = id === "christmas" && isChristmasDay(now);

  useLayoutEffect(() => {
    const root = document.documentElement;
    if (id === "off") {
      delete root.dataset.season;
      delete root.dataset.seasonDay;
      return;
    }
    root.dataset.season = id;
    if (xmasDay) root.dataset.seasonDay = "christmas";
    else delete root.dataset.seasonDay;
  }, [id, xmasDay]);

  const retick = useCallback(() => setNow(clockRef.current()), []);
  const clock = useCallback(() => clockRef.current(), []);
  const effects = seasonOn;
  const value = useMemo<SeasonCtx>(
    () =>
      id === "off"
        ? inCalendar
          ? OFF_IN_CALENDAR
          : OFF
        : { id, now, clock, effects, motion: effects && motionOk, retick, previewing: preview !== null, inCalendar: true },
    [id, inCalendar, now, clock, effects, motionOk, retick, preview],
  );
  return <SeasonContext.Provider value={value}>{children}</SeasonContext.Provider>;
}

// ---------- Home: the Village video ----------

const VILLAGE: LoopSource = {
  files: {
    "1080": { mp4: "village-loop.mp4", webm: "village-loop.webm" },
    "720": { mp4: "village-loop-720.mp4", webm: "village-loop-720.webm" },
  },
  posters: { "1080": poster_1080, "720": poster_720 },
};

/** The lag offer (turn the winter event off) shows at most once a session. */
let lagOffered = false;

/**
 * The Village loop behind Home while a season runs (features/home/LoopWallpaper: the poster first, the video over it once
 * it plays, paused while out of sight or in game, stepping down 1080p, 720p, then the still with a slow drift), with snow.
 */
export function SeasonBackdrop({ active }: { active: boolean }) {
  const { effects, motion } = useSeason();
  const { update } = useSettings();
  const toast = useToast();
  const t = useT();
  const gameRunning = useGameRunning();
  const visible = usePageVisible();
  const snowRunning = useSettled(motion && active && visible && !gameRunning);
  // Still lagging at 720p: the still takes over, and once a session Flint offers to switch the winter event off.
  const onStill = useCallback(
    (why: "lag" | "fail") => {
      if (why !== "lag" || lagOffered) return;
      lagOffered = true;
      toast({
        tone: "neutral",
        title: t("season.lag.title"),
        body: t("season.lag.body"),
        actions: [
          { label: t("season.lag.turnOff"), primary: true, onClick: () => update({ seasonalEffects: false }) },
          { label: t("season.lag.keep"), onClick: () => {} },
        ],
      });
    },
    [toast, t, update],
  );
  return (
    <LoopWallpaper source={VILLAGE} active={active} enabled={effects} motion={motion} className="season-backdrop" shadeClassName="season-shade" onStill={onStill}>
      <SnowZone>{effects && <Snowfall running={snowRunning} />}</SnowZone>
    </LoopWallpaper>
  );
}

// ---------- Snow ----------

/**
 * Where Home's UI sits (its launch lines, side cards, sign-in, the rail, the top bar's controls and the Christmas card): the snow and
 * the extras are kept out of these boxes, so no flake ever sits in a word or reads as a bullet (audit G10). Winter stays in
 * the background scene; the UI itself is never dressed.
 */
const UI_BOXES = ".home-launch > *, .home-side > *, .home-signin, .rail, .topbar > *:not(.topbar-fill), .season-card";
/** The extras draw in Home's snow zone (under the UI, masked like the snow), never over the window. */
const EXTRAS_ROOT = "season-extras-root";

/**
 * The snow's layer behind Home's UI, masked out of every UI box. The mask is worked out again only when a box changes size
 * or the UI's rows change (no per-frame work); the extras (a flurry, the snowman, the sleigh) are drawn in here too.
 */
function SnowZone({ children }: { children?: ReactNode }) {
  const zone = useRef<HTMLDivElement>(null);
  const [mask, setMask] = useState<string | null>(null);
  useLayoutEffect(() => {
    const el = zone.current;
    if (!el) return;
    let frame = 0;
    const sized = new ResizeObserver(() => schedule());
    const rows = new MutationObserver(() => schedule());
    const watched = new Set<Element>();
    const measure = () => {
      frame = 0;
      const at = el.getBoundingClientRect();
      const found = Array.from(document.querySelectorAll(UI_BOXES));
      for (const n of found) {
        if (watched.has(n)) continue;
        watched.add(n);
        sized.observe(n);
      }
      const boxes = found.map((n) => n.getBoundingClientRect()).map((r) => ({ x: r.left - at.left, y: r.top - at.top, w: r.width, h: r.height }));
      setMask(snowMask(at.width, at.height, boxes));
    };
    function schedule() {
      if (!frame) frame = requestAnimationFrame(measure);
    }
    sized.observe(el);
    for (const parent of document.querySelectorAll(".home-launch, .home-side, .home-layout, .topbar, .home")) rows.observe(parent, { childList: true });
    measure();
    return () => {
      cancelAnimationFrame(frame);
      sized.disconnect();
      rows.disconnect();
    };
  }, []);
  const style = mask ? ({ WebkitMaskImage: mask, maskImage: mask, WebkitMaskSize: "100% 100%", maskSize: "100% 100%" } as CSSProperties) : undefined;
  return (
    <div ref={zone} className="season-snow-zone" style={style} aria-hidden>
      {children}
      <div id={EXTRAS_ROOT} className="season-extras-root" />
    </div>
  );
}

/**
 * Home's pixel snow: every flake its own element with its own place across, speed, phase, drift and sway from a seeded random
 * (lib/snowfall), so nothing repeats across the window or tiles (fit review 12-22: the old tiled layers showed the same pairs
 * every ~590 px at 3325 x 904). Each falls by a CSS transform animation the compositor runs: no script per frame, nothing
 * painted again. The flakes are worked out again only when the zone changes size (in 48 px steps). Paused (frozen in place)
 * while out of sight or in game.
 */
export function Snowfall({ running }: { running: boolean }) {
  const host = useRef<HTMLDivElement>(null);
  const [size, setSize] = useState<{ w: number; h: number } | null>(null);
  useLayoutEffect(() => {
    const el = host.current;
    if (!el) return;
    const step = (v: number) => Math.max(48, Math.round(v / 48) * 48);
    const measure = () => {
      const r = el.getBoundingClientRect();
      const next = { w: step(r.width), h: step(r.height) };
      setSize((was) => (was && was.w === next.w && was.h === next.h ? was : next));
    };
    const sized = new ResizeObserver(measure);
    sized.observe(el);
    measure();
    return () => sized.disconnect();
  }, []);
  const flakes = useMemo(() => (size ? snowFlakes(size.w, size.h) : []), [size]);
  return (
    <div
      ref={host}
      className={`season-snow ${running ? "" : "is-paused"}`}
      style={size ? ({ "--fall-h": `${size.h + 16}px` } as CSSProperties) : undefined}
      aria-hidden
    >
      {flakes.map((f, i) => (
        <i
          key={i}
          className="season-flake"
          style={
            {
              left: `${(f.x * 100).toFixed(3)}%`,
              width: f.size,
              height: f.size,
              opacity: f.alpha,
              "--drift": `${f.drift}px`,
              "--sway": `${f.sway}px`,
              animationDuration: `${f.fall}s`,
              animationDelay: `${-f.phase}s`,
            } as CSSProperties
          }
        />
      ))}
    </div>
  );
}

// No season chip in the top bar, not even the New Year countdown or greeting (audit G8, lead 12-20): the top bar is
// the bell, the account and Update only.

// ---------- Christmas Day card ----------

export function ChristmasCard() {
  const t = useT();
  const { now, previewing } = useSeason();
  const name = useStoreSelect((s) => s.activeAccount?.username ?? null);
  const key = `flint.season.christmas.${now.getFullYear()}`;
  const [closed, setClosed] = useState(() => !previewing && localStorage.getItem(key) === "1");
  if (!isChristmasDay(now) || closed) return null;
  return (
    <div className="season-card" role="note">
      <span className="season-card-gift" aria-hidden />
      <div className="season-card-text">
        <strong>{name ? t("season.christmas.title", { name }) : t("season.christmas.titleNoName")}</strong>
        <span>{t("season.christmas.body")}</span>
      </div>
      <button
        type="button"
        className="season-card-close"
        aria-label={t("common.close")}
        onClick={() => {
          if (!previewing) localStorage.setItem(key, "1");
          setClosed(true);
        }}
      >
        ×
      </button>
    </div>
  );
}

// ---------- Small extras ----------

/** Little moments while a season runs: nothing listens or draws until one starts, and each ends on its own. */
export function SeasonExtras() {
  const { id, motion, now, clock, previewing } = useSeason();
  const [flurry, setFlurry] = useState(0);
  const [friend, setFriend] = useState(false);
  const [sleigh, setSleigh] = useState(false);
  const endFlurry = useCallback(() => setFlurry(0), []);

  useEffect(() => {
    if (id === "off") return;
    let clicks: number[] = [];
    const onClick = (e: MouseEvent) => {
      if (!(e.target instanceof Element) || !e.target.closest(".rail-logo")) return;
      const now = performance.now();
      clicks = [...clicks.filter((t) => now - t < 2500), now];
      if (clicks.length >= 5) {
        clicks = [];
        setFlurry((n) => n + 1);
      }
    };
    let typed = "";
    const onKey = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      if (e.ctrlKey || e.metaKey || e.altKey || target?.closest("input, textarea, [contenteditable='true']")) return;
      if (e.key.length !== 1) return;
      typed = (typed + e.key.toLowerCase()).slice(-7);
      if (typed === "snowman" && matchMedia("(prefers-reduced-motion: no-preference)").matches) setFriend(true);
    };
    document.addEventListener("click", onClick, true);
    window.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("click", onClick, true);
      window.removeEventListener("keydown", onKey);
    };
  }, [id]);

  // Rarely, once in a while after Flint opens.
  useEffect(() => {
    if (id === "off" || !motion || Math.random() > 1 / 30) return;
    const t = window.setTimeout(() => setSleigh(true), 20_000 + Math.random() * 100_000);
    return () => window.clearTimeout(t);
  }, [id, motion]);

  // New Year: fireworks at local midnight, or (Flint closed then) on the first look on January 1, once a year.
  const phase = id === "newyear" ? newYearPhase(now) : null;
  const [fireworks, setFireworks] = useState(false);
  const endFireworks = useCallback(() => setFireworks(false), []);
  useEffect(() => {
    if (phase !== "eve" || !motion) return;
    const ms = newYearMidnight(clock()).getTime() - clock().getTime();
    const t = window.setTimeout(() => {
      if (fireworksShown) return;
      fireworksShown = true;
      if (!previewing) localStorage.setItem(`flint.season.newyear.${celebratedYear(clock())}`, "1");
      setFireworks(true);
    }, Math.max(0, ms));
    return () => window.clearTimeout(t);
  }, [phase, motion, clock, previewing]);
  useEffect(() => {
    if (phase !== "day" || !motion || fireworksShown) return;
    const key = `flint.season.newyear.${celebratedYear(clock())}`;
    if (!previewing && localStorage.getItem(key)) return;
    fireworksShown = true;
    if (!previewing) localStorage.setItem(key, "1");
    setFireworks(true);
  }, [phase, motion, clock, previewing]);

  // A moment waits for Home's snow zone (under the UI): it plays once Home is open, never over another page.
  const pending = flurry > 0 || friend || sleigh || fireworks;
  const [root, setRoot] = useState<HTMLElement | null>(null);
  useEffect(() => {
    if (!pending) return;
    const find = () => setRoot(document.getElementById(EXTRAS_ROOT));
    find();
    const t = window.setInterval(find, 1000);
    return () => window.clearInterval(t);
  }, [pending]);

  if (id === "off" || !pending || !root || !root.isConnected) return null;
  return createPortal(
    <>
      {flurry > 0 && motion && <Flurry key={flurry} onDone={endFlurry} />}
      {friend && <Snowman onDone={() => setFriend(false)} />}
      {sleigh && <Sleigh onDone={() => setSleigh(false)} />}
      {fireworks && motion && <Fireworks onDone={endFireworks} />}
    </>,
    root,
  );
}

/** The fireworks play once a session at most (midnight and the January 1 look are the same celebration). */
let fireworksShown = false;

type Sheet = { w: number; h: number; frames: number };
/**
 * A sprite sheet as CSS, sized by its @1x frame: the sheet drawn for the screen's density (the launcher's zoom included),
 * 1x, 2x or 3x, so a pixel is never stretched up from a smaller sheet.
 */
const sheetStyle = (art: Sheet, urls: [string, string, string]): CSSProperties => {
  const density = Math.min(3, Math.max(1, Math.ceil((window.devicePixelRatio || 1) - 0.01)));
  return { "--art-w": `${art.w}px`, "--art-h": `${art.h}px`, "--art-frames": art.frames, "--art": `url("${urls[density - 1]}")` } as CSSProperties;
};

/**
 * Steps a sheet's frames on its own timer: `at(i)` gives the frame shown at step i (or null to stop), every `ms`. Only the
 * frame changes touch the page (about ten small repaints a second); the movement across the window is a CSS transform the
 * compositor runs by itself.
 */
function useFrames(el: RefObject<HTMLElement | null>, w: number, ms: number, at: (i: number) => number | null) {
  useEffect(() => {
    const node = el.current;
    if (!node) return;
    let i = 0;
    let shown = -1;
    let timer = 0;
    const tick = () => {
      const f = at(i++);
      if (f === null) return;
      if (f !== shown) {
        shown = f;
        node.style.backgroundPosition = `${-f * w}px 0`;
      }
      timer = window.setTimeout(tick, ms);
    };
    tick();
    return () => window.clearTimeout(timer);
  }, [el, w, ms, at]);
}

/** The snowman's head: still as he appears, turning to look out over Home, a hold, and back (steps of 105 ms). */
const SNOWMAN_LOOK = (i: number) => {
  const last = ART.snowman.frames - 1;
  if (i < 12) return 0; // appearing, then a moment still (1.3 s)
  if (i <= 12 + last) return i - 12; // turning (0.84 s)
  if (i < 35) return last; // looking (1.6 s)
  if (i <= 35 + last) return last - (i - 35); // turning back
  return i < 68 ? 0 : null;
};
/** The team's gallop: the eight frames round and round (90 ms each), for as long as the crossing lasts. */
const GALLOP = (i: number) => i % ART.sleigh.frames;

/** The snowman appears in the snow right of the player, turns his head to look out, then fades away (about 7 s). */
function Snowman({ onDone }: { onDone: () => void }) {
  const style = useMemo(() => sheetStyle(ART.snowman, [snowman1, snowman2, snowman3]), []);
  const art = useRef<HTMLSpanElement>(null);
  useFrames(art, ART.snowman.w, 105, SNOWMAN_LOOK);
  return (
    <span className="season-friend" style={style} aria-hidden onAnimationEnd={(e) => e.animationName === "season-peek" && onDone()}>
      <span ref={art} className="season-friend-art" />
    </span>
  );
}

/** The sleigh and its team crossing high over Home at a gallop (about 16 s). */
function Sleigh({ onDone }: { onDone: () => void }) {
  const style = useMemo(() => sheetStyle(ART.sleigh, [sleigh1, sleigh2, sleigh3]), []);
  const art = useRef<HTMLSpanElement>(null);
  useFrames(art, ART.sleigh.w, 90, GALLOP);
  return (
    <span className="season-sleigh" style={style} aria-hidden onAnimationEnd={(e) => e.animationName === "season-sleigh" && onDone()}>
      <span ref={art} className="season-sleigh-art" />
    </span>
  );
}

/**
 * The New Year show (features/season/fireworks.ts): drawn on a canvas at the screen's own pixel density, a frame only while
 * it plays; paused while Flint is hidden or not focused (it picks up where it was), gone when the last star burns out.
 */
function Fireworks({ onDone }: { onDone: () => void }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  useEffect(() => {
    const c = canvas.current;
    const ctx = c?.getContext("2d");
    if (!c || !ctx) return;
    let dpr = 1;
    let show: Show | null = null;
    // A light theme shows the scene by day in a pale haze: the stars are seen through it (tinted toward its colour).
    const bg = getComputedStyle(document.documentElement).getPropertyValue("--bg-rgb").split(",").map(Number);
    const lightSky = bg.length === 3 && bg.every(Number.isFinite) && 0.2126 * bg[0] + 0.7152 * bg[1] + 0.0722 * bg[2] > 140;
    const haze = lightSky ? ([bg[0], bg[1], bg[2]] as const) : null;
    const size = () => {
      dpr = window.devicePixelRatio || 1;
      c.width = Math.max(1, Math.round(c.clientWidth * dpr));
      c.height = Math.max(1, Math.round(c.clientHeight * dpr));
      if (show) {
        show.w = c.clientWidth;
        show.h = c.clientHeight;
      }
    };
    size();
    show = createShow(c.clientWidth, c.clientHeight);
    const sized = new ResizeObserver(size);
    sized.observe(c);
    let frame = 0;
    let last = 0;
    let finished = false;
    const playing = () => !document.hidden && document.hasFocus();
    const loop = (t: number) => {
      frame = 0;
      if (!show || finished) return;
      if (!playing()) return; // resumed by the listeners below
      const dt = last ? Math.min(0.05, (t - last) / 1000) : 1 / 60;
      last = t;
      const alive = step(show, dt);
      draw(ctx, show, dpr, haze);
      if (!alive) {
        finished = true;
        ctx.clearRect(0, 0, c.width, c.height);
        onDone();
        return;
      }
      frame = requestAnimationFrame(loop);
    };
    const resume = () => {
      if (!finished && !frame && playing()) {
        last = 0;
        frame = requestAnimationFrame(loop);
      }
    };
    document.addEventListener("visibilitychange", resume);
    window.addEventListener("focus", resume);
    resume();
    return () => {
      finished = true;
      cancelAnimationFrame(frame);
      sized.disconnect();
      document.removeEventListener("visibilitychange", resume);
      window.removeEventListener("focus", resume);
    };
  }, [onDone]);
  return <canvas ref={canvas} className="season-fireworks" aria-hidden />;
}

/** A short, heavy flurry over the whole window (about 5 s). */
function Flurry({ onDone }: { onDone: () => void }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  useEffect(() => {
    const c = canvas.current;
    const ctx = c?.getContext("2d");
    if (!c || !ctx) return;
    c.width = Math.ceil(c.clientWidth / 2);
    c.height = Math.ceil(c.clientHeight / 2);
    const flakes = Array.from({ length: 260 }, () => ({ x: Math.random() * c.width * 1.3, y: -Math.random() * c.height, s: 1 + Math.floor(Math.random() * 2), v: 40 + Math.random() * 50 }));
    let frame = 0;
    let last = performance.now();
    const started = last;
    const loop = (now: number) => {
      const dt = Math.min(0.05, (now - last) / 1000);
      last = now;
      const age = (now - started) / 1000;
      ctx.clearRect(0, 0, c.width, c.height);
      ctx.fillStyle = "#ffffff";
      ctx.globalAlpha = age > 4 ? Math.max(0, 5 - age) : 0.9;
      for (const f of flakes) {
        f.y += f.v * dt;
        f.x -= f.v * 0.35 * dt;
        ctx.fillRect(Math.round(f.x), Math.round(f.y), f.s, f.s);
      }
      if (age < 5) frame = requestAnimationFrame(loop);
      else onDone();
    };
    frame = requestAnimationFrame(loop);
    return () => cancelAnimationFrame(frame);
  }, [onDone]);
  return <canvas ref={canvas} className="season-flurry" aria-hidden />;
}
