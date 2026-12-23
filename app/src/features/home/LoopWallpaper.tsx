// A looping (animated) wallpaper behind Home: the winter Village loop today, any animated wallpaper Flint ships later.
// The loop is a short video (H.264 MP4 on Windows and macOS, VP9 WebM on Linux), the cheapest thing a web view decodes:
// on the GPU, with no script per frame. Its first frame (the poster, a small JPEG in the page) is painted first; the video
// fades in over it only once a frame is decoded, pauses whenever it can't be seen, and steps down (1080p, then 720p, then
// the still) on a machine that drops frames. With motion off, Minimal effects or a weak machine, the still alone is shown.
import { useCallback, useEffect, useRef, useState, type ReactNode } from "react";
import { getCurrentWindow } from "@tauri-apps/api/window";
import { api, isDesktop } from "../../lib/api";
import { gameLoading, gameWindowUp, tooManyDropped, videoPlan, type LoopSize, type LoopSource } from "../../lib/season";
import { useStoreSelect } from "../../lib/store";

export type { LoopSize, LoopSource };

/**
 * The loops are installed beside Flint (src-tauri/resources/season, resources/wallpapers/live) and served by its
 * flint-media scheme with byte ranges, so they play, seek and loop like local files and never touch the network. The
 * browser dev mock reads them from the dev server.
 */
const mediaUrl = (file: string, platform: string) =>
  !isDesktop() ? `/src-tauri/resources/season/${file}` : platform === "windows" ? `http://flint-media.localhost/${file}` : `flint-media://localhost/${file}`;

export const lowEndMachine = () => {
  const nav = navigator as Navigator & { deviceMemory?: number };
  return (nav.hardwareConcurrency || 8) <= 2 || (nav.deviceMemory ?? 8) <= 2;
};

/**
 * `value` once it has held for `ms`: pausing and resuming a loop waits until a page switch has painted, so it never adds
 * to the click that caused it.
 */
export function useSettled(value: boolean, ms = 250) {
  const [settled, setSettled] = useState(value);
  useEffect(() => {
    if (value === settled) return;
    const t = window.setTimeout(() => setSettled(value), ms);
    return () => window.clearTimeout(t);
  }, [value, settled, ms]);
  return settled;
}

/** The page is on screen: not hidden (tray, another tab) and, in the desktop app, its window not minimised. */
export function usePageVisible() {
  const [shown, setShown] = useState(() => document.visibilityState !== "hidden");
  const [minimised, setMinimised] = useState(false);
  useEffect(() => {
    const on = () => setShown(document.visibilityState !== "hidden");
    document.addEventListener("visibilitychange", on);
    return () => document.removeEventListener("visibilitychange", on);
  }, []);
  useEffect(() => {
    if (!isDesktop()) return;
    const win = getCurrentWindow();
    let off: (() => void) | null = null;
    let live = true;
    const check = () => void win.isMinimized().then((m) => live && setMinimised(m), () => {});
    void win.onResized(check).then((unlisten) => (live ? (off = unlisten) : unlisten()));
    return () => {
      live = false;
      off?.();
    };
  }, []);
  return shown && !minimised;
}

/** A game's window is up: nothing behind it should spend the GPU (see gameWindowUp: Minecraft still loading doesn't count). */
export const useGameRunning = () => useStoreSelect((s) => gameWindowUp(s.states));

/**
 * WebKitGTK (Linux) won't play a <video> from a custom scheme, so there Flint serves the loops from a private 127.0.0.1
 * server (random port, secret path). Elsewhere the scheme URL is used as it is. null while asking; "" when it can't, so
 * the still stays.
 */
function usePlayableSrc(file: string, platform: string, enabled: boolean): string | null {
  const viaLocal = platform === "linux" && isDesktop();
  const [base, setBase] = useState<string | null | undefined>(undefined);
  useEffect(() => {
    if (!viaLocal || !enabled || base !== undefined) return;
    let cancelled = false;
    api
      .seasonMediaBase()
      .then((b) => {
        if (!cancelled) setBase(b ?? null);
      })
      .catch(() => {
        if (!cancelled) setBase(null);
      });
    return () => {
      cancelled = true;
    };
  }, [viaLocal, enabled, base]);
  if (!viaLocal) return mediaUrl(file, platform);
  if (base === undefined) return null;
  return base ? `${base}${file}` : "";
}

