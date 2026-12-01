// Run with `npm test`. Drives the sound engine with a fake AudioContext (no audio device, nothing is ever heard).
import assert from "node:assert/strict";
import { test } from "node:test";
import { CUES, CUE_GAIN_CAP, MIN_ATTACK, NOTE_GAIN_CAP, QUIET_CUES, UiSound, type Cue } from "./sound.ts";

type Event = { kind: "set" | "linear" | "exp"; value: number; time: number };
type Scheduled = { freq: number; peak: number; at: number; stop: number; events: Event[] };

const ALL = Object.keys(CUES) as Cue[];
const OUTCOMES: Cue[] = ["success", "error", "launch"];

function fakeAudio(initial: "running" | "suspended" = "running") {
  const scheduled: Scheduled[] = [];
  const log: string[] = [];
  const nodes: string[] = [];
  const param = () => {
    const p = {
      value: 0,
      peak: 0,
      events: [] as Event[],
      setValueAtTime(v: number, time: number) {
        p.value = v;
        p.events.push({ kind: "set", value: v, time });
        return p;
      },
      linearRampToValueAtTime(v: number, time: number) {
        p.peak = Math.max(p.peak, v);
        p.events.push({ kind: "linear", value: v, time });
        return p;
      },
      exponentialRampToValueAtTime(v: number, time: number) {
        p.peak = Math.max(p.peak, v);
        p.events.push({ kind: "exp", value: v, time });
        return p;
      },
    };
    return p;
  };
  const node = (name: string, extra: object) => {
    nodes.push(name);
    return { ...extra, connect: (n: unknown) => n };
  };
  const ctx = {
    state: initial as string,
    currentTime: 1,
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
      return node("gain", { gain: param() });
    },
    createBiquadFilter() {
      return node("filter", { type: "lowpass", frequency: param(), Q: param() });
    },
    createDelay() {
      return node("delay", { delayTime: param() });
    },
    createOscillator() {
      const frequency = param();
      const osc = {
        type: "sine",
        frequency,
        connect(g: { gain: ReturnType<typeof param> }) {
          osc.gainNode = g;
          return g;
        },
        gainNode: null as null | { gain: ReturnType<typeof param> },
        startAt: 0,
        start(at: number) {
          log.push("start");
          osc.startAt = at;
        },
        stop(at: number) {
          const g = osc.gainNode!.gain;
          scheduled.push({ freq: frequency.events[0]?.value ?? frequency.value, peak: g.peak, at: osc.startAt, stop: at, events: g.events });
        },
      };
      return osc;
    },
  };
  return { ctx, scheduled, log, nodes };
}

function engine(initial: "running" | "suspended" = "running") {
  const audio = fakeAudio(initial);
  let clock = 0;
  const ui = new UiSound(() => audio.ctx as unknown as AudioContext, () => clock);
  return { ui, audio, advance: (ms: number) => (clock += ms) };
}

const loudest = (cue: Cue) => Math.max(...CUES[cue].map((n) => n.gain));
const length = (cue: Cue) => Math.max(...CUES[cue].map((n) => n.at + n.dur));

test("every cue plays audible notes", () => {
  for (const cue of ALL) {
    assert.ok(CUES[cue].length > 0, `${cue} has notes`);
    const { ui, audio } = engine();
    assert.equal(ui.play(cue), true, cue);
    assert.equal(audio.scheduled.length, CUES[cue].length, `${cue} schedules every note`);
    assert.ok(audio.scheduled.every((n) => n.peak > 0), `${cue} is audible`);
  }
});

test("every note fades in over at least 4 ms and fades out to silence before it stops (no clicks or pops)", () => {
  for (const cue of ALL) {
    for (const note of CUES[cue]) assert.ok((note.attack ?? 0.006) >= MIN_ATTACK, `${cue} ${note.freq} Hz attack`);
    const { ui, audio } = engine();
    ui.play(cue);
    for (const n of audio.scheduled) {
      const [first, rise, ...rest] = n.events;
      const last = rest[rest.length - 1];
      assert.deepEqual([first.kind, first.value, first.time], ["set", 0, n.at], `${cue} starts from silence at its start`);
      assert.equal(rise.kind, "linear", `${cue} fades in, not jumps`);
      assert.ok(rise.time - first.time >= MIN_ATTACK - 1e-9, `${cue} attack >= 4 ms`);
      assert.ok(rest.some((e) => e.kind === "exp"), `${cue} decays smoothly`);
      assert.equal(last.value, 0, `${cue} ends at true silence`);
      assert.ok(last.time < n.stop, `${cue} is silent before the oscillator stops`);
      assert.ok(n.events.every((e, i) => i === 0 || e.time > n.events[i - 1].time), `${cue} envelope moves forward in time`);
    }
  }
});

test("every cue stays under the gain cap, soft sine tones only", () => {
  for (const cue of ALL) {
    assert.ok(CUES[cue].every((n) => n.gain > 0 && n.gain <= NOTE_GAIN_CAP), `${cue} notes under ${NOTE_GAIN_CAP}`);
    assert.ok(CUES[cue].reduce((sum, n) => sum + n.gain, 0) <= CUE_GAIN_CAP, `${cue} total under ${CUE_GAIN_CAP}`);
    assert.ok(CUES[cue].every((n) => (n.type ?? "sine") === "sine"), `${cue} is a sine`);
    assert.ok(length(cue) <= 0.9, `${cue} is short`);
  }
});

test("frequent interaction cues are short and stay well below outcome cues", () => {
  for (const quiet of ["tap", "toggle", "open"] as const) {
    assert.ok(length(quiet) <= 0.25, `${quiet} is brief`);
    for (const outcome of OUTCOMES) assert.ok(loudest(quiet) < loudest(outcome) / 1.5, `${quiet} below ${outcome}`);
  }
  assert.ok(loudest("tap") <= 0.035, "a primary click is barely there");
});

test("pitches stay warm and consonant: no shrill highs, no rumble", () => {
  for (const cue of ALL) {
    for (const n of CUES[cue]) {
      assert.ok(n.freq >= 250 && n.freq <= 1800, `${cue} ${n.freq} Hz in range`);
      if (n.to) assert.ok(Math.abs(Math.log2(n.to / n.freq)) <= 0.25, `${cue} glides at most a minor third`);
    }
  }
});

test("friends cues are soft, short and below success", () => {
  for (const cue of ["message", "request", "online", "sent"] as const) {
    assert.ok(loudest(cue) < loudest("success"), `${cue} is quieter than success`);
    assert.ok(length(cue) <= 0.45, `${cue} is short`);
  }
  assert.ok(loudest("sent") < loudest("message"), "your own send is the quietest");
});

test("the tone runs through a lowpass and a quiet room tail, and still plays without filters", () => {
  const { ui, audio } = engine();
  ui.play("success");
  assert.ok(audio.nodes.includes("filter") && audio.nodes.includes("delay"));
  const bare = fakeAudio();
  const plain = new UiSound(() => ({ ...bare.ctx, createBiquadFilter: undefined, createDelay: undefined }) as unknown as AudioContext, () => 0);
  assert.equal(plain.play("success"), true);
  assert.ok(bare.scheduled.length > 0);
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
