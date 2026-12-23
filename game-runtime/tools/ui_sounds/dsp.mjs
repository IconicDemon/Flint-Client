// Small DSP kit for Flint's interface sounds: synthesis pieces (struck taps, glass, filtered air), filters, loudness
// (ITU-R BS.1770 K-weighting) and the checks every sound must pass. Pure Node, no packages. Nothing here plays audio.

export const RATE = 44100;
const TAU = Math.PI * 2;

/** Seeded PRNG (mulberry32): the same seed always makes the same noise, so the sounds are reproducible. */
export function rng(seed) {
	let a = seed >>> 0;
	return () => {
		a = (a + 0x6d2b79f5) >>> 0;
		let t = a;
		t = Math.imul(t ^ (t >>> 15), t | 1);
		t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
		return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
	};
}

/** Raised-cosine 0..1 over x in [0, 1]: the attack and fade shape (no corner, so no click). */
export const rise = (x) => 0.5 - 0.5 * Math.cos(Math.PI * Math.min(1, Math.max(0, x)));

export const db = (v) => 20 * Math.log10(Math.max(1e-12, v));
export const undb = (d) => 10 ** (d / 20);

/** A buffer `seconds` long. */
export const buffer = (seconds) => new Float64Array(Math.max(2, Math.round(seconds * RATE)));

// ---------- filters ----------

/** RBJ biquad coefficients. type: lp, hp, bp, peak, hshelf, lshelf. */
export function biquad(type, f0, q = 0.7071, gainDb = 0, rate = RATE) {
	const w = (TAU * f0) / rate;
	const cw = Math.cos(w), sw = Math.sin(w), alpha = sw / (2 * q), A = 10 ** (gainDb / 40);
	let b0, b1, b2, a0, a1, a2;
	switch (type) {
		case "lp": b0 = (1 - cw) / 2; b1 = 1 - cw; b2 = (1 - cw) / 2; a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha; break;
		case "hp": b0 = (1 + cw) / 2; b1 = -(1 + cw); b2 = (1 + cw) / 2; a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha; break;
		case "bp": b0 = alpha; b1 = 0; b2 = -alpha; a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha; break;
		case "peak": b0 = 1 + alpha * A; b1 = -2 * cw; b2 = 1 - alpha * A; a0 = 1 + alpha / A; a1 = -2 * cw; a2 = 1 - alpha / A; break;
		case "hshelf": {
			const s = 2 * Math.sqrt(A) * alpha;
			b0 = A * ((A + 1) + (A - 1) * cw + s); b1 = -2 * A * ((A - 1) + (A + 1) * cw); b2 = A * ((A + 1) + (A - 1) * cw - s);
			a0 = (A + 1) - (A - 1) * cw + s; a1 = 2 * ((A - 1) - (A + 1) * cw); a2 = (A + 1) - (A - 1) * cw - s;
			break;
		}
		case "lshelf": {
			const s = 2 * Math.sqrt(A) * alpha;
			b0 = A * ((A + 1) - (A - 1) * cw + s); b1 = 2 * A * ((A - 1) - (A + 1) * cw); b2 = A * ((A + 1) - (A - 1) * cw - s);
			a0 = (A + 1) + (A - 1) * cw + s; a1 = -2 * ((A - 1) + (A + 1) * cw); a2 = (A + 1) + (A - 1) * cw - s;
			break;
		}
		default: throw new Error(type);
	}
	return { b0: b0 / a0, b1: b1 / a0, b2: b2 / a0, a1: a1 / a0, a2: a2 / a0 };
}

/** Runs a biquad over `x` in place (direct form I). */
export function filter(x, c) {
	let x1 = 0, x2 = 0, y1 = 0, y2 = 0;
	for (let i = 0; i < x.length; i++) {
		const v = x[i];
		const y = c.b0 * v + c.b1 * x1 + c.b2 * x2 - c.a1 * y1 - c.a2 * y2;
		x2 = x1; x1 = v; y2 = y1; y1 = y;
		x[i] = y;
	}
	return x;
}