/**
 * The loop for `source`. `enabled`: it may play at all (else the still, with `motion` a very slow GPU-only drift);
 * `active`: its page is the one shown. `onStill` hears when it gave way to the still for good ("lag": the machine dropped
 * frames even at 720p; "fail": it couldn't play). `className` and `shadeClassName` style the wrapper and the shade;
 * `children` (snow, say) are drawn over the shade.
 */
export function LoopWallpaper({
  source,
  active,
  enabled,
  motion,
  className = "",
  shadeClassName = "",
  onStill,
  children,
}: {
  source: LoopSource;
  active: boolean;
  enabled: boolean;
  motion: boolean;
  className?: string;
  shadeClassName?: string;
  onStill?: (why: "lag" | "fail") => void;
  children?: ReactNode;
}) {
  const platform = useStoreSelect((s) => s.info.platform);
  const gameRunning = useGameRunning();
  const loading = useStoreSelect((s) => gameLoading(s.states));
  const visible = usePageVisible();
  const [size, setSize] = useState<LoopSize>(
    () => videoPlan(platform, window.innerWidth, window.devicePixelRatio || 1, lowEndMachine(), window.innerHeight, navigator.hardwareConcurrency || 8).size,
  );
  const [posterOnly, setPosterOnly] = useState(false);
  const [ready, setReady] = useState(false);
  const video = useRef<HTMLVideoElement>(null);
  const resumeAt = useRef(0);
  const format = videoPlan(platform, 0, 1, false).format;
  const playable = usePlayableSrc(source.files[size][format], platform, enabled && !posterOnly);
  useEffect(() => {
    if (playable === "") setPosterOnly(true);
  }, [playable]);
  const shouldPlay = useSettled(enabled && !posterOnly && active && visible && !gameRunning);
  const driftRunning = useSettled(motion && active && visible && !gameRunning);

  // The caller's callback, read when needed: a new one each render (its settings changed) never restarts the loop.
  const onStillRef = useRef(onStill);
  useEffect(() => {
    onStillRef.current = onStill;
  }, [onStill]);
  const lagStrikes = useRef(0);
  // Stepped down once: never back up to 1080p this session.
  const stepped = useRef(false);
  const playingSeen = useRef(false);
  // 1080p steps down to 720p; 720p gives way to the still only when it can't play at all, or lags twice running.
  const stepDown = useCallback(
    (why: "fail" | "lag") => {
      resumeAt.current = video.current?.currentTime ?? 0;
      if (size === "1080") {
        stepped.current = true;
        setReady(false);
        setSize("720");
        return;
      }
      if (why === "lag" && ++lagStrikes.current < 2) return;
      setReady(false);
      setPosterOnly(true);
      onStillRef.current?.(why);
    },
    [size],
  );

  // Play or pause with what's on screen; resumes from the same time.
  useEffect(() => {
    const v = video.current;
    if (!v) return;
    if (!shouldPlay) {
      v.pause();
      return;
    }
    // Not playing within 2 s (4 s for the 720p file, the last try) counts as a failure.
    const guard = window.setTimeout(
      () => {
        if (!playingSeen.current) stepDown("fail");
      },
      size === "1080" ? 2000 : 4000,
    );
    v.play().catch((e: unknown) => {
      if ((e as { name?: string })?.name !== "AbortError") stepDown("fail");
    });
    return () => window.clearTimeout(guard);
  }, [shouldPlay, size, stepDown, playable]);

  // Fades in only after `playing` and one decoded frame, so the switch from the poster is invisible.
  useEffect(() => {
    const v = video.current;
    if (!v) return;
    playingSeen.current = false;
    // WebKitGTK has requestVideoFrameCallback but may never call it (no GPU compositing), so on Linux the first
    // timeupdate past 0, or 300 ms after `playing`, also counts as a shown frame.
    const linuxFallback = platform === "linux";
    let fallbackTimer = 0;
    const onPlaying = () => {
      playingSeen.current = true;
      const rvfc = (v as HTMLVideoElement & { requestVideoFrameCallback?: (cb: () => void) => number }).requestVideoFrameCallback;
      if (rvfc) rvfc.call(v, () => setReady(true));
      else requestAnimationFrame(() => setReady(true));
      if (linuxFallback) {
        window.clearTimeout(fallbackTimer);
        fallbackTimer = window.setTimeout(() => setReady(true), 300);
      }
    };
    const onTime = () => {
      if (linuxFallback && v.currentTime > 0) setReady(true);
    };
    const onMeta = () => {
      if (resumeAt.current > 0) v.currentTime = resumeAt.current;
    };
    v.addEventListener("playing", onPlaying);
    v.addEventListener("timeupdate", onTime);
    v.addEventListener("loadedmetadata", onMeta);
    const onError = () => stepDown("fail");
    v.addEventListener("error", onError);
    return () => {
      window.clearTimeout(fallbackTimer);
      v.removeEventListener("playing", onPlaying);
      v.removeEventListener("timeupdate", onTime);
      v.removeEventListener("loadedmetadata", onMeta);
      v.removeEventListener("error", onError);
    };
  }, [size, stepDown, playable, platform]);

  // Lag guard: dropped frames over ~5 s once it has warmed up (2 s), then every 30 s, while it plays; not while a game loads
  // (its start-up takes the CPU for those seconds, which says nothing about the machine).
  useEffect(() => {
    const v = video.current;
    if (!v || !ready || !shouldPlay || loading || typeof v.getVideoPlaybackQuality !== "function") return;
    let last = v.getVideoPlaybackQuality();
    let timer = 0;
    const sample = (next: number) => {
      timer = window.setTimeout(() => {
        const q = v.getVideoPlaybackQuality();
        const total = q.totalVideoFrames - last.totalVideoFrames;
        const dropped = q.droppedVideoFrames - last.droppedVideoFrames;
        last = q;
        if (tooManyDropped(total, dropped)) stepDown("lag");
        else lagStrikes.current = 0;
        sample(30_000);
      }, next);
    };
    timer = window.setTimeout(() => {
      last = v.getVideoPlaybackQuality();
      sample(5000);
    }, 2000);
    return () => window.clearTimeout(timer);
  }, [ready, shouldPlay, loading, stepDown]);

  // While 1080p plays its first seconds, any main-thread task over 50 ms steps it down to 720p at once.
  useEffect(() => {
    if (!ready || size !== "1080" || typeof PerformanceObserver === "undefined" || !PerformanceObserver.supportedEntryTypes?.includes("longtask")) return;
    const observer = new PerformanceObserver((list) => {
      if (list.getEntries().some((e) => e.duration > 50)) {
        observer.disconnect();
        stepDown("fail");
      }
    });
    observer.observe({ type: "longtask" });
    const stop = window.setTimeout(() => observer.disconnect(), 6000);
    return () => {
      window.clearTimeout(stop);
      observer.disconnect();
    };
  }, [ready, size, stepDown]);

  // A window made larger than 720p serves well gets the 1080p file (never back down, except by the lag guard).
  useEffect(() => {
    if (size === "1080" || posterOnly || lowEndMachine() || stepped.current) return;
    const onResize = () => {
      const plan = videoPlan(platform, window.innerWidth, window.devicePixelRatio || 1, false, window.innerHeight, navigator.hardwareConcurrency || 8);
      if (plan.size === "1080") {
        resumeAt.current = video.current?.currentTime ?? 0;
        setSize("1080");
      }
    };
    window.addEventListener("resize", onResize);
    return () => window.removeEventListener("resize", onResize);
  }, [size, posterOnly, platform]);

  const showVideo = enabled && !posterOnly && !!playable;
  const still = !enabled || posterOnly;
  // Frame 0 of the file that plays, so the fade from still to video is invisible.
  const poster = posterOnly ? source.posters["1080"] : source.posters[size];
  return (
    <div className={`wallpaper loop-wallpaper ${className}`} aria-hidden>
      <img src={poster} alt="" draggable={false} className={`wallpaper-img loop-poster ${still && motion ? "is-drift" : ""} ${still && motion && !driftRunning ? "is-paused" : ""}`} />
      {showVideo && (
        <video
          key={size}
          ref={video}
          className={`wallpaper-img loop-video ${ready ? "is-ready" : ""}`}
          muted
          loop
          playsInline
          preload="auto"
          disablePictureInPicture
          disableRemotePlayback
          poster={poster}
          tabIndex={-1}
        >
          <source src={playable ?? ""} type={format === "mp4" ? "video/mp4" : "video/webm"} />
        </video>
      )}
      <div className={`wallpaper-shade ${shadeClassName}`} />
      {children}
    </div>
  );
}
