// Makes the Right Shift menu's four interface sounds (open, close, click, tick) and writes them as Ogg Vorbis into
// src/client/resources/assets/flintclient/sounds/ui/. Dev tool, never shipped; the .ogg files it writes are.
//
//   node tools/ui_sounds/make_ui_sounds.mjs PATH_TO_FFMPEG [--wav DIR]
//
// The sounds come from the launcher's own renderer (app/src/lib/uiSynth.ts, imported directly; Node 23.6+ strips its
// types), so the launcher and the game play the same family: soft felt-mallet taps on a small wooden body, no noise or
// air, no ringing sine. Mono 16-bit 44.1 kHz, rounded attack, fade to true zero, peaks set per cue in uiSynth.ts:
//   open   two taps stepping up a fourth, ~140 ms, peak -18 dBFS
//   close  the same two taps stepping down, ~140 ms, peak -18.5 dBFS
//   click  one soft tap, ~90 ms to silence, peak -18 dBFS
//   tick   a smaller, higher tap for slider steps, ~60 ms, peak -23 dBFS
import { execFileSync } from "node:child_process";
import { mkdirSync, writeFileSync, rmSync, mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const RATE = 44100;
const here = dirname(fileURLToPath(import.meta.url));
const out = resolve(here, "../../src/client/resources/assets/flintclient/sounds/ui");
const { renderCue } = await import(pathToFileURL(resolve(here, "../../../app/src/lib/uiSynth.ts")).href);

function wav(samples) {
	const data = Buffer.alloc(samples.length * 2);
	samples.forEach((v, i) => data.writeInt16LE(Math.max(-32768, Math.min(32767, Math.round(v * 32767))), i * 2));
	const h = Buffer.alloc(44);
	h.write("RIFF", 0); h.writeUInt32LE(36 + data.length, 4); h.write("WAVE", 8);
	h.write("fmt ", 12); h.writeUInt32LE(16, 16); h.writeUInt16LE(1, 20); h.writeUInt16LE(1, 22);
	h.writeUInt32LE(RATE, 24); h.writeUInt32LE(RATE * 2, 28); h.writeUInt16LE(2, 32); h.writeUInt16LE(16, 34);
	h.write("data", 36); h.writeUInt32LE(data.length, 40);
	return Buffer.concat([h, data]);
}

const ffmpeg = process.argv[2];
if (!ffmpeg) {
	console.error("usage: node make_ui_sounds.mjs PATH_TO_FFMPEG [--wav DIR]");
	process.exit(2);
}
const keepWav = process.argv[3] === "--wav" ? process.argv[4] : null;
const work = mkdtempSync(join(tmpdir(), "flint-ui-sounds-"));
mkdirSync(out, { recursive: true });
for (const name of ["open", "close", "click", "tick"]) {
	const file = join(keepWav ?? work, `${name}.wav`);
	if (keepWav) mkdirSync(keepWav, { recursive: true });
	writeFileSync(file, wav(renderCue(name, RATE)));
	// Quality 6 (about 128 kb/s mono): transparent for sounds this short; -map_metadata -1 and bitexact keep the files reproducible.
	execFileSync(ffmpeg, ["-y", "-v", "error", "-i", file, "-c:a", "libvorbis", "-q:a", "6", "-map_metadata", "-1",
		"-fflags", "+bitexact", "-flags:a", "+bitexact", join(out, `${name}.ogg`)]);
	console.log(`${name}.ogg`);
}
rmSync(work, { recursive: true, force: true });
