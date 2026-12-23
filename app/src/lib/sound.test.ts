// Run with `npm test`. Drives the sound engine with a fake AudioContext (no audio device, nothing is ever heard), and
// checks the rendered samples by analysis only.
import assert from "node:assert/strict";
import { test } from "node:test";
import { FRIEND_CUE_PEAK_DB, FRIEND_CUE_RATE, friendCue } from "./friendCue.ts";
import { CUE_SOUND, FRIEND_CUES, QUIET_CUES, UiSound, cueSamples, type Cue } from "./sound.ts";
import { MATERIALS, recipes, render, renderCue, SHIPPED_SET, type CueName } from "./uiSynth.ts";

const RATE = 44100;
const ALL = Object.keys(CUE_SOUND) as Cue[];
const OUTCOMES: Cue[] = ["success", "error", "launch"];
const GAME: CueName[] = ["open", "close", "click", "tick"];

function fakeAudio(initial: "running" | "suspended" = "running") {
  const log: string[] = [];
  const started: { at: number; length: number }[] = [];
  const ctx = {
    state: initial as string,
    currentTime: 1,
    sampleRate: RATE,
    destination: {},
    resume() {
      log.push("resume");
      ctx.state = "running";
      return Promise.resolve();
    },
    suspend() {
      ctx.state = "suspended";
      return Promise.resolve();
    },
    createGain() {
      return { gain: { value: 0 }, connect: (to: unknown) => to };
    },
    createBuffer(_channels: number, length: number) {
      const data = new Float32Array(length);
      return { length, getChannelData: () => data };
    },
    createBufferSource() {
      const src = {
        buffer: null as { length: number } | null,
        connect: (to: unknown) => to,
        start(at: number) {
          log.push("start");
          started.push({ at, length: src.buffer!.length });
        },
      };
      return src;
    },
  };
  // `scheduled` kept as the name the behaviour tests below use: every sound actually started.
  return { ctx, scheduled: started, log };
}

function engine(initial: "running" | "suspended" = "running") {
  const audio = fakeAudio(initial);
  let clock = 0;
  const ui = new UiSound(() => audio.ctx as unknown as AudioContext, () => clock);
  return { ui, audio, advance: (ms: number) => (clock += ms) };
}

const db = (x: number) => 20 * Math.log10(x);
const peak = (y: Float32Array) => y.reduce((m, v) => Math.max(m, Math.abs(v)), 0);
/** Milliseconds until the sound has fallen for good below -40 dB of its peak. */
const audibleMs = (y: Float32Array) => {
  const p = peak(y);
  let last = 0;
  for (let i = 0; i < y.length; i++) if (Math.abs(y[i]) > p * 0.01) last = i;
  return (last / RATE) * 1000;
};
/** Share of the energy above `hz` (a naive DFT on a few bins is enough for these short sounds). */
function energyAbove(y: Float32Array, hz: number) {
  let total = 0, high = 0;
  for (let f = 50; f < 12000; f += 50) {
    let re = 0, im = 0;
    for (let i = 0; i < y.length; i++) {
      const a = (2 * Math.PI * f * i) / RATE;
      re += y[i] * Math.cos(a);
      im -= y[i] * Math.sin(a);
    }
    const p = re * re + im * im;
    total += p;
    if (f > hz) high += p;
  }
  return high / total;
}

test("every launcher cue and every in-game sound renders audible, quiet samples", () => {
  for (const cue of [...ALL.map((c) => CUE_SOUND[c]), ...GAME]) {
    const y = renderCue(cue, RATE);
    const p = db(peak(y));
    assert.ok(p <= -17.9 && p >= -24, `${cue} peaks at ${p.toFixed(1)} dBFS`);
  }
});

test("no clicks or pops: every sound starts and ends at silence, fades in gently and has no DC offset", () => {
  for (const cue of Object.keys(recipes(SHIPPED_SET)) as CueName[]) {
    const y = renderCue(cue, RATE);
    assert.equal(y[0], 0, `${cue} starts at zero`);
    assert.equal(y[y.length - 1], 0, `${cue} ends at zero`);
    const p = peak(y);
    // In the first millisecond the attack has barely begun (a raised cosine over 2 ms or more).
    for (let i = 0; i < RATE / 1000; i++) assert.ok(Math.abs(y[i]) < p * 0.3, `${cue} rises gently`);
    for (let i = y.length - 20; i < y.length; i++) assert.ok(Math.abs(y[i]) < p * 0.01, `${cue} has faded out`);
    const mean = y.reduce((s, v) => s + v, 0) / y.length;
    assert.ok(Math.abs(mean) < 1e-4, `${cue} has no DC offset`);
  }
});

