export type Cue = "tap" | "toggle" | "open" | "success" | "error" | "launch" | "message" | "request" | "online" | "sent";

/**
 * One soft tone. `attack`: seconds to fade in (never instant, so no click); the tone then decays smoothly and fades to
 * true silence just after `dur`, before the oscillator stops (no pop at the end either). `to`: a gentle glide.
 */
export type Note = { freq: number; to?: number; at: number; dur: number; gain: number; attack?: number; type?: OscillatorType };

/** Shortest fade-in any note may have: below ~4 ms a tone starts with an audible click. */
export const MIN_ATTACK = 0.004;
/** No single note is louder than this (before the Volume setting), and no cue's notes add up past CUE_GAIN_CAP. */
export const NOTE_GAIN_CAP = 0.09;
export const CUE_GAIN_CAP = 0.2;
/** Fade from the end of a note's decay to zero, then a little silence before the oscillator stops. */
const RELEASE = 0.02;
const STOP_PAD = 0.03;

/*
 * Synthesised, so there are no audio files to load. Calm and warm: sine tones on consonant intervals (one key, D major
 * pentatonic: D, E, F#, A, B), soft fade-ins, smooth decays, and everything through a gentle lowpass with a short, quiet
 * room tail, so nothing is bright or sharp. Sound is kept for moments that matter (a primary action, a switch, a
 * dialog, an outcome, a launch, a friend); browsing, navigation and icon buttons stay silent. Interaction cues are
 * barely there; outcome cues are clear but never loud. Gains are at full volume; the Volume setting scales all of them.
 */
export const CUES: Record<Cue, Note[]> = {
  // A primary button: one round, muted "tock", felt more than heard.
  tap: [{ freq: 740, to: 698, at: 0, dur: 0.075, gain: 0.028, attack: 0.005 }],
  // A switch or a choice: two quick soft notes a fifth apart, like a well-damped latch.
  toggle: [
    { freq: 587.33, at: 0, dur: 0.06, gain: 0.026, attack: 0.005 },
    { freq: 880, at: 0.032, dur: 0.085, gain: 0.022, attack: 0.005 },
  ],
  // A dialog opening: a slow, airy swell that rises a little.
  open: [
    { freq: 440, to: 493.88, at: 0, dur: 0.2, gain: 0.024, attack: 0.03 },
    { freq: 880, to: 987.77, at: 0.01, dur: 0.16, gain: 0.008, attack: 0.03 },
  ],
  // Done: a warm bell-like perfect fifth (D5 then A5), each with a faint octave above for shimmer.
  success: [
    { freq: 587.33, at: 0, dur: 0.24, gain: 0.075, attack: 0.008 },
    { freq: 1174.66, at: 0, dur: 0.12, gain: 0.012, attack: 0.008 },
    { freq: 880, at: 0.1, dur: 0.38, gain: 0.07, attack: 0.01 },
    { freq: 1760, at: 0.1, dur: 0.16, gain: 0.01, attack: 0.01 },
  ],
  // Something went wrong: a low, soft falling minor third. Noticeable, never alarming.
  error: [
    { freq: 392, to: 384, at: 0, dur: 0.2, gain: 0.075, attack: 0.01 },
    { freq: 329.63, to: 322, at: 0.13, dur: 0.3, gain: 0.068, attack: 0.012 },
  ],
  // Play: a gentle rising D major arpeggio with long, overlapping tails, the one "moment" sound.
  launch: [
    { freq: 293.66, at: 0, dur: 0.7, gain: 0.058, attack: 0.02 },
    { freq: 440, at: 0.08, dur: 0.66, gain: 0.052, attack: 0.02 },
    { freq: 587.33, at: 0.16, dur: 0.62, gain: 0.046, attack: 0.02 },
    { freq: 739.99, at: 0.24, dur: 0.6, gain: 0.038, attack: 0.02 },
  ],
  /*
   * Friends: soft, short and below success, so a busy chat never nags. A message is two close notes, a friend request a
   * gentle three-note rise, a friend coming online one soft swell, and your own send the quietest airy blip.
   */
  message: [
    { freq: 880, at: 0, dur: 0.12, gain: 0.04, attack: 0.006 },
    { freq: 1174.66, at: 0.08, dur: 0.18, gain: 0.034, attack: 0.006 },
  ],
  request: [
    { freq: 587.33, at: 0, dur: 0.16, gain: 0.045, attack: 0.008 },
    { freq: 739.99, at: 0.1, dur: 0.17, gain: 0.04, attack: 0.008 },
    { freq: 880, at: 0.2, dur: 0.24, gain: 0.036, attack: 0.008 },
  ],
  online: [
    { freq: 587.33, to: 659.26, at: 0, dur: 0.26, gain: 0.03, attack: 0.04 },
    { freq: 880, to: 987.77, at: 0.02, dur: 0.24, gain: 0.014, attack: 0.04 },
  ],
  sent: [{ freq: 987.77, to: 1174.66, at: 0, dur: 0.07, gain: 0.02, attack: 0.005 }],
};

/** Cues of everyday interaction: one interaction makes at most one of these (a primary button opening a dialog). */
export const QUIET_CUES = new Set<Cue>(["tap", "toggle", "open", "sent"]);

