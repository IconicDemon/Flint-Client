// Flint's interface sounds, made here from code (no samples): three families, of which the game ships one (SHIPPED).
//
//   node tools/ui_sounds/make_ui_sounds.mjs FFMPEG             the shipped family into the game and the launcher:
//        src/client/resources/assets/flintclient/sounds/ui/{open,close,page,confirm,error,notify}.ogg, and the
//        launcher's friend sound (the notify cue as 16-bit PCM) in ../app/src/lib/friendCue.ts
//   node tools/ui_sounds/make_ui_sounds.mjs FFMPEG OUT_DIR     every family to compare: OUT_DIR/{A,B,C}/*.ogg
//
// Mono Ogg Vorbis, 44.1 kHz, quality 5. Every sound is measured after the Vorbis round trip (length, peak, RMS, 50 ms
// K-weighted loudness, centroid, energy above 6 kHz, click checks at both ends; OUT_DIR/metrics.json) and the run fails
// if one is too long, too bright, clicks or isn't silent at its ends. Nothing is ever played.
//
// One grammar for every family, so a player learns it once:
//   open     a rising gesture with a breath of air      (the menu appears)        up to ~250 ms
//   close    the same gesture falling, shorter          (the menu goes)           up to ~220 ms
//   page     one soft tap                               (another page or tab)     ~50-90 ms, 6 dB under the click
//   tick     a micro tap                                (comparison only: sliders are silent, the game ships no tick)
//   confirm  two steps up, the second left to bloom     (bought, claimed, worn)   up to ~250 ms
//   error    two steps down, duller                     (refused, failed)         up to ~220 ms
//   notify   a gentle double knock                      (a friend card)           up to ~230 ms
//
// Loudness: every level is set by its loudest 50 ms, K-weighted (ITU-R BS.1770), against Minecraft's own button click as
// the game plays it (random/click at instance volume 0.25): at Flint's default Volume (60 %), confirm sits 1 dB under the
// click, open/notify/error 1.5 dB under, close 2.5 dB under; page 6 dB and tick 11 dB under. (The click's level was measured from the game's own random/click.ogg.)
import { execFileSync } from "node:child_process";
import { mkdirSync, writeFileSync, readFileSync, rmSync, mkdtempSync, statSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { RATE, buffer, tap, air, touch, room, finish, loud50, measure, verdict, wav, undb, db } from "./dsp.mjs";

const here = dirname(fileURLToPath(import.meta.url));

// ---------- loudness targets ----------

/** The click as heard (loud50 of random/click at 0.25), and Flint's default Volume. */
const CLICK_HEARD = -29.8;
const DEFAULT_VOLUME = 0.6;
/** File loudness at which a Flint sound, played at the default Volume, is level with the click. */
export const L_REF = +(CLICK_HEARD - db(DEFAULT_VOLUME)).toFixed(2);
export const OFFSET = { open: -1.5, close: -2.5, page: -6, tick: -11, confirm: -1, error: -1.5, notify: -1.5 };
export const LIMIT_MS = { open: 250, close: 220, page: 95, tick: 45, confirm: 255, error: 225, notify: 235 };
export const CUES = ["open", "close", "page", "tick", "confirm", "error", "notify"];
const LEAD = 256;
const TAIL = 512;

// ---------- the three families ----------

/** A: warm and soft. Felt mallet on a small wooden box, a pillow of air. Low-mid (C4-A4), dull top (2.4 kHz). */
const FELT = [[1, 1, 1], [2.32, 0.16, 0.5], [4.1, 0.04, 0.3], [0.5, 0.1, 0.9]];
const A = {
	name: "Felt",
	character: "warm and soft",
	tone: { lowpass: 2400, highpass: 80 },
	box: (y) => room(y, [[4.5, 0.22], [10, 0.1]], 1300),
	t: (y, at, f, o = {}) => tap(y, at, f, { partials: FELT, attack: 0.0055, drop: 0.07, tau: 0.03, ...o }),
	open(y) {
		air(y, 0, 0.19, { from: 280, to: 1100, q: 0.7, peakAt: 0.6, amp: 0.38, lowpass: 2000, seed: 11 });
		this.t(y, 0.07, 294, { amp: 0.8, tau: 0.026 });
		this.t(y, 0.118, 392, { amp: 0.66, tau: 0.027 });
	},
	close(y) {
		this.t(y, 0, 392, { amp: 0.75, tau: 0.022 });
		this.t(y, 0.048, 294, { amp: 0.7, tau: 0.03 });
		air(y, 0, 0.15, { from: 1000, to: 300, q: 0.7, peakAt: 0.25, amp: 0.3, lowpass: 2000, seed: 12 });
	},
	page(y) {
		this.t(y, 0, 349, { amp: 1, tau: 0.013, attack: 0.005 });
		touch(y, 0, { amp: 0.05, centre: 1200, dur: 0.004, seed: 13 });
	},
	tick(y) {
		tap(y, 0, 740, { partials: [[1, 1, 1], [2.7, 0.2, 0.4]], attack: 0.0025, tau: 0.0045, drop: 0.05 });
		touch(y, 0, { amp: 0.1, centre: 1800, dur: 0.003, seed: 14 });
	},
	confirm(y) {
		this.t(y, 0, 294, { amp: 0.8, tau: 0.026 });
		this.t(y, 0.07, 370, { amp: 0.85, tau: 0.035 });
		air(y, 0.06, 0.16, { from: 450, to: 900, q: 0.8, peakAt: 0.3, amp: 0.12, lowpass: 1800, seed: 15 });
	},
	error(y) {
		const dull = [[1, 1, 1], [2.32, 0.1, 0.4], [0.5, 0.16, 0.9]];
		this.t(y, 0, 311, { amp: 0.85, tau: 0.026, partials: dull });
		this.t(y, 0.075, 262, { amp: 0.8, tau: 0.028, partials: dull });
	},
	notify(y) {
		this.t(y, 0, 440, { amp: 0.85, tau: 0.022 });
		this.t(y, 0.085, 440, { amp: 0.6, tau: 0.028 });
	},
};

/** B: crisp and minimal. A precise, dry tick: a short band-limited touch over a small tonal body (1.3-2.2 kHz). */
const B = {
	name: "Crisp",
	character: "crisp and minimal",
	tone: { lowpass: 6200, highpass: 160 },
	box: (y) => y,
	c(y, at, f, o = {}) {
		const { amp = 1, tau = 0.01, touchAmp = 0.22, centre = f * 1.7, seed = 21 } = o;
		tap(y, at, f, { partials: [[1, 1, 1], [2.0, 0.18, 0.5], [0.5, 0.1, 0.8]], attack: 0.0018, tau, drop: 0.03, dropTau: 0.004, amp });
		touch(y, at, { amp: touchAmp * amp, centre, q: 1.4, dur: 0.0035, seed });
	},
	open(y) {
		air(y, 0, 0.11, { from: 900, to: 3200, q: 1.0, peakAt: 0.72, amp: 0.26, lowpass: 5000, seed: 22 });
		this.c(y, 0.082, 1320, { amp: 0.8, tau: 0.012 });
		this.c(y, 0.112, 1760, { amp: 0.72, tau: 0.018, seed: 23 });
	},
	close(y) {
		this.c(y, 0, 1760, { amp: 0.75, tau: 0.011 });
		this.c(y, 0.03, 1320, { amp: 0.72, tau: 0.016, seed: 24 });
		air(y, 0, 0.1, { from: 3000, to: 900, q: 1.0, peakAt: 0.2, amp: 0.2, lowpass: 5000, seed: 25 });
	},
	page(y) {
		this.c(y, 0, 1500, { amp: 1, tau: 0.008, seed: 26 });
	},
	tick(y) {
		this.c(y, 0, 2200, { amp: 1, tau: 0.0038, touchAmp: 0.18, seed: 27 });
	},
	confirm(y) {
		this.c(y, 0, 1320, { amp: 0.8, tau: 0.014 });
		this.c(y, 0.055, 1980, { amp: 0.7, tau: 0.032, seed: 28 });
		tap(y, 0.055, 990, { partials: [[1, 1, 1]], attack: 0.004, tau: 0.03, amp: 0.25 });
	},
	error(y) {
		this.c(y, 0, 620, { amp: 0.9, tau: 0.02, centre: 1200, seed: 29 });
		this.c(y, 0.062, 520, { amp: 0.85, tau: 0.03, centre: 1000, seed: 30 });
	},
	notify(y) {
		this.c(y, 0, 1400, { amp: 0.85, tau: 0.02, seed: 31 });
		this.c(y, 0.072, 1400, { amp: 0.6, tau: 0.026, seed: 32 });
	},
};

/** C: glassy and airy. A fingertip on frosted glass, a breath of high air and a small space (early reflections only). */
const GLASS = [[1, 1, 1], [2.76, 0.2, 0.45], [5.4, 0.05, 0.25]];
const C = {
	name: "Glass",
	character: "glassy and airy",
	tone: { lowpass: 6800, highpass: 150 },
	box: (y) => room(y, [[7, 0.16], [13, 0.11], [23, 0.07], [37, 0.045]], 4000),
	g: (y, at, f, o = {}) => tap(y, at, f, { partials: GLASS, attack: 0.0035, drop: 0.015, tau: 0.03, ...o }),
	open(y) {
		air(y, 0, 0.2, { from: 900, to: 3600, q: 0.9, peakAt: 0.6, amp: 0.24, lowpass: 6000, seed: 41 });
		this.g(y, 0.07, 784, { amp: 0.72, tau: 0.026 });
		this.g(y, 0.115, 1175, { amp: 0.6, tau: 0.026 });
	},
	close(y) {
		this.g(y, 0, 1175, { amp: 0.66, tau: 0.022 });
		this.g(y, 0.045, 784, { amp: 0.7, tau: 0.03 });
		air(y, 0, 0.15, { from: 3200, to: 900, q: 0.9, peakAt: 0.2, amp: 0.2, lowpass: 6000, seed: 42 });
	},
	page(y) {
		this.g(y, 0, 1047, { amp: 1, tau: 0.017 });
	},
	tick(y) {
		tap(y, 0, 1568, { partials: [[1, 1, 1], [2.76, 0.12, 0.4]], attack: 0.0025, tau: 0.0045, drop: 0.01 });
	},
	confirm(y) {
		this.g(y, 0, 880, { amp: 0.75, tau: 0.026 });
		this.g(y, 0.065, 1319, { amp: 0.7, tau: 0.035 });
		air(y, 0.06, 0.15, { from: 2400, to: 4000, q: 1.1, peakAt: 0.3, amp: 0.07, lowpass: 6000, seed: 43 });
	},
	error(y) {
		const dull = [[1, 1, 1], [2.76, 0.12, 0.4]];
		this.g(y, 0, 622, { amp: 0.85, tau: 0.024, partials: dull });
		this.g(y, 0.07, 523, { amp: 0.8, tau: 0.03, partials: dull });
	},
	notify(y) {
		this.g(y, 0, 1047, { amp: 0.85, tau: 0.022 });
		this.g(y, 0.085, 1047, { amp: 0.58, tau: 0.028 });
	},
};

export const FAMILIES = { A, B, C };

/** Renders one cue of a family: synthesis, the family's space and tone, the finish, the level. */
export function render(family, cue) {
	const f = FAMILIES[family];
	let y = buffer(0.5);
	f[cue](y);
	if (cue !== "tick") y = f.box(y);
	const lowpass = cue === "error" ? Math.min(f.tone.lowpass, family === "A" ? 1600 : 3000) : f.tone.lowpass;
	const out = finish(y, { lowpass, highpass: f.tone.highpass, fade: cue === "tick" ? 0.006 : 0.012, maxLen: (LIMIT_MS[cue] + 30) / 1000 });
	const gain = undb(L_REF + OFFSET[cue] - loud50(out));
	for (let i = 0; i < out.length; i++) out[i] *= gain;
	return out;
}

// ---------- main ----------

/** The family the game ships (B, Crisp: crisp and minimal), and its cues: sliders are silent, so no tick. */
export const SHIPPED = "B";
export const SHIPPED_CUES = CUES.filter((cue) => cue !== "tick");
/** The launcher's friend sound peaks here, as its other friend cues do (app/src/lib/sound.ts). */
const FRIEND_PEAK_DB = -19;

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
	const ffmpeg = process.argv[2];
	if (!ffmpeg) {
		console.error("usage: node tools/ui_sounds/make_ui_sounds.mjs FFMPEG [OUT_DIR]");
		process.exit(2);
	}
	const ship = !process.argv[3];
	const outDir = ship ? resolve(here, "../../src/client/resources/assets/flintclient/sounds/ui") : resolve(process.argv[3]);
	const work = mkdtempSync(join(tmpdir(), "flint-ui-"));
	const metrics = { lRef: L_REF, offsets: OFFSET, limitsMs: LIMIT_MS, families: {} };
	let failures = 0;
	for (const fam of ship ? [SHIPPED] : Object.keys(FAMILIES)) {
		const dir = ship ? outDir : join(outDir, fam);
		mkdirSync(dir, { recursive: true });
		metrics.families[fam] = { name: FAMILIES[fam].name, character: FAMILIES[fam].character, cues: {} };
		for (const cue of ship ? SHIPPED_CUES : CUES) {
			const samples = render(fam, cue);
			const w = join(work, `${fam}-${cue}.wav`);
			const ogg = join(dir, `${cue}.ogg`);
			// 6 ms of silence before and 12 ms after: Vorbis smears a little noise ahead of an onset and its decoders drop the
			// last block's overlap (128 samples), so both land in silence and the sound itself is never cut. 6 ms of latency.
			const padded = new Float64Array(LEAD + samples.length + TAIL);
			padded.set(samples, LEAD);
			writeFileSync(w, wav(padded));
			// Quality 5 (~110 kb/s mono): transparent for sounds this short; no metadata, bit-exact, so files are reproducible.
			execFileSync(ffmpeg, ["-y", "-v", "error", "-i", w, "-c:a", "libvorbis", "-q:a", "5", "-ac", "1", "-map_metadata", "-1",
				"-fflags", "+bitexact", "-flags:a", "+bitexact", ogg]);
			const raw = execFileSync(ffmpeg, ["-v", "error", "-i", ogg, "-f", "f32le", "-acodec", "pcm_f32le", "-ac", "1", "-ar", String(RATE), "-"]);
			const decoded = Float64Array.from(new Float32Array(raw.buffer, raw.byteOffset, raw.byteLength / 4));
			const m = { ...measure(decoded), bytes: statSync(ogg).size, target: +(L_REF + OFFSET[cue]).toFixed(2) };
			m.heardAtDefault = +(m.loud50 + db(DEFAULT_VOLUME)).toFixed(2);
			m.vsClick = +(m.heardAtDefault - CLICK_HEARD).toFixed(2);
			m.problems = verdict(m, { maxMs: LIMIT_MS[cue], minRampMs: cue === "tick" ? 0.6 : 0.9 });
			failures += m.problems.length;
			metrics.families[fam].cues[cue] = m;
			console.log(`${fam} ${cue.padEnd(8)} ${String(m.audibleMs).padStart(6)} ms  peak ${m.peakDb}  L50 ${m.loud50} (vs click ${m.vsClick})  cen ${m.centroidHz}  >6k ${m.above6kDb}  ramp ${m.rampMs}  tail ${m.tailDb}  ${m.bytes} B ${m.problems.join("; ")}`);
		}
	}
	if (ship) {
		writeFileSync(resolve(here, "../../../app/src/lib/friendCue.ts"), friendCueModule(render(SHIPPED, "notify")));
	} else {
		writeFileSync(join(outDir, "metrics.json"), JSON.stringify(metrics, null, 2));
	}
	rmSync(work, { recursive: true, force: true });
	console.log(failures ? `${failures} problem(s)` : "all sounds pass");
	process.exit(failures ? 1 : 0);
}