test("short: clicks under 100 ms, open and close under 150 ms, nothing past 400 ms", () => {
  assert.ok(audibleMs(renderCue("click", RATE)) < 100);
  assert.ok(audibleMs(renderCue("tick", RATE)) < 70);
  assert.ok(audibleMs(renderCue("open", RATE)) < 150);
  assert.ok(audibleMs(renderCue("close", RATE)) < 150);
  for (const cue of Object.keys(recipes(SHIPPED_SET)) as CueName[]) assert.ok(audibleMs(renderCue(cue, RATE)) < 400, cue);
});

test("no noise, air or whoosh, and nothing bright: almost all energy sits below 3 kHz", () => {
  for (const cue of ["click", "open", "close", "launch", "success", "error"] as CueName[]) {
    assert.ok(energyAbove(renderCue(cue, RATE), 3000) < 0.01, `${cue} has no bright or noisy part`);
  }
});

test("no ringing sine: every tap of every set decays within tens of milliseconds", () => {
  for (const set of ["A", "B", "C"] as const) {
    for (const [name, recipe] of Object.entries(recipes(set))) {
      for (const tap of recipe.taps) assert.ok(tap.tau <= 0.06, `${set}/${name} tap decay ${tap.tau}`);
      assert.ok(MATERIALS[set].attack >= 0.002, `${set} attack never clicks`);
      assert.ok(render(recipe, MATERIALS[set], RATE).length > 0);
    }
  }
});

test("interaction cues are lighter than outcome cues, and friends' cues are no louder than success", () => {
  const level = (c: Cue) => peak(cueSamples(c, RATE).samples);
  for (const cue of ["toggle", "sent"] as Cue[]) assert.ok(level(cue) < level("success"), cue);
  for (const cue of ["message", "request", "online", "sent"] as Cue[]) assert.ok(level(cue) <= level("success"), cue);
});

test("a friend's news plays the game's notify sound: soft ends, short, at the friends' level", () => {
  assert.deepEqual([...FRIEND_CUES].sort(), ["message", "online", "request"]);
  const y = friendCue();
  assert.equal(FRIEND_CUE_RATE, 44100);
  const p = peak(y);
  assert.ok(Math.abs(db(p) - FRIEND_CUE_PEAK_DB) < 0.05, `peaks at ${db(p).toFixed(2)} dBFS`);
  assert.ok(Math.abs(y[0]) < p * 0.001 && Math.abs(y[y.length - 1]) < p * 0.001, "starts and ends at silence");
  // No click: from its first trace (-60 dB) to half its peak takes at least 0.9 ms, as the game checks its sounds.
  const onset = y.findIndex((v) => Math.abs(v) >= p * 0.001);
  const half = y.findIndex((v) => Math.abs(v) >= p * 0.5);
  assert.ok(((half - onset) / FRIEND_CUE_RATE) * 1000 >= 0.9, `rises over ${(((half - onset) / FRIEND_CUE_RATE) * 1000).toFixed(2)} ms`);
  const mean = y.reduce((s, v) => s + v, 0) / y.length;
  assert.ok(Math.abs(mean) < 1e-3, "no DC offset");
  assert.ok(audibleMs(y) < 250, `${audibleMs(y)} ms`);
  for (const cue of FRIEND_CUES) assert.equal(cueSamples(cue, 48000).samples, y, `${cue} is the notify sound`);
  assert.equal(cueSamples("success", 48000).rate, 48000, "the other cues render at the context's rate");
});

test("a friend's news is played from the notify sound's samples", () => {
  const { ui, audio } = engine();
  assert.ok(ui.play("message"));
  assert.equal(audio.scheduled.at(-1)!.length, friendCue().length);
});

test("the cue is rendered once and reused", () => {
  const { ui, audio, advance } = engine();
  ui.play("success");
  advance(200);
  ui.play("success");
  assert.equal(audio.scheduled.length, 2);
  const buffers = (ui as unknown as { buffers: Map<Cue, unknown> }).buffers;
  assert.equal(buffers.size, 1);
});