/**
 * Zero-delay state-variable filter with a cutoff that moves per sample (fc(i) in Hz): band-pass ("bp", unity peak gain) or
 * low-pass ("lp"). For air and sweeps.
 */
export function svf(x, fc, q = 0.8, mode = "bp") {
	const k = 1 / q;
	let ic1 = 0, ic2 = 0;
	for (let i = 0; i < x.length; i++) {
		const g = Math.tan((Math.PI * Math.min(fc(i), RATE * 0.45)) / RATE);
		const a1 = 1 / (1 + g * (g + k)), a2 = g * a1, a3 = g * a2;
		const v3 = x[i] - ic2;
		const v1 = a1 * ic1 + a2 * v3;
		const v2 = ic2 + a2 * ic1 + a3 * v3;
		ic1 = 2 * v1 - ic1;
		ic2 = 2 * v2 - ic2;
		x[i] = mode === "bp" ? k * v1 : v2;
	}
	return x;
}

// ---------- sound pieces ----------

/**
 * A struck body: damped partials [ratio, level, decayScale] at pitch f, a raised-cosine attack (never clicks), a small pitch
 * settle at the start (the "thock" of a struck body) and an exponential decay.
 */
export function tap(y, t0, f, o = {}) {
	const { amp = 1, tau = 0.02, attack = 0.003, partials = [[1, 1, 1]], drop = 0, dropTau = 0.008 } = o;
	const start = Math.round(t0 * RATE);
	for (const [ratio, level, scale] of partials) {
		const f0 = f * ratio;
		if (f0 >= RATE / 2.6) continue;
		const td = tau * scale;
		let ph = 0;
		for (let i = start; i < y.length; i++) {
			const s = (i - start) / RATE;
			const env = rise(s / attack) * Math.exp(-Math.max(0, s - attack) / td);
			if (s > attack && env < 1e-6) break;
			y[i] += Math.sin(ph) * env * level * amp;
			ph += (TAU * f0 * (1 + drop * Math.exp(-s / dropTau))) / RATE;
		}
	}
	return y;
}

/**
 * Filtered air: white noise through a band-pass whose centre glides from `from` to `to` Hz (exponentially), shaped by a
 * smooth swell that peaks at `peakAt` of its length and falls to exact zero. Soft by construction (no edges).
 */
export function air(y, t0, dur, o = {}) {
	const { amp = 1, from = 600, to = 1800, q = 0.9, peakAt = 0.5, seed = 1, lowpass = 0 } = o;
	const n = Math.round(dur * RATE), start = Math.round(t0 * RATE), r = rng(seed);
	const x = new Float64Array(n);
	for (let i = 0; i < n; i++) x[i] = r() * 2 - 1;
	svf(x, (i) => from * (to / from) ** (i / n), q, "bp");
	svf(x, (i) => from * (to / from) ** (i / n) * 1.6, 0.6, "lp");
	if (lowpass) filter(x, biquad("lp", lowpass, 0.7));
	for (let i = 0; i < n && start + i < y.length; i++) {
		const p = i / n;
		const env = p < peakAt ? rise(p / peakAt) : 1 - rise((p - peakAt) / (1 - peakAt));
		y[start + i] += x[i] * env * amp;
	}
	return y;
}

/** A tiny contact noise: the touch of a finger or mallet, band-limited, a few ms. */
export function touch(y, t0, o = {}) {
	const { amp = 0.3, centre = 2500, q = 1.2, dur = 0.006, seed = 7 } = o;
	const n = Math.round(dur * RATE), start = Math.round(t0 * RATE), r = rng(seed);
	const x = new Float64Array(n + 64);
	for (let i = 0; i < n; i++) x[i] = (r() * 2 - 1) * Math.sin(Math.PI * (i / n)) ** 2;
	filter(x, biquad("bp", centre, q));
	for (let i = 0; i < x.length && start + i < y.length; i++) y[start + i] += x[i] * amp;
	return y;
}

