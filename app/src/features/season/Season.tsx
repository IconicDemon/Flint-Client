// Flint's seasonal look in the launcher (lib/season.ts decides when). While a season runs: the Village video behind Home
// (the only Home background then), light pixel snow, frost accents, Christmas lights and card on Dec 24-26, the New Year
// countdown and celebration. While it is off, nothing here renders, styles, listens or fetches: the old look exactly.
import { createContext, useCallback, useContext, useEffect, useLayoutEffect, useMemo, useRef, useState, type CSSProperties, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { api } from "../../lib/api";
import { LoopWallpaper, useGameRunning, usePageVisible, useSettled, type LoopSource } from "../home/LoopWallpaper";
import { useT } from "../../lib/i18n";
import { useToast } from "../../ui/overlays";
import {
  DEFAULT_SEASON_CONFIG,
  celebratedYear,
  countdownText,
  effectiveSeason,
  isChristmasDay,
  msToNextMinute,
  newYearMidnight,
  newYearPhase,
  parseConfig,
  parsePreview,
  seasonClock,
  seasonNear,
  type Preview,
  type SeasonConfig,
  type SeasonId,
} from "../../lib/season";
import { useSettings } from "../../lib/settings";
import { useStoreSelect } from "../../lib/store";
import poster_1080 from "../../assets/season/village-poster.jpg";
import poster_720 from "../../assets/season/village-poster-720.jpg";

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
};

const OFF: SeasonCtx = { id: "off", now: new Date(0), clock: () => new Date(), effects: false, motion: false, retick: () => {}, previewing: false };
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

  // Evaluated again at every minute (a session can cross midnight, or Jan 15 10:00).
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

  // Settings → Seasonal effects off is Flint's normal look: no season at all (no backdrop, chip, logo cap or trims).
  const seasonOn = settings.seasonalEffects !== false;
  const id = seasonOn ? effectiveSeason(now, config, preview) : "off";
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
    () => (id === "off" ? OFF : { id, now, clock, effects, motion: effects && motionOk, retick, previewing: preview !== null }),
    [id, now, clock, effects, motionOk, retick, preview],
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
      {effects && <Snowfall running={snowRunning} />}
    </LoopWallpaper>
  );
}

// ---------- Snow ----------

/**
 * Three depths of pixel snow, each a transparent tile drawn once (on first use) and repeated over a layer that the
 * compositor slides down and sideways with a CSS transform: no script runs per frame and nothing is painted again, so
 * it costs the page's thread nothing at any window size. Paused (frozen in place) while out of sight or in game.
 */
const SNOW_DEPTHS = [
  // Light on purpose (owner, 12-06): about a quarter of the first cut's flakes.
  { tile: 256, flakes: 5, size: 1, alpha: 0.38, fall: 34, drift: 150 },
  { tile: 320, flakes: 4, size: 1, alpha: 0.62, fall: 21, drift: 96 },
  { tile: 384, flakes: 3, size: 2, alpha: 0.85, fall: 13, drift: 60 },
] as const;

let snowTiles: Promise<string[]> | null = null;

/** The tiles, drawn at half size (each pixel shown as 2x2, crisp) and kept as object URLs for the whole session. */
function drawSnowTiles(): Promise<string[]> {
  snowTiles ??= Promise.all(
    SNOW_DEPTHS.map(
      (d) =>
        new Promise<string>((resolve) => {
          const c = document.createElement("canvas");
          c.width = c.height = d.tile / 2;
          const ctx = c.getContext("2d");
          if (!ctx) return resolve("");
          ctx.fillStyle = `rgba(255,255,255,${d.alpha})`;
          for (let i = 0; i < d.flakes; i++) {
            ctx.fillRect(Math.floor(Math.random() * (c.width - d.size)), Math.floor(Math.random() * (c.height - d.size)), d.size, d.size);
          }
          c.toBlob((blob) => resolve(blob ? URL.createObjectURL(blob) : ""), "image/png");
        }),
    ),
  );
  return snowTiles;
}

