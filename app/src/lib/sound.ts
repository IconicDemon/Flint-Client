import { FRIEND_CUE_RATE, friendCue } from "./friendCue.ts";
import { renderCue, type CueName } from "./uiSynth.ts";

export type Cue = "tap" | "toggle" | "open" | "success" | "error" | "launch" | "message" | "request" | "online" | "sent";

/*
 * Every cue is a few soft felt-mallet taps on a small wooden body, rendered by uiSynth; a friend's news (a message, a
 * request, a friend online) is the game's own notify sound instead (friendCue.ts), so a friend sounds the same in the
 * launcher and in game. No noise or "air", no ringing sine: each tap dies
 * away in tens of milliseconds, with a rounded attack and a fade to true zero. Sound is kept for moments that matter (a
 * choice, a dialog, an outcome, a launch, a friend); ordinary buttons, switches, browsing and hovering stay silent.
 * Peaks are -18 dBFS at full volume (ticks and your own send -23); the Volume setting scales all of them.
 */
export const CUE_SOUND: Record<Cue, CueName> = {
  tap: "click",
  toggle: "toggle",
  open: "open",
  success: "success",
  error: "error",
  launch: "launch",
  message: "message",
  request: "request",
  online: "online",
  sent: "sent",
};

/** A friend's news: these play the game's notify sound (friendCue.ts), not a uiSynth recipe. */
export const FRIEND_CUES = new Set<Cue>(["message", "request", "online"]);

/** The samples a cue plays, at `rate` (a friend's news: the game's notify sound, at its own rate). */
export function cueSamples(cue: Cue, rate: number): { samples: Float32Array; rate: number } {
  if (FRIEND_CUES.has(cue)) return { samples: friendCue(), rate: FRIEND_CUE_RATE };
  return { samples: renderCue(CUE_SOUND[cue], rate), rate };
}

/** Cues of everyday interaction: one interaction makes at most one of these (a primary button opening a dialog). */
export const QUIET_CUES = new Set<Cue>(["tap", "toggle", "open", "sent"]);

/** When the audio context is made ahead of the first sound (after start-up, on an idle moment). */
const WARM_AFTER_MS = 2500;

/** Quiet cues closer together than this are one interaction: only the first sounds, so rapid clicks never chatter. */
const QUIET_GAP_MS = 70;
/** The same outcome twice this close is one event reported twice (a toast and its caller): it sounds once. */
const SAME_OUTCOME_MS = 120;
/** Rendering rate when the context does not say its own. */
const DEFAULT_RATE = 44100;

type AudioLike = Pick<
  AudioContext,
  "state" | "currentTime" | "destination" | "resume" | "suspend" | "createGain" | "createBuffer" | "createBufferSource"
> &
  Partial<Pick<AudioContext, "sampleRate">>;

export class UiSound {
  private ctx: AudioLike | null = null;
  private master: GainNode | null = null;
  private buffers = new Map<Cue, AudioBuffer>();
  private enabled = true;
  private volume = 0.5;
  private focused = true;
  private lastPlayed = new Map<Cue, number>();
  private lastQuiet = -Infinity;

  private readonly makeContext: () => AudioLike;
  private readonly now: () => number;

  constructor(makeContext: () => AudioLike = () => new AudioContext(), now: () => number = () => performance.now()) {
    this.makeContext = makeContext;
    this.now = now;
  }

  /** Wires window events. Separate from the constructor so tests can drive the class directly. */
  attach(target: Window) {
    target.addEventListener("blur", () => {
      this.focused = false;
      // Release the audio device while Flint is in the background.
      void this.ctx?.suspend();
    });
    target.addEventListener("focus", () => {
      this.focused = true;
    });
    // WebKit only lets audio start inside a user gesture: unlock it on the first real input, so
    // sounds triggered later by background events (a finished download) are heard too.
    // A click or key press means the window is in front, even when WebView2 sent no focus event (coming back from the
    // game it often doesn't): without this every sound, the Settings preview included, stayed silent until a focus event.
    const unlock = () => {
      this.focused = true;
      this.unlock();
    };
    target.addEventListener("pointerdown", unlock, { capture: true, passive: true });
    target.addEventListener("keydown", unlock, { capture: true });
    // Making the audio context blocks the page for ~100 ms in WebView2 (measured): made on the first click, it held that
    // click's response (the first page opened in a session hitched). Made ahead, once start-up has settled and the page is
    // idle, the first click only resumes it.
    if (typeof target.setTimeout !== "function") return;
    const idle = target.requestIdleCallback ?? ((cb: () => void) => target.setTimeout(cb, 0));
    target.setTimeout(() => idle(() => this.warm(), { timeout: 4000 }), WARM_AFTER_MS);
  }