test("the volume setting scales the master level and Off silences everything", () => {
  const { ui, audio } = engine();
  ui.configure(true, 0.25);
  ui.play("success");
  const master = (ui as unknown as { master: { gain: { value: number } } }).master;
  assert.equal(master.gain.value, 0.25);
  ui.configure(false, 1);
  const before = audio.scheduled.length;
  assert.equal(ui.play("success"), false);
  assert.equal(audio.scheduled.length, before);
  assert.equal(ui.play("success", true), true, "the Settings preview still plays");
});

test("rapid repeats of a click sound are throttled", () => {
  const { ui, advance } = engine();
  assert.equal(ui.play("tap"), true);
  assert.equal(ui.play("tap"), false);
  advance(80);
  assert.equal(ui.play("tap"), true);
});

test("one interaction makes one quiet sound (a primary button that opens a dialog)", () => {
  const { ui, advance } = engine();
  assert.equal(ui.play("tap"), true);
  assert.equal(ui.play("open"), false, "the dialog's swell is skipped right after the click");
  advance(80);
  assert.equal(ui.play("toggle"), true);
  for (const cue of QUIET_CUES) assert.ok(!OUTCOMES.includes(cue));
});

test("outcome cues are never held back by a click, but one event reported twice sounds once", () => {
  const { ui, advance } = engine();
  assert.equal(ui.play("tap"), true);
  assert.equal(ui.play("launch"), true, "an outcome right after a click plays");
  assert.equal(ui.play("success"), true);
  assert.equal(ui.play("success"), false, "the same outcome at the same moment is one event");
  advance(150);
  assert.equal(ui.play("success"), true);
  assert.equal(ui.play("error"), true, "a different outcome plays");
});

test("the Settings preview skips the repeat guards", () => {
  const { ui } = engine();
  assert.equal(ui.play("success", true), true);
  assert.equal(ui.play("success", true), true);
});

test("a suspended context is resumed before any note is scheduled", async () => {
  const { ui, audio } = engine("suspended");
  assert.equal(ui.play("success"), true);
  assert.equal(audio.scheduled.length, 0, "nothing is scheduled against a stopped clock");
  await Promise.resolve();
  await Promise.resolve();
  assert.equal(audio.log[0], "resume");
  assert.ok(audio.scheduled.length > 0);
});

test("nothing plays while the window is in the background", () => {
  const target = new EventTarget() as unknown as Window;
  const { ui, audio } = engine();
  ui.attach(target);
  target.dispatchEvent(new Event("blur"));
  assert.equal(ui.play("success"), false);
  target.dispatchEvent(new Event("focus"));
  assert.equal(ui.play("success"), true);
  assert.ok(audio.scheduled.length > 0);
});

test("the audio context is made ahead, left suspended, and resumed by the first sound", async () => {
  let made = 0;
  const audio = fakeAudio("running");
  const ui = new UiSound(() => (made++, audio.ctx as unknown as AudioContext), () => 0);
  ui.warm();
  assert.equal(made, 1);
  assert.equal(audio.ctx.state, "suspended", "nothing runs before a sound is played");
  ui.warm();
  assert.equal(made, 1, "made once");
  assert.equal(ui.play("success"), true);
  await Promise.resolve();
  await Promise.resolve();
  assert.equal(audio.log[0], "resume");
  assert.ok(audio.scheduled.length > 0);
});

test("with sounds off nothing is made ahead", () => {
  let made = 0;
  const ui = new UiSound(() => (made++, fakeAudio().ctx as unknown as AudioContext), () => 0);
  ui.configure(false, 0.5);
  ui.warm();
  assert.equal(made, 0);
});

test("the Settings preview plays even when the window missed its focus event", () => {
  const { ui, audio } = engine();
  (ui as unknown as { focused: boolean }).focused = false;
  assert.equal(ui.play("success"), false, "background events stay silent while unfocused");
  assert.equal(ui.play("success", true), true, "the preview, pressed by hand, plays");
  assert.ok(audio.scheduled.length > 0);
});

test("a click or key press counts as focus (WebView2 may skip the focus event)", () => {
  const audio = fakeAudio("running");
  const listeners = new Map<string, () => void>();
  const target = { addEventListener: (type: string, cb: () => void) => listeners.set(type, cb) } as unknown as Window;
  const ui = new UiSound(() => audio.ctx as unknown as AudioContext, () => 0);
  ui.attach(target);
  listeners.get("blur")!();
  assert.equal(ui.play("success"), false);
  listeners.get("pointerdown")!();
  assert.equal(ui.play("success"), true);
  listeners.get("blur")!();
  listeners.get("keydown")!();
  assert.equal(ui.play("error"), true);
});