export function Snowfall({ running }: { running: boolean }) {
  const [tiles, setTiles] = useState<string[] | null>(null);
  useEffect(() => {
    let live = true;
    void drawSnowTiles().then((t) => live && setTiles(t));
    return () => {
      live = false;
    };
  }, []);
  if (!tiles) return null;
  return (
    <div className={`season-snow ${running ? "" : "is-paused"}`} aria-hidden>
      {SNOW_DEPTHS.map((d, i) =>
        tiles[i] ? (
          <div key={i} className="season-snow-drift" style={{ "--tile": `${d.tile}px`, animationDuration: `${d.drift}s` } as CSSProperties}>
            <div className="season-snow-layer" style={{ backgroundImage: `url(${tiles[i]})`, animationDuration: `${d.fall}s` }} />
          </div>
        ) : null,
      )}
    </div>
  );
}

// ---------- Top bar: badge, countdown, lights ----------

function Snowflake({ size = 14 }: { size?: number }) {
  // A 7x7 pixel flake, crisp at any size.
  return (
    <svg width={size} height={size} viewBox="0 0 7 7" shapeRendering="crispEdges" aria-hidden className="season-flake">
      <path fill="currentColor" d="M3 0h1v1H3zM1 1h1v1H1zM3 1h1v1H3zM5 1h1v1H5zM2 2h3v1H2zM0 3h3v1H0zM4 3h3v1H4zM2 4h3v1H2zM1 5h1v1H1zM3 5h1v1H3zM5 5h1v1H5zM3 6h1v1H3z" />
    </svg>
  );
}

/** The season chip at the left of the top bar: Winter, Christmas, the New Year countdown or greeting. */
export function SeasonChip() {
  const t = useT();
  const { id, now, clock, retick, previewing } = useSeason();
  const phase = id === "newyear" ? newYearPhase(now) : null;
  const [left, setLeft] = useState(() => (phase === "eve" ? newYearMidnight(clock()).getTime() - clock().getTime() : 0));
  const [celebrate, setCelebrate] = useState(false);
  const endCelebration = useCallback(() => setCelebrate(false), []);
  const year = celebratedYear(now);

  // Dec 31: counts to local midnight every second, then celebrates.
  useEffect(() => {
    if (phase !== "eve") return;
    // Already past midnight (this minute's tick not in yet): celebrate now, never count to the year after.
    if (newYearPhase(clock()) !== "eve") {
      setCelebrate(true);
      retick();
      return;
    }
    const target = newYearMidnight(clock()).getTime();
    let timer = 0;
    const tick = () => {
      const ms = target - clock().getTime();
      setLeft(ms);
      if (ms <= 0) {
        setCelebrate(true);
        retick();
        return;
      }
      timer = window.setTimeout(tick, Math.min(1000, ms % 1000 || 1000));
    };
    tick();
    return () => window.clearTimeout(timer);
  }, [phase, clock, retick]);

  // Jan 1: the celebration once a year on the first look, even if Flint was closed at midnight.
  useEffect(() => {
    if (phase !== "day") return;
    const key = `flint.season.newyear.${year}`;
    if (previewing) {
      setCelebrate(true);
      return;
    }
    if (localStorage.getItem(key)) return;
    localStorage.setItem(key, "1");
    setCelebrate(true);
  }, [phase, year, previewing]);

  if (id === "off") return null;
  const label =
    phase === "eve" ? t("season.newyear.countdown", { time: countdownText(left), year }) : phase === "day" ? t("season.newyear.happy", { year }) : id === "christmas" ? t("season.badge.christmas") : t("season.badge.winter");
  return (
    <>
      <span className={`season-chip is-${phase ?? id}`} role="status">
        <Snowflake />
        <span className="season-chip-text">{label}</span>
      </span>
      {celebrate && <Celebration year={year} onDone={endCelebration} />}
    </>
  );
}

/** Dec 24-26: warm string lights along the top bar. */
export function StringLights() {
  const { id } = useSeason();
  if (id !== "christmas") return null;
  return (
    <div className="season-lights" aria-hidden>
      {Array.from({ length: 64 }, (_, i) => (
        <span key={i} className={`season-bulb is-${i % 5}`} />
      ))}
    </div>
  );
}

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