/** When the audio context is made ahead of the first sound (after start-up, on an idle moment). */
const WARM_AFTER_MS = 2500;

/** Quiet cues closer together than this are one interaction: only the first sounds, so rapid clicks never chatter. */
const QUIET_GAP_MS = 70;
/** The same outcome twice this close is one event reported twice (a toast and its caller): it sounds once. */
const SAME_OUTCOME_MS = 120;

/** Master tone: a gentle lowpass takes the edge off every cue, and a short, quiet echo gives it a little room. */
const LOWPASS_HZ = 4200;
const ROOM_DELAY_S = 0.055;
const ROOM_FEEDBACK = 0.22;
const ROOM_LEVEL = 0.14;
const ROOM_LOWPASS_HZ = 2200;

type AudioLike = Pick<AudioContext, "state" | "currentTime" | "destination" | "resume" | "suspend" | "createOscillator" | "createGain"> &
  Partial<Pick<AudioContext, "createBiquadFilter" | "createDelay">>;

export class UiSound {
  private ctx: AudioLike | null = null;
  private master: GainNode | null = null;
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
        this.master.connect(this.toneChain(ctx));
      } catch {
        return null;
      }
    }
    return this.ctx;
  }

  /**
   * master -> lowpass -> speakers, plus lowpass -> short echo (fed back, darker each time) -> quietly to the speakers.
   * Where the context lacks filters or delays, the master goes straight out.
   */
  private toneChain(ctx: AudioLike): AudioNode {
    if (!ctx.createBiquadFilter) return ctx.destination;
    try {
      const soften = ctx.createBiquadFilter();
      soften.type = "lowpass";
      soften.frequency.value = LOWPASS_HZ;
      soften.Q.value = -3; // in dB for a lowpass: Butterworth, flat with no resonant bump
      soften.connect(ctx.destination);
      if (ctx.createDelay) {
        const delay = ctx.createDelay(0.5);
        delay.delayTime.value = ROOM_DELAY_S;
        const darken = ctx.createBiquadFilter();
        darken.type = "lowpass";
        darken.frequency.value = ROOM_LOWPASS_HZ;
        const feedback = ctx.createGain();
        feedback.gain.value = ROOM_FEEDBACK;
        const level = ctx.createGain();
        level.gain.value = ROOM_LEVEL;
        soften.connect(delay);
        delay.connect(darken);
        darken.connect(feedback);
        feedback.connect(delay);
        darken.connect(level);
        level.connect(ctx.destination);
      }
      return soften;
    } catch {
      return ctx.destination;
    }
  }

  unlock() {
    if (!this.enabled) return;
    const ctx = this.context();
    if (ctx?.state === "suspended") void ctx.resume().catch(() => {});
  }

  /** Plays a cue. `force` plays even when sounds are off (the Settings preview), and skips the repeat guards. */
  play(cue: Cue, force = false): boolean {
    // `force` is the Settings preview, pressed by hand, so the window is in front whatever the focus flag says.
    if ((!this.enabled && !force) || (!this.focused && !force) || this.volume <= 0 || CUES[cue].length === 0) return false;
    const t = this.now();
    if (!force) {
      if (QUIET_CUES.has(cue) && t - this.lastQuiet < QUIET_GAP_MS) return false;
      if (!QUIET_CUES.has(cue) && t - (this.lastPlayed.get(cue) ?? -Infinity) < SAME_OUTCOME_MS) return false;
    }
    if (QUIET_CUES.has(cue)) this.lastQuiet = t;
    this.lastPlayed.set(cue, t);
    const ctx = this.context();
    if (!ctx) return false;
    const schedule = () => this.schedule(ctx, CUES[cue]);
    // Notes are scheduled against the context clock, which stands still while suspended.
    if (ctx.state === "suspended") void ctx.resume().then(schedule, () => {});
    else schedule();
    return true;
  }

  private schedule(ctx: AudioLike, notes: Note[]) {
    try {
      const start = ctx.currentTime + 0.005;
      for (const note of notes) {
        const osc = ctx.createOscillator();
        const gain = ctx.createGain();
        const t0 = start + note.at;
        const peakAt = t0 + Math.max(MIN_ATTACK, note.attack ?? 0.006);
        const end = t0 + note.dur;
        osc.type = note.type ?? "sine";
        osc.frequency.setValueAtTime(note.freq, t0);
        if (note.to) osc.frequency.exponentialRampToValueAtTime(note.to, end);
        // From silence, a linear fade in (no click), a smooth exponential decay, then a short fade to true zero before
        // the oscillator stops (no pop).
        gain.gain.setValueAtTime(0, t0);
        gain.gain.linearRampToValueAtTime(Math.min(note.gain, NOTE_GAIN_CAP), peakAt);
        gain.gain.exponentialRampToValueAtTime(0.0001, end);
        gain.gain.linearRampToValueAtTime(0, end + RELEASE);
        osc.connect(gain).connect(this.master!);
        osc.start(t0);
        osc.stop(end + RELEASE + STOP_PAD);
      }
    } catch {
      // audio unavailable; stay silent
    }
  }
}

export const sound = new UiSound();
if (typeof window !== "undefined") sound.attach(window);