/** Early reflections: a few low-passed, delayed copies (a small room or box), no long tail. */
export function room(y, taps, lowpass = 3000) {
	const wet = Float64Array.from(y);
	filter(wet, biquad("lp", lowpass, 0.7));
	const out = new Float64Array(y.length);
	out.set(y);
	for (const [ms, g] of taps) {
		const d = Math.round((ms / 1000) * RATE);
		for (let i = d; i < y.length; i++) out[i] += wet[i - d] * g;
	}
	return out;
}

/**
 * The finish every sound gets: family tone (low-pass, gentle high-pass), cut where it has died away (-60 dB under its peak
 * envelope), a raised-cosine fade to exact zero, both ends exactly silent.
 */
export function finish(y, o = {}) {
	const { lowpass = 6000, highpass = 70, fade = 0.012, floorDb = -48, maxLen = 0.3 } = o;
	filter(y, biquad("hp", highpass, 0.7071));
	filter(y, biquad("lp", lowpass, 0.7071));
	filter(y, biquad("lp", Math.min(lowpass * 1.8, 16000), 0.7071));
	// envelope (5 ms RMS) to find the end
	let peak = 0;
	for (const v of y) peak = Math.max(peak, Math.abs(v));
	const w = Math.round(0.005 * RATE);
	let end = y.length;
	const floor = peak * undb(floorDb);
	for (let i = y.length - w; i > 0; i -= w) {
		let s = 0;
		for (let j = 0; j < w; j++) s = Math.max(s, Math.abs(y[i + j]));
		if (s > floor) { end = Math.min(y.length, i + w); break; }
	}
	end = Math.min(end + Math.round(fade * RATE * 0.5), y.length, Math.round(maxLen * RATE));
	const out = y.slice(0, end);
	const f = Math.min(out.length - 1, Math.round(fade * RATE));
	for (let j = 0; j < f; j++) out[out.length - f + j] *= 1 - rise(j / (f - 1));
	// the first 1 ms eases in too (a sound that starts mid-cycle would click)
	const a = Math.round(0.001 * RATE);
	for (let j = 0; j < a; j++) out[j] *= rise(j / a);
	out[0] = 0;
	out[out.length - 1] = 0;
	return out;
}

// ---------- loudness and checks ----------

/** ITU-R BS.1770 K-weighting at any rate (coefficients as libebur128 derives them). */
export function kweight(x, rate = RATE) {
	const y = Float64Array.from(x);
	{
		const f0 = 1681.974450955533, G = 3.999843853973347, Q = 0.7071752369554196;
		const K = Math.tan((Math.PI * f0) / rate), Vh = 10 ** (G / 20), Vb = Vh ** 0.4996667741545416;
		const a0 = 1 + K / Q + K * K;
		filter(y, { b0: (Vh + (Vb * K) / Q + K * K) / a0, b1: (2 * (K * K - Vh)) / a0, b2: (Vh - (Vb * K) / Q + K * K) / a0,
			a1: (2 * (K * K - 1)) / a0, a2: (1 - K / Q + K * K) / a0 });
	}
	{
		const f0 = 38.13547087602444, Q = 0.5003270373238773, K = Math.tan((Math.PI * f0) / rate);
		const a0 = 1 + K / Q + K * K;
		filter(y, { b0: 1, b1: -2, b2: 1, a1: (2 * (K * K - 1)) / a0, a2: (1 - K / Q + K * K) / a0 });
	}
	return y;
}

/** Loudest 50 ms of K-weighted signal, in LUFS-like dB (-0.691 + 10 log10 mean square). Short sounds' "momentary" level. */
export function loud50(x, rate = RATE) {
	const k = kweight(x, rate);
	const w = Math.round(0.05 * rate);
	let best = 0, acc = 0;
	for (let i = 0; i < k.length; i++) {
		acc += k[i] * k[i];
		if (i >= w) acc -= k[i - w] * k[i - w];
		best = Math.max(best, acc / w);
	}
	return -0.691 + 10 * Math.log10(Math.max(1e-20, best));
}

