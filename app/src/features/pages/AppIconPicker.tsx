import { useEffect, useLayoutEffect, useMemo, useRef, useState, type RefObject } from "react";
import { api, subscribe } from "../../lib/api";
import { useT } from "../../lib/i18n";
import { useSettings } from "../../lib/settings";
import { useStore } from "../../lib/store";
import { THEME_SOURCES } from "../../lib/themePalette";
import {
  APP_ICON_COLOURS,
  APP_ICON_STYLE_NAMES,
  APP_ICON_STYLE_NOTES,
  APP_ICON_STYLES,
  appIconFaces,
  appIconMaster,
  cardFaces,
  drawAppIconPng,
  MATCH_THEME,
  cssLength,
  taskbarIconAt,
  splitAppIcon,
  TASKBAR,
  type AppIconColour,
  type AppIconId,
  type AppIconStyle,
  type Faces,
} from "../../ui/appIcons";
import { cardFor, cardSurface, watchCardSurface, type CardColour } from "../../ui/cardSurface";
import { Tabs } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { useToast } from "../../ui/overlays";

/**
 * One icon drawn as src-tauri/src/appicon.rs draws the real one: a hand-drawn master where it has one (Pixel's marks at every
 * size; Classic, Flat and Glass at exactly 16, 20 and 24 screen pixels), else the brand's three faces (ui/Logo.tsx) at 92 % of
 * the height. Masters are placed on whole screen pixels at any display scale, so they stay sharp. Glass is drawn as a bitmap of
 * the screen pixels it covers (its see-through faces and its edge on whole pixels), for a light or dark surface. No tile.
 */
export function AppIconArt({ style, faces, size, onLight = false }: { style: AppIconStyle; faces: Faces; size: number; onLight?: boolean }) {
  const [dark, light, core] = faces;
  const scale = typeof window === "undefined" ? 1 : window.devicePixelRatio || 1;
  const box = Math.round(size * scale);
  const master = appIconMaster(style, box);
  const key = faces.join();
  // Keyed on the faces' values, not the array (a new one each render), so the cards aren't redrawn on every change.
  const glass = useMemo(() => (style === "glass" ? drawAppIconPng(style, faces, box, onLight) : null), [style, key, box, onLight]);
  if (glass) return <img src={glass} width={box / scale} height={box / scale} alt="" aria-hidden className="app-icon-bitmap" />;
  if (master) {
    const { grid, cell } = master;
    const ox = Math.floor((box - grid[0].length * cell) / 2);
    const oy = Math.floor((box - grid.length * cell) / 2);
    const fill = { d: dark, l: light, c: core } as const;
    const runs: { x: number; y: number; w: number; colour: string }[] = [];
    grid.forEach((line, row) => {
      for (let col = 0; col < line.length; ) {
        const kind = line[col] as "." | keyof typeof fill;
        let end = col + 1;
        while (end < line.length && line[end] === kind) end++;
        if (kind !== ".") runs.push({ x: ox + col * cell, y: oy + row * cell, w: (end - col) * cell, colour: fill[kind] });
        col = end;
      }
    });
    return (
      <svg width={box / scale} height={box / scale} viewBox={`0 0 ${box} ${box}`} shapeRendering="crispEdges" aria-hidden>
        {runs.map((r) => (
          <rect key={`${r.x}-${r.y}`} x={r.x} y={r.y} width={r.w} height={cell} fill={r.colour} />
        ))}
      </svg>
    );
  }
  const h = 236;
  const w = h * (212 / 370);
  return (
    <svg width={size} height={size} viewBox="0 0 256 256" aria-hidden>
      <svg x={(256 - w) / 2} y={(256 - h) / 2} width={w} height={h} viewBox="150 50 212 370">
        <polygon points="256,60 351,228 256,312 161,228" fill={dark} />
        <polygon points="256,60 351,228 256,186" fill={light} />
        <polygon points="239,172 318,284 239,410 194,284" fill={core} />
      </svg>
    </svg>
  );
}

/** The device pixels one CSS pixel takes now (display scaling times the launcher's zoom), following changes: a resize, or
 * the window moving to a screen with other scaling (which needn't resize it). */