/** The launcher's friend sound: the notify cue as 16-bit PCM (base64), peak at FRIEND_PEAK_DB, in a TypeScript module. */
function friendCueModule(samples) {
	let peak = 0;
	for (const v of samples) peak = Math.max(peak, Math.abs(v));
	const scale = 32767 / peak;
	const pcm = Buffer.alloc(samples.length * 2);
	for (let i = 0; i < samples.length; i++) pcm.writeInt16LE(Math.max(-32767, Math.min(32767, Math.round(samples[i] * scale))), i * 2);
	const b64 = pcm.toString("base64");
	const lines = [];
	for (let i = 0; i < b64.length; i += 116) lines.push(`  "${b64.slice(i, i + 116)}"`);
	return `// Generated by game-runtime/tools/ui_sounds/make_ui_sounds.mjs: do not edit by hand.
/*
 * Flint's notify sound, the game's ui.notify (a gentle double knock: two short taps on a small hard body), for the
 * launcher's friends: a message, a friend request, a friend online. The same sound a new Friends card makes in game.
 * Mono 16-bit PCM at ${RATE} Hz, full scale here; played peaking at ${FRIEND_PEAK_DB} dBFS (FRIEND_CUE_PEAK_DB).
 */
export const FRIEND_CUE_RATE = ${RATE};
export const FRIEND_CUE_PEAK_DB = ${FRIEND_PEAK_DB};

const PCM_BASE64 =
${lines.join(" +\n")};

let decoded: Float32Array | null = null;

/** The samples in [-1, 1], peaking at FRIEND_CUE_PEAK_DB (decoded once). */
export function friendCue(): Float32Array {
  if (decoded) return decoded;
  const bytes = atob(PCM_BASE64);
  const out = new Float32Array(bytes.length / 2);
  const gain = 10 ** (FRIEND_CUE_PEAK_DB / 20) / 32767;
  for (let i = 0; i < out.length; i++) {
    let v = bytes.charCodeAt(2 * i) | (bytes.charCodeAt(2 * i + 1) << 8);
    if (v >= 0x8000) v -= 0x10000;
    out[i] = v * gain;
  }
  decoded = out;
  return out;
}
`;
}