/** Magnitude spectrum of x (power, Hann window, zero-padded to a power of two). Returns {freq, power}. */
export function spectrum(x, rate = RATE) {
	let n = 1;
	while (n < x.length) n <<= 1;
	n = Math.max(n, 4096);
	const re = new Float64Array(n), im = new Float64Array(n);
	for (let i = 0; i < x.length; i++) re[i] = x[i];
	fft(re, im);
	const power = new Float64Array(n / 2);
	for (let i = 0; i < n / 2; i++) power[i] = re[i] * re[i] + im[i] * im[i];
	return { binHz: rate / n, power };
}

/** In-place radix-2 FFT. */
export function fft(re, im) {
	const n = re.length;
	for (let i = 1, j = 0; i < n; i++) {
		let bit = n >> 1;
		for (; j & bit; bit >>= 1) j ^= bit;
		j ^= bit;
		if (i < j) { [re[i], re[j]] = [re[j], re[i]]; [im[i], im[j]] = [im[j], im[i]]; }
	}
	for (let len = 2; len <= n; len <<= 1) {
		const ang = -TAU / len, wr = Math.cos(ang), wi = Math.sin(ang);
		for (let i = 0; i < n; i += len) {
			let cr = 1, ci = 0;
			for (let j = 0; j < len / 2; j++) {
				const ar = re[i + j], ai = im[i + j];
				const br = re[i + j + len / 2] * cr - im[i + j + len / 2] * ci;
				const bi = re[i + j + len / 2] * ci + im[i + j + len / 2] * cr;
				re[i + j] = ar + br; im[i + j] = ai + bi;
				re[i + j + len / 2] = ar - br; im[i + j + len / 2] = ai - bi;
				const t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t;
			}
		}
	}
}

/**
 * Everything the brief asks to check, by analysis only: peak, RMS, 50 ms K-weighted loudness, audible length (until the
 * 5 ms envelope stays 40 dB under the peak), spectral centroid, energy share above 6 kHz, and click checks at both ends.
 */