  /** The audio context made ahead of the first sound and left suspended (nothing plays, the device is not held). */
  warm() {
    if (!this.enabled || this.ctx) return;
    const ctx = this.context();
    if (ctx?.state === "running") void ctx.suspend().catch(() => {});
    // Render every cue now, while the page is idle, so the first Play click doesn't pay for rendering the launch sound.
    if (ctx) {
      for (const cue of Object.keys(CUE_SOUND) as Cue[]) {
        try {
          this.buffer(ctx, cue);
        } catch {
          // rendered on first play instead
        }
      }
    }
  }

  configure(enabled: boolean, volume: number) {
    this.enabled = enabled;
    this.volume = Math.min(1, Math.max(0, volume));
    if (this.master) this.master.gain.value = this.volume;
  }

  private context(): AudioLike | null {
    if (!this.ctx) {
      try {
        const ctx = this.makeContext();
        this.ctx = ctx;
        this.master = ctx.createGain();
        this.master.gain.value = this.volume;
        this.master.connect(ctx.destination);
      } catch {
        return null;
      }
    }
    return this.ctx;
  }

  unlock() {
    if (!this.enabled) return;
    const ctx = this.context();
    if (ctx?.state === "suspended") void ctx.resume().catch(() => {});
  }

  /** Plays a cue. `force` plays even when sounds are off (the Settings preview), and skips the repeat guards. */
  play(cue: Cue, force = false): boolean {
    // `force` is the Settings preview, pressed by hand, so the window is in front whatever the focus flag says.
    if ((!this.enabled && !force) || (!this.focused && !force) || this.volume <= 0 || !CUE_SOUND[cue]) return false;
    const t = this.now();
    if (!force) {
      if (QUIET_CUES.has(cue) && t - this.lastQuiet < QUIET_GAP_MS) return false;
      if (!QUIET_CUES.has(cue) && t - (this.lastPlayed.get(cue) ?? -Infinity) < SAME_OUTCOME_MS) return false;
    }
    if (QUIET_CUES.has(cue)) this.lastQuiet = t;
    this.lastPlayed.set(cue, t);
    const ctx = this.context();
    if (!ctx) return false;
    const start = () => this.start(ctx, cue);
    // Sources are started against the context clock, which stands still while suspended.
    if (ctx.state === "suspended") void ctx.resume().then(start, () => {});
    else start();
    return true;
  }

  /** The cue's samples, rendered once at the context's rate and kept (a few kilobytes each). */
  private buffer(ctx: AudioLike, cue: Cue): AudioBuffer {
    let buffer = this.buffers.get(cue);
    if (!buffer) {
      const { samples, rate } = cueSamples(cue, ctx.sampleRate ?? DEFAULT_RATE);
      // A buffer at another rate than the context's is resampled as it plays.
      buffer = ctx.createBuffer(1, samples.length, rate);
      buffer.getChannelData(0).set(samples);
      this.buffers.set(cue, buffer);
    }
    return buffer;
  }

  private start(ctx: AudioLike, cue: Cue) {
    try {
      const src = ctx.createBufferSource();
      src.buffer = this.buffer(ctx, cue);
      src.connect(this.master!);
      src.start(ctx.currentTime + 0.005);
    } catch {
      // audio unavailable; stay silent
    }
  }
}

export const sound = new UiSound();
if (typeof window !== "undefined") sound.attach(window);