function useDevicePixelRatio() {
  const [ratio, setRatio] = useState(() => window.devicePixelRatio || 1);
  useEffect(() => {
    const check = () => setRatio(window.devicePixelRatio || 1);
    const scaling = window.matchMedia(`(resolution: ${ratio}dppx)`);
    window.addEventListener("resize", check);
    scaling.addEventListener("change", check);
    return () => {
      window.removeEventListener("resize", check);
      scaling.removeEventListener("change", check);
    };
  }, [ratio]);
  return ratio;
}

type TaskbarLook = { light: boolean; bar: string; size: number; png: string };

/** The icon in use as the taskbar gets it (appicon.rs `app_icon_look`): the taskbar's mode and colour, its icon size and the
 * bitmap. Asked again when the choice or the launcher's theme changes, and when Windows switches light and dark or the
 * scaling changes. */
function useTaskbarLook(id: AppIconId, theme: string) {
  const [look, setLook] = useState<TaskbarLook | null>(null);
  useEffect(() => {
    let live = true;
    const ask = () => api.appIconLook(id, theme).then((value) => live && setLook(value), () => {});
    void ask();
    const stop = subscribe("app-icon-taskbar", () => void ask());
    return () => {
      live = false;
      stop();
    };
  }, [id, theme]);
  return look;
}

/** The slice of taskbar: one canvas whose pixels are exactly the device pixels its box covers (devicePixelContentBoxSize),
 * so the browser shows it unscaled, painted the taskbar's colour with the bitmap drawn at its own size on whole pixels. */
function TaskbarSlice({ look, ratio }: { look: TaskbarLook; ratio: number }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const picture = useRef<HTMLImageElement | null>(null);
  const { size, png } = look;
  const fill = look.bar || (look.light ? TASKBAR.light : TASKBAR.dark);
  useEffect(() => {
    const el = canvas.current;
    if (!el) return;
    let live = true;
    const draw = () => {
      const g = el.getContext("2d");
      if (!g) return;
      g.imageSmoothingEnabled = false;
      g.fillStyle = fill;
      g.fillRect(0, 0, el.width, el.height);
      const image = picture.current;
      if (!image?.complete || !image.naturalWidth) return;
      const { x, y } = taskbarIconAt(el.width, el.height, image.naturalWidth);
      g.drawImage(image, x, y);
    };
    const image = new Image();
    image.onload = () => live && draw();
    image.src = png;
    picture.current = image;
    const fit = (width: number, height: number) => {
      if (el.width !== width || el.height !== height) {
        el.width = width;
        el.height = height;
      }
      draw();
    };
    const watch = new ResizeObserver(([entry]) => {
      const box = entry.devicePixelContentBoxSize?.[0];
      if (box) fit(box.inlineSize, box.blockSize);
      else fit(Math.round(entry.contentRect.width * window.devicePixelRatio), Math.round(entry.contentRect.height * window.devicePixelRatio));
    });
    try {
      watch.observe(el, { box: "device-pixel-content-box" });
    } catch {
      watch.observe(el);
    }
    return () => {
      live = false;
      watch.disconnect();
    };
  }, [fill, png]);
  return (
    <span className="app-icon-taskbar-bar">
      <canvas ref={canvas} aria-hidden style={{ width: cssLength(size * 3, ratio), height: cssLength(size * 2, ratio) }} />
    </span>
  );
}

/** The cards' own colour (the theme's surface, read from the page: theme colours are OKLCH), with the theme it was read under,
 * so each face can be checked against it (ui/cardSurface.ts). */
function useCardColour(grid: RefObject<HTMLElement | null>) {
  const [value, setValue] = useState<CardColour | null>(null);
  useLayoutEffect(() => watchCardSurface(document.documentElement, () => cardSurface(grid.current ?? document.body), setValue), [grid]);
  return value;
}

/**
 * Settings → Appearance → App icon: a tab per style (Classic, Flat, Pixel, Glass), and under it the style in every colour (Theme,
 * the launcher theme's, first). Picking one changes the window and taskbar icon at once (and on Windows, Flint's desktop,
 * Start menu and pinned shortcuts: src-tauri/src/appicon.rs); the choice is the `appIcon` setting. Only the icon in use is
 * marked. Every card draws the bare mark in its look for the launcher's own surface, the same design on every theme, each face
 * at least 3:1 against the card. On
 * Windows, "On your taskbar" is a slice of the taskbar itself: its colour and height, and the icon in use only, the very
 * bitmap the app gives the taskbar, one image pixel to one screen pixel.
 */