export function measure(x, rate = RATE) {
	let peak = 0, sum = 0;
	for (const v of x) { peak = Math.max(peak, Math.abs(v)); sum += v * v; }
	const w = Math.max(1, Math.round(0.005 * rate));
	const env = [];
	for (let i = 0; i < x.length; i += w) {
		let m = 0;
		for (let j = i; j < Math.min(x.length, i + w); j++) m = Math.max(m, Math.abs(x[j]));
		env.push(m);
	}
	let lastLoud = 0, firstLoud = -1;
	env.forEach((m, i) => {
		if (m > peak * undb(-40)) { lastLoud = i; if (firstLoud < 0) firstLoud = i; }
	});
	const audibleMs = ((lastLoud - Math.max(0, firstLoud) + 1) * w * 1000) / rate;
	// active RMS: over the audible part only
	let s2 = 0, n2 = 0;
	for (let i = Math.max(0, firstLoud) * w; i < Math.min(x.length, (lastLoud + 1) * w); i++) { s2 += x[i] * x[i]; n2++; }
	const { binHz, power } = spectrum(x, rate);
	let tot = 0, cen = 0, hi = 0, sib = 0;
	for (let i = 1; i < power.length; i++) {
		const f = i * binHz;
		tot += power[i]; cen += power[i] * f;
		if (f > 6000) hi += power[i];
		if (f > 3000 && f < 9000) sib += power[i];
	}
	// attack: time from the first sample to 90% of the peak
	let attackMs = 0;
	for (let i = 0; i < x.length; i++) if (Math.abs(x[i]) >= 0.9 * peak) { attackMs = (i * 1000) / rate; break; }
	// onset ramp: from the first sample 60 dB under the peak to the first 6 dB under it. A click reaches full level within a
	// sample or two; a soft attack takes a millisecond or more.
	let on = -1, up = -1;
	for (let i = 0; i < x.length; i++) {
		const a = Math.abs(x[i]);
		if (on < 0 && a > peak * undb(-60)) on = i;
		if (a >= peak * undb(-6)) { up = i; break; }
	}
	const rampMs = ((up - Math.max(0, on)) * 1000) / rate;
	// start jump: the biggest sample-to-sample jump in the first 2 ms, against the biggest anywhere (information only)
	const head = Math.round(0.002 * rate);
	let jumpHead = 0, jumpAll = 0;
	for (let i = 1; i < x.length; i++) {
		const d = Math.abs(x[i] - x[i - 1]);
		jumpAll = Math.max(jumpAll, d);
		if (i < head) jumpHead = Math.max(jumpHead, d);
	}
	// end click: level of the last 3 ms against the peak, and the last sample
	const tail = Math.round(0.003 * rate);
	let tailMax = 0;
	for (let i = x.length - tail; i < x.length; i++) tailMax = Math.max(tailMax, Math.abs(x[i]));
	return {
		lengthMs: +((x.length * 1000) / rate).toFixed(1),
		audibleMs: +audibleMs.toFixed(1),
		peakDb: +db(peak).toFixed(2),
		rmsDb: +db(Math.sqrt(s2 / Math.max(1, n2))).toFixed(2),
		loud50: +loud50(x, rate).toFixed(2),
		centroidHz: Math.round(cen / Math.max(1e-20, tot)),
		above6kDb: +(10 * Math.log10(Math.max(1e-20, hi / tot))).toFixed(1),
		band3to9kDb: +(10 * Math.log10(Math.max(1e-20, sib / tot))).toFixed(1),
		attackMs: +attackMs.toFixed(2),
		rampMs: +rampMs.toFixed(2),
		firstSample: +Math.abs(x[0]).toExponential(1),
		lastSample: +Math.abs(x[x.length - 1]).toExponential(1),
		headJumpDb: +db(jumpHead / Math.max(1e-20, jumpAll)).toFixed(1),
		tailDb: +db(tailMax / Math.max(1e-20, peak)).toFixed(1),
	};
}

/** Pass/fail of the premium rules for one measured sound. */
export function verdict(m, limits) {
	const out = [];
	if (m.rampMs < (limits.minRampMs ?? 1.0)) out.push(`onset ramp ${m.rampMs} ms is too sharp (click)`);
	if (m.tailDb > -40) out.push(`last 3 ms at ${m.tailDb} dB (cut off)`);
	if (m.lastSample > 1e-3 || m.firstSample > 1e-3) out.push("ends not silent");
	if (m.above6kDb > (limits.maxAbove6kDb ?? -20)) out.push(`too much above 6 kHz (${m.above6kDb} dB)`);
	if (m.audibleMs > limits.maxMs) out.push(`audible ${m.audibleMs} ms > ${limits.maxMs}`);
	if (m.peakDb > -3) out.push(`peak ${m.peakDb} dBFS`);
	return out;
}

/** 16-bit mono WAV. */
export function wav(samples, rate = RATE) {
	const data = Buffer.alloc(samples.length * 2);
	for (let i = 0; i < samples.length; i++) data.writeInt16LE(Math.max(-32768, Math.min(32767, Math.round(samples[i] * 32767))), i * 2);
	const h = Buffer.alloc(44);
	h.write("RIFF", 0); h.writeUInt32LE(36 + data.length, 4); h.write("WAVE", 8);
	h.write("fmt ", 12); h.writeUInt32LE(16, 16); h.writeUInt16LE(1, 20); h.writeUInt16LE(1, 22);
	h.writeUInt32LE(rate, 24); h.writeUInt32LE(rate * 2, 28); h.writeUInt16LE(2, 32); h.writeUInt16LE(16, 34);
	h.write("data", 36); h.writeUInt32LE(data.length, 40);
	return Buffer.concat([h, data]);
}