// ---------- New Year celebration ----------

type Spark = { x: number; y: number; vx: number; vy: number; life: number; color: string };
const SPARK_COLOURS = ["#ffffff", "#f0a24a", "#cd8b3e", "#ffd27a", "#ffe9c4"];

/** A short silent pixel-firework show (about 6 s), then the greeting fades. Reduced motion: the greeting only. */
function Celebration({ year, onDone }: { year: number; onDone: () => void }) {
  const t = useT();
  const { motion } = useSeason();
  const canvas = useRef<HTMLCanvasElement>(null);

  useEffect(() => {
    const done = window.setTimeout(onDone, motion ? 9000 : 5000);
    return () => window.clearTimeout(done);
  }, [motion, onDone]);

  useEffect(() => {
    const c = canvas.current;
    if (!c || !motion) return;
    c.width = Math.ceil(c.clientWidth / 2);
    c.height = Math.ceil(c.clientHeight / 2);
    const ctx = c.getContext("2d");
    if (!ctx) return;
    const sparks: Spark[] = [];
    let bursts = 0;
    let next = 0;
    let frame = 0;
    let last = performance.now();
    const burst = () => {
      const x = c.width * (0.2 + Math.random() * 0.6);
      const y = c.height * (0.12 + Math.random() * 0.3);
      const colour = SPARK_COLOURS[bursts % SPARK_COLOURS.length];
      for (let i = 0; i < 64; i++) {
        const a = (i / 64) * Math.PI * 2 + Math.random() * 0.08;
        const v = 34 + Math.random() * 30;
        sparks.push({ x, y, vx: Math.cos(a) * v, vy: Math.sin(a) * v, life: 1.6 + Math.random() * 0.7, color: i % 4 === 0 ? "#ffffff" : colour });
      }
      bursts++;
    };
    const loop = (now: number) => {
      frame = requestAnimationFrame(loop);
      const dt = Math.min(0.05, (now - last) / 1000);
      if (dt < 0.03) return;
      last = now;
      next -= dt;
      if (bursts < 11 && next <= 0) {
        burst();
        next = 0.45 + Math.random() * 0.35;
      }
      ctx.clearRect(0, 0, c.width, c.height);
      for (let i = sparks.length - 1; i >= 0; i--) {
        const s = sparks[i];
        s.life -= dt;
        if (s.life <= 0) {
          sparks.splice(i, 1);
          continue;
        }
        s.vy += 18 * dt;
        s.vx *= 0.985;
        s.x += s.vx * dt;
        s.y += s.vy * dt;
        ctx.globalAlpha = Math.min(1, s.life);
        ctx.fillStyle = s.color;
        ctx.fillRect(Math.round(s.x), Math.round(s.y), 2, 2);
      }
      if (bursts >= 11 && !sparks.length) cancelAnimationFrame(frame);
    };
    frame = requestAnimationFrame(loop);
    return () => cancelAnimationFrame(frame);
  }, [motion]);

  // On the page itself: the top bar's blur would otherwise hold a fixed overlay inside it.
  return createPortal(
    <div className="season-celebration" aria-live="polite">
      {motion && <canvas ref={canvas} className="season-fireworks" aria-hidden />}
      <div className="season-celebration-text">{t("season.newyear.happy", { year })}</div>
    </div>,
    document.body,
  );
}

// ---------- Small extras ----------

/** Little moments while a season runs: nothing listens or draws until one starts, and each ends on its own. */
export function SeasonExtras() {
  const { id, motion } = useSeason();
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

  if (id === "off") return null;
  return createPortal(
    <>
      {flurry > 0 && motion && <Flurry key={flurry} onDone={endFlurry} />}
      {friend && <span className="season-friend" aria-hidden onAnimationEnd={() => setFriend(false)} />}
      {sleigh && <span className="season-sleigh" aria-hidden onAnimationEnd={() => setSleigh(false)} />}
    </>,
    document.body,
  );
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