export function AppIconPicker() {
  const t = useT();
  const toast = useToast();
  const store = useStore();
  const windows = store.info.platform === "windows";
  const { settings, update } = useSettings();
  const applied = splitAppIcon(settings.appIcon);
  const [open, setOpen] = useState<AppIconStyle>(applied.style);
  const [busy, setBusy] = useState<AppIconId | null>(null);
  const look = useTaskbarLook(settings.appIcon, settings.theme);
  const ratio = useDevicePixelRatio();
  const launcherLight = THEME_SOURCES.find((theme) => theme.id === settings.theme)?.scheme === "light";
  const choices: { id: AppIconId; colour: AppIconColour; name: string }[] = [
    { id: `${open}-${MATCH_THEME}`, colour: MATCH_THEME, name: t("settings.appearance.theme.title") },
    ...APP_ICON_COLOURS.map((c) => ({ id: `${open}-${c.id}` as AppIconId, colour: c.id, name: t(c.name) })),
  ];
  const grid = useRef<HTMLDivElement | null>(null);
  // Only a colour read under the theme shown: in the render where the theme changes the old card would mark the new faces.
  const card = cardFor(useCardColour(grid), settings.theme);
  // The icon still in use, beside a failure (it is what the taskbar shows).
  const kept = <AppIconArt style={applied.style} faces={appIconFaces(applied.style, applied.colour, launcherLight, settings.theme)} size={20} onLight={launcherLight} />;
  const pick = async (id: AppIconId) => {
    if (id === settings.appIcon || busy) return;
    setBusy(id);
    try {
      const result = await api.appIconSet(id, settings.theme);
      update({ appIcon: id });
      // The window has the new icon; Windows kept the old one on Flint's shortcuts.
      if (result.shortcutsFailed) {
        toast({ tone: "danger", icon: kept, title: t("settings.appearance.appIcon.shortcutsFailed"), body: t("settings.appearance.appIcon.shortcutsFailedBody") });
      }
    } catch {
      toast({ tone: "danger", icon: kept, title: t("settings.appearance.appIcon.failed"), body: t("settings.appearance.appIcon.failedBody") });
    } finally {
      setBusy(null);
    }
  };
  return (
    <div className="app-icon-picker">
      <div className="app-icon-head">
        <Tabs
          value={open}
          onChange={setOpen}
          label={t("settings.appearance.appIcon.title")}
          tabs={APP_ICON_STYLES.map((style) => ({ value: style, label: t(APP_ICON_STYLE_NAMES[style]) }))}
        />
        <span className="app-icon-note" aria-live="polite">
          {busy ? t("settings.appearance.appIcon.applying") : t(APP_ICON_STYLE_NOTES[open])}
        </span>
        {windows && look && (
          <span className="app-icon-taskbar">
            <span className="app-icon-taskbar-label">{t("settings.appearance.appIcon.onTaskbar")}</span>
            {/* The taskbar is twice its icon's size tall (48 px at 100 %); the slice is one and a half times that wide. */}
            <TaskbarSlice look={look} ratio={ratio} />
          </span>
        )}
      </div>
      <div ref={grid} data-card={card ?? undefined} className="pick-grid app-icon-colours" role="radiogroup" aria-label={t(APP_ICON_STYLE_NAMES[open])} aria-busy={busy !== null}>
        {choices.map(({ id, colour, name }) => {
          const active = settings.appIcon === id;
          const working = busy === id;
          return (
            <button
              key={id}
              type="button"
              role="radio"
              aria-checked={active}
              aria-busy={working}
              className={`pick-card app-icon-colour ${active ? "is-active" : ""} ${working ? "is-busy" : ""}`}
              onClick={() => void pick(id)}
            >
              <AppIconArt
                style={open}
                faces={card && open !== "glass" ? cardFaces(appIconFaces(open, colour, launcherLight, settings.theme), card, launcherLight) : appIconFaces(open, colour, launcherLight, settings.theme)}
                size={48}
                onLight={launcherLight}
              />
              <span className="app-icon-colour-name">{name}</span>
              {active && (
                <span className="pick-check" aria-hidden>
                  <Icon name="check" size={10} />
                </span>
              )}
            </button>
          );
        })}
      </div>
    </div>
  );
}
