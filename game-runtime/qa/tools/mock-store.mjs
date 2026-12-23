// Dev-only: a stand-in for the Flint Store's public cosmetics lookup, on this computer, for checking Store capes in a real game
// without the Store, its database or any account. It answers exactly as the Store does (Store src/lib/server/api.ts
// publicCosmetics: {"players": {"<uuid>": {"cape": {cosmetic_id, kind, asset: {id, version, path, sha256, width, height, url,
// animation}}}}}, Cache-Control: public, max-age=60) and serves the cape texture itself.
//
// usage: node qa/tools/mock-store.mjs [--port 8787] [--cape FILE.png] [--only UUID] [--revoke-after SECONDS] [--bad-hash]
//        [--handoff GAME_DIR] [--equip-after SECONDS] [--animated standard|hd|long|region|region-fast] [--bad-strip] [--files DIR]
//        [--region-cape SCALE] [--asset FILE.json] [--switch SECONDS] [--switch-after SECONDS] [--slow-ms MS]
//        [--preview SCALE] [--cdn] [--cdn-fail] [--asset-cache DIR] [--full-poster]
//
// - Listens on 127.0.0.1 only. Point the game at it with -Dflint.store.baseUrl=http://127.0.0.1:8787 (for QA tours:
//   FLINTQA_JVM="-Dflint.store.baseUrl=http://127.0.0.1:8787" node qa/run_qa_windows.mjs ...). A Store on loopback may be
//   asked about offline-mode ids too, so QA's offline identity gets its cape.
// - --cape: the texture (64x32, or a whole multiple); without it, a bright test cape is made here.
// - --only: only that player wears it (UUID,UUID… for only those; default: everyone asked about).
// - --revoke-after: from that many seconds after the first lookup, nobody wears anything (an unequip or a refund); with
//   --handoff, the file is rewritten with a new equipRevision then, as the launcher does when the player takes a cape off.
// - --bad-hash: the answer names a hash that isn't the file's (the game must refuse the texture).
// - --handoff: plays the launcher's part: writes GAME_DIR/.flint-store.json (launcher docs/STORE-INTEGRATION.md, v1) naming this
//   Store, so the game needs no -D flag; with --equip-after, nobody wears anything until that many seconds after the first
//   lookup, then the cape is "equipped" and the file is rewritten with a new equipRevision, as the launcher does.
// - --animated: an animated cape (Store docs/LAUNCHER-API.md "Animated capes"), made here exactly as the Store's own e2e fixtures
//   (Store scripts/e2e-animated-capes.mjs): every frame its own colours and duration, a transparent and a half-transparent unit
//   on the front, PNG strips of floor(2048 / height) frames, the poster frame 0 at the top left of a 64x32-per-unit texture.
//   standard: 10 frames at 16 px per unit (352x272); hd: 8 frames at 32 (704x544, poster halved); long: 120 frames of 100 ms at
//   16 (more than one cape's frame budget: the game keeps them at 8). --bad-strip serves a strip that isn't its hash (the game
//   must keep the poster). hd-detail: 40 frames of 80 ms at 32 px per unit with detail one pixel wide (rings and a grid on
//   the front, which a cape kept at 16 px per unit blurs); hd-detail-long: the same at 96 frames (1.0.8 wore it at 16 px per
//   unit: more than its 96 MiB a cape). --full-poster: the poster at the animation's own scale (2048x1024
//   for 32), not halved to 16.
// - --animated region / region-fast, --region-cape SCALE: the websites' region-coloured cape (Store scripts/e2e-cape-elytra.mjs,
//   regionPixel): front quadrants red, yellow, green, blue with a transparent 2x2 hole at front columns 2-3, rows 5-6; the
//   lining magenta, cyan, orange, purple; every frame turns the hues 45 degrees. region: its 8 frames and durations at 16 px per
//   unit; region-fast: 120 frames in a 4 s loop (about 30 per second, as the Snowfall Cape plays); --region-cape: static.
// - --asset FILE.json: answers with that asset as it is (a real cape's, from the Store's public lookup: its own Supabase
//   addresses), for checking a production cape in game.
// - --switch SECONDS (with --handoff): from the first lookup, every SECONDS the cape worn swaps between the cape and a second
//   test cape (green and white stripes), and the handoff is rewritten with a new equipRevision each time, as the launcher does
//   after an equip: cape switching A → B → A … in a running game (--switch-after: the first switch that many seconds after
//   the first lookup instead; --cape-b FILE.png: the second cape is that file; --switch-on-log FILE TEXT: one switch, once the
//   game's log FILE has TEXT, as a tour step logs it). --slow-ms: the second cape's texture answers that much later
//   (a slow download), so a game that shows nothing while it loads would show it.
// - --preview SCALE (with --animated): the Store's card preview (animation.preview, Store src/lib/cape-animation.ts CapePreview):
//   the same frames at SCALE (4, 8 or 16, below the animation's), its own strips; other players' capes play it in game.
// - --cdn: every file also has a cdn_url (Flint's CDN in production, assets.flintclient.com), here this server's /cdn/ copy of
//   it; --cdn-fail answers 404 there, so the game falls back to the url.
// - --asset-cache DIR (with --handoff): the handoff names DIR as the launcher's shared cache of verified files (assetCacheDir).
// - --models DIR: 3D cosmetics too (the cosmetics contract, website's answer: asset.model). Every subfolder of DIR with an
//   item.json (the dev items' format, see game-runtime cosmetics/DevCosmetics) is worn by every player asked about (--models-for
//   UUID,UUID… for only those), in its kind's slot (wings: back, headwear: head, bodywear: body, aura, pet, shield, gloves:
//   hands); its files are served here with their sha256 and byte counts. --bad-model-hash: the geometry's hash is wrong (the
//   game must refuse those items and draw the rest). --models-no-cape: no cape with them.
// Logs one line per request.
import crypto from "node:crypto";
import fs from "node:fs";
import http from "node:http";
import path from "node:path";
import zlib from "node:zlib";

const args = process.argv.slice(2);
const option = (name, fallback) => {
	const i = args.indexOf(name);
	return i >= 0 && i + 1 < args.length ? args[i + 1] : fallback;
};
const port = Number(option("--port", "8787"));
const only = option("--only", null)?.toLowerCase().split(",");
const revokeAfter = Number(option("--revoke-after", "0"));
const badHash = args.includes("--bad-hash");
const handoffDir = option("--handoff", null);
const assetCache = option("--asset-cache", null);
const previewScale = Number(option("--preview", "0"));
// --files DIR: /test-capes/animated/NAME.png is DIR/NAME.png too (the strips qa/tools/mock-link.mjs --strip-dir wrote).
const filesDir = option("--files", null);
const cdn = args.includes("--cdn");
const cdnFail = args.includes("--cdn-fail");
/** A file's descriptor with its cdn_url beside its url (--cdn): this server's /cdn/ copy. */
const withCdn = (d) => (cdn ? { ...d, cdn_url: d.url.replace(`127.0.0.1:${port}/`, `127.0.0.1:${port}/cdn/`) } : d);
const equipAfter = Number(option("--equip-after", "0"));
let equipped = equipAfter <= 0;

/** The launcher's handoff, written the way it writes it: a new file renamed over the old. */
function writeHandoff(equipRevision) {
	if (!handoffDir) return;
	const base = `http://127.0.0.1:${port}`;
	const json = JSON.stringify({ schema: 1, contractVersion: 1, storeBaseUrl: base, publicCosmeticsUrl: `${base}/api/v1/players/cosmetics/`,
		equipRevision, ...(assetCache ? { assetCacheDir: path.resolve(assetCache) } : {}) }, null, 2);
	const file = path.join(handoffDir, ".flint-store.json");
	fs.writeFileSync(file + ".tmp", json);
	fs.renameSync(file + ".tmp", file);
	console.log(`${new Date().toISOString()} handoff written: equipRevision ${equipRevision}`);
}
writeHandoff(0);

function crc32(buf) {
	let c = ~0;
	for (const b of buf) {
		c ^= b;
		for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
	}
	return ~c >>> 0;
}
function chunk(type, data) {
	const len = Buffer.alloc(4);
	len.writeUInt32BE(data.length);
	const td = Buffer.concat([Buffer.from(type), data]);
	const crc = Buffer.alloc(4);
	crc.writeUInt32BE(crc32(td));
	return Buffer.concat([len, td, crc]);
}
/** Minecraft's cape layout (front x1..10, back x12..21, rows 1..16), in loud stripes so it can't be mistaken for another. */
function testCape(one = [255, 140, 0, 255], two = [20, 20, 160, 255]) {
	const w = 64, h = 32, raw = Buffer.alloc((w * 4 + 1) * h);
	for (let y = 0; y < h; y++) {
		for (let x = 0; x < w; x++) {
			const o = y * (w * 4 + 1) + 1 + x * 4;
			const onCape = x <= 21 && y <= 16;
			const stripe = Math.floor(y / 3) % 2 === 0;
			const rgba = !onCape ? [0, 0, 0, 0] : stripe ? one : two;
			rgba.forEach((v, i) => (raw[o + i] = v));
		}
	}
	const ihdr = Buffer.alloc(13);
	ihdr.writeUInt32BE(w, 0);
	ihdr.writeUInt32BE(h, 4);
	ihdr[8] = 8;
	ihdr[9] = 6;
	return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk("IHDR", ihdr), chunk("IDAT", zlib.deflateSync(raw)),
		chunk("IEND", Buffer.alloc(0))]);
}

/* ---------- animated capes: Store scripts/e2e-animated-capes.mjs, made the same way ---------- */
function encodePng(w, h, rgba) {
	const raw = Buffer.alloc((w * 4 + 1) * h);
	for (let y = 0; y < h; y++) Buffer.from(rgba.buffer, rgba.byteOffset + y * w * 4, w * 4).copy(raw, y * (w * 4 + 1) + 1);
	const ihdr = Buffer.alloc(13);
	ihdr.writeUInt32BE(w, 0);
	ihdr.writeUInt32BE(h, 4);
	ihdr[8] = 8;
	ihdr[9] = 6;
	return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk("IHDR", ihdr), chunk("IDAT", zlib.deflateSync(raw)),
		chunk("IEND", Buffer.alloc(0))]);
}
const framesPerStrip = (height) => Math.max(1, Math.floor(2048 / height));
const hsl = (h, s, l) => {
	const k = (n) => (n + h / 30) % 12, a = s * Math.min(l, 1 - l);
	return [0, 8, 4].map((n) => Math.round(255 * (l - a * Math.max(-1, Math.min(k(n) - 3, 9 - k(n), 1)))));
};
function unitColor(i, n, ux, uy) {
	if (uy === 0) return ux >= 1 && ux <= 10 ? [180, 180, 180, 255] : ux >= 11 && ux <= 20 ? [90, 90, 90, 255] : [0, 0, 0, 0];
	if (ux === 0) return [120, 120, 120, 255];
	if (ux === 11) return [140, 140, 140, 255];
	if (ux >= 12) return [...hsl((i * 360) / n + 180, 0.6, 0.35), 255];
	if (ux === 5 && uy === 8) return [0, 0, 0, 0];
	if (ux === 6 && uy === 8) return [255, 255, 255, 128];
	return [...hsl((i * 360) / n, 0.85, 0.5), 255];
}
function syntheticFrame(i, n, scale) {
	const w = 22 * scale, h = 17 * scale, px = new Uint8Array(w * h * 4);
	for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) px.set(unitColor(i, n, Math.floor(x / scale), Math.floor(y / scale)), (y * w + x) * 4);
	return px;
}
/* ---------- the websites' region-coloured cape: Store scripts/e2e-cape-elytra.mjs, regionPixel, the same colours ---------- */
const hsv = (h, sat = 0.85, v = 0.95) => { const f = (n) => { const k = (n + h / 60) % 6; return Math.round(255 * v * (1 - sat * Math.max(0, Math.min(k, 4 - k, 1)))); }; return [f(5), f(3), f(1), 255]; };
const REGION_FRONT = { TL: 0, TR: 55, BL: 125, BR: 228 };
const REGION_BACK = { TL: 300, TR: 180, BL: 30, BR: 262 };
const quadrant = (c, r) => (r < 8 ? (c < 5 ? "TL" : "TR") : c < 5 ? "BL" : "BR");
function regionPixel(ax, ay, k = 0) {
	const x = Math.floor(ax), y = Math.floor(ay), turn = (h) => hsv((h + 45 * k) % 360);
	if (x >= 22 || y >= 17) return [0, 0, 0, 0];
	if (y >= 1 && x >= 1 && x < 11) { const c = x - 1, r = y - 1; return c >= 2 && c < 4 && r >= 5 && r < 7 ? [0, 0, 0, 0] : turn(REGION_FRONT[quadrant(c, r)]); }
	if (y >= 1 && x >= 12) return turn(REGION_BACK[quadrant(x - 12, y - 1)]);
	return [245, 245, 245, 255];
}
function regionFrame(i, n, scale) {
	const w = 22 * scale, h = 17 * scale, px = new Uint8Array(w * h * 4);
	for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) px.set(regionPixel(x / scale, y / scale, i), (y * w + x) * 4);
	return px;
}
/* ---------- an HD cape with detail finer than a unit (--animated hd-detail): rings and a grid one pixel wide at 32 px per unit ---------- */
function detailFrame(i, n, scale) {
	const w = 22 * scale, h = 17 * scale, px = new Uint8Array(w * h * 4), cx = 6 * scale, cy = 9 * scale;
	for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
		const ux = Math.floor(x / scale), uy = Math.floor(y / scale);
		let c;
		if (uy === 0) c = ux >= 1 && ux <= 20 ? [70, 70, 70, 255] : [0, 0, 0, 0];
		else if (ux === 0 || ux === 11 || ux >= 21) c = [90, 90, 90, 255];
		else if (ux >= 12) c = [...hsl(220 + (i * 90) / n, 0.5, 0.3), 255];
		else {
			const d = Math.hypot(x - cx, y - cy);
			c = Math.floor(d + i * 4) % 4 === 0 ? [15, 15, 25, 255] : x % 8 === 0 || y % 8 === 0 ? [245, 245, 245, 255]
				: [...hsl(300 + d * 1.5 + (i * 360) / n, 0.85, 0.55), 255];
		}
		px.set(c, (y * w + x) * 4);
	}
	return px;
}
const ANIMATIONS = {
	"hd-detail": { scale: 32, durations: Array(40).fill(80), frame: detailFrame },
	// bug 8 (1.0.9): a long HD animation (96 frames at 32: past 1.0.8's 96 MiB a cape, which wore it at 16 px per unit).
	"hd-detail-long": { scale: 32, durations: Array(96).fill(80), frame: detailFrame },
	region: { scale: 16, durations: [120, 60, 180, 90, 150, 240, 75, 105], frame: regionFrame },
	'region-fast': { scale: 16, durations: Array.from({ length: 120 }, (_, i) => (i % 3 === 0 ? 34 : 33)), frame: regionFrame },
	standard: { scale: 16, durations: [40, 80, 120, 60, 260, 50, 90, 150, 70, 110] },
	hd: { scale: 32, durations: [60, 120, 90, 150, 45, 260, 80, 100] },
	long: { scale: 16, durations: Array(120).fill(100) },
};
const animatedName = option("--animated", null);
// --webp ENCODER (with --animated): each strip also as the Store's lossless WebP copy (animation.webp, Backend 8150), made with
// the Store's own encoder (Backend scripts/release/webp-lossless.mjs, given by path): the same pixels, a smaller file.
const webpEncoder = option("--webp", null);
const webpLib = webpEncoder ? await import("file:///" + path.resolve(webpEncoder).replace(/\\/g, "/")) : null;
const webpStrips = [], webpPreviewStrips = [];
function webpCopy(w, h, px, count, into) {
	const file = Buffer.from(webpLib.encodeWebpLossless(w, h, px, { frameHeight: h / count }));
	const hash = crypto.createHash("sha256").update(file).digest("hex");
	files.set(`/test-capes/animated/${hash}.webp`, file);
	into.push(withCdn({ path: `animated/${hash}.webp`, sha256: hash, bytes: file.length, frames: count, url: `http://127.0.0.1:${port}/test-capes/animated/${hash}.webp` }));
}
const badStrip = args.includes("--bad-strip");
const files = new Map(); // path on this server -> PNG bytes
let animation = null;
let animatedPoster = null;
if (animatedName) {
	const spec = ANIMATIONS[animatedName];
	if (!spec) throw new Error("--animated standard|hd|hd-detail|hd-detail-long|long|region|region-fast");
	const { scale, durations } = spec, n = durations.length, w = 22 * scale, h = 17 * scale, per = framesPerStrip(h);
	const strips = [];
	for (let first = 0; first < n; first += per) {
		const count = Math.min(per, n - first), px = new Uint8Array(w * h * count * 4);
		for (let k = 0; k < count; k++) px.set((spec.frame ?? syntheticFrame)(first + k, n, scale), k * w * h * 4);
		const strip = encodePng(w, h * count, px), hash = crypto.createHash("sha256").update(strip).digest("hex");
		files.set(`/test-capes/animated/${hash}.png`, badStrip && first > 0 ? Buffer.concat([strip.subarray(0, strip.length - 1), Buffer.from([0])]) : strip);
		strips.push(withCdn({ path: `animated/${hash}.png`, sha256: hash, bytes: strip.length, frames: count, url: `http://127.0.0.1:${port}/test-capes/animated/${hash}.png` }));
		if (webpLib) webpCopy(w, h * count, px, count, webpStrips);
	}
	let preview;
	if (previewScale) {
		const pw = 22 * previewScale, ph = 17 * previewScale, pper = framesPerStrip(ph), pstrips = [];
		for (let first = 0; first < n; first += pper) {
			const count = Math.min(pper, n - first), px = new Uint8Array(pw * ph * count * 4);
			for (let k = 0; k < count; k++) px.set((spec.frame ?? syntheticFrame)(first + k, n, previewScale), k * pw * ph * 4);
			const strip = encodePng(pw, ph * count, px), hash = crypto.createHash("sha256").update(strip).digest("hex");
			files.set(`/test-capes/animated/${hash}.png`, strip);
			pstrips.push(withCdn({ path: `animated/${hash}.png`, sha256: hash, bytes: strip.length, frames: count, url: `http://127.0.0.1:${port}/test-capes/animated/${hash}.png` }));
			if (webpLib) webpCopy(pw, ph * count, px, count, webpPreviewStrips);
		}
		preview = { scale: previewScale, width: pw, height: ph, frames_per_strip: pper, strips: pstrips };
		console.log(`preview at ${previewScale}: ${pstrips.map((s) => s.sha256.slice(0, 12) + " " + s.bytes + " B").join(", ")}; full: ${strips.map((s) => s.sha256.slice(0, 12) + " " + s.bytes + " B").join(", ")}`);
	}
	const s = args.includes("--full-poster") ? scale : Math.min(scale, 16), step = scale / s, pw = 64 * s, ph = 32 * s, frame0 = (spec.frame ?? syntheticFrame)(0, n, scale), poster = new Uint8Array(pw * ph * 4);
	for (let y = 0; y < 17 * s; y++) for (let x = 0; x < 22 * s; x++) {
		const o = (y * step * w + x * step) * 4;
		poster.set(frame0.subarray(o, o + 4), (y * pw + x) * 4);
	}
	animatedPoster = encodePng(pw, ph, poster);
	animation = { v: 1, layout: "cape-atlas-22x17", width: w, height: h, scale, frame_count: n, durations_ms: durations,
		duration_ms: durations.reduce((a, d) => a + d, 0), frames_per_strip: per, strips,
			source: { format: "webp", sha256: crypto.createHash("sha256").update(animatedName).digest("hex"), bytes: 4096 }, ...(preview ? { preview } : {}),
		...(webpLib ? { webp: { strips: webpStrips, ...(preview ? { preview: { strips: webpPreviewStrips } } : {}) } } : {}) };
	if (webpLib) {
		const sum = (l) => l.reduce((a, x) => a + x.bytes, 0);
		console.log(`webp copies: ${sum(webpStrips)} B for ${sum(strips)} B of PNG strips (${Math.round(100 - 100 * sum(webpStrips) / sum(strips))}% smaller)`);
	}
}

const capeFile = option("--cape", null);
const regionScale = Number(option("--region-cape", 0));
const regionCape = regionScale ? (() => { const w = 64 * regionScale, h = 32 * regionScale, px = new Uint8Array(w * h * 4);
	for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) px.set(regionPixel(x / regionScale, y / regionScale), (y * w + x) * 4);
	return encodePng(w, h, px); })() : null;
const assetFile = option("--asset", null);
const realAsset = assetFile ? JSON.parse(fs.readFileSync(assetFile, "utf8")) : null;
const png = animatedPoster ?? regionCape ?? (capeFile ? fs.readFileSync(capeFile) : testCape());
const width = png.readUInt32BE(16), height = png.readUInt32BE(20);
const sha256 = badHash ? "0".repeat(64) : crypto.createHash("sha256").update(png).digest("hex");
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
let firstLookup = 0;
let requests = 0;
const switchEvery = Number(option("--switch", "0"));
const slowMs = Number(option("--slow-ms", "0"));
const switchAfter = Number(option("--switch-after", "0"));
// --switch-on-log FILE TEXT (with --handoff): one switch to the second cape once the game's log FILE has TEXT.
const switchOnLog = args.includes("--switch-on-log") ? [args[args.indexOf("--switch-on-log") + 1], args[args.indexOf("--switch-on-log") + 2]] : null;
// --cape-b FILE.png: the second cape --switch swaps to (default: green and white stripes).
const capeBFile = option("--cape-b", null);
const pngB = capeBFile ? fs.readFileSync(capeBFile) : testCape([40, 200, 60, 255], [240, 240, 240, 255]);
const widthB = pngB.readUInt32BE(16), heightB = pngB.readUInt32BE(20);
const sha256B = crypto.createHash("sha256").update(pngB).digest("hex");
let wornB = false;

/* ---------- 3D cosmetics (--models) ---------- */
const SLOTS = { wings: "back", headwear: "head", bodywear: "body", aura: "aura", pet: "pet", shield: "shield", gloves: "hands" };
const modelsDir = option("--models", null);
const modelsFor = option("--models-for", null)?.toLowerCase().split(",");
const badModelHash = args.includes("--bad-model-hash");
const models = {};
if (modelsDir) {
	for (const name of fs.readdirSync(modelsDir).sort()) {
		const dir = path.join(modelsDir, name);
		const itemFile = path.join(dir, "item.json");
		if (!fs.existsSync(itemFile)) continue;
		const item = JSON.parse(fs.readFileSync(itemFile, "utf8"));
		const slot = SLOTS[item.kind];
		if (!slot || models[slot]) continue;
		const ref = (suffix) => {
			const f = fs.readdirSync(dir).find((n) => n.endsWith(suffix));
			if (!f) return null;
			const bytes = fs.readFileSync(path.join(dir, f));
			const at = "/test-models/" + encodeURIComponent(name) + "/" + encodeURIComponent(f);
			files.set(at, bytes);
			return { path: at.slice(1), sha256: crypto.createHash("sha256").update(bytes).digest("hex"), bytes: bytes.length, url: "http://127.0.0.1:" + port + at };
		};
		const geometry = ref(".geo.json");
		if (geometry && badModelHash) geometry.sha256 = "0".repeat(64);
		const texture = ref(".png");
		if (texture) { const b = files.get("/" + texture.path); texture.width = b.readUInt32BE(16); texture.height = b.readUInt32BE(20); }
		const hex = crypto.createHash("md5").update(name).digest("hex");
		models[slot] = { cosmetic_id: hex.slice(0, 8) + "-" + hex.slice(8, 12) + "-4" + hex.slice(13, 16) + "-8" + hex.slice(17, 20) + "-" + hex.slice(20, 32),
			kind: item.kind, asset: { model: { geometry, texture, animation: ref(".animation.json"), thumbnail: null,
				texture_frames: item.texture_frames ?? null, frame_ms: item.frame_ms ?? null,
				attach: { anchor: item.attach?.anchor ?? null, side: item.attach?.side ?? null }, hides_cape: !!item.hides_cape } } };
	}
	console.log("3D cosmetics: " + Object.entries(models).map(([slot, m]) => slot + "=" + m.kind).join(", "));
}

http.createServer((req, res) => {
	const url = new URL(req.url, `http://127.0.0.1:${port}`);
	const send = (status, body, headers = {}) => {
		res.writeHead(status, headers);
		res.end(body);
	};
	if (req.method === "GET" && url.pathname === "/api/v1/players/cosmetics/") {
		requests++;
		if (!firstLookup) {
			firstLookup = Date.now();
			if (revokeAfter > 0) setTimeout(() => writeHandoff(Date.now()), revokeAfter * 1000);
			const swap = () => {
				wornB = !wornB;
				console.log(`${new Date().toISOString()} switch: now wearing ${wornB ? "B (green)" : "A"}`);
				writeHandoff(Date.now());
			};
			if (switchOnLog) {
				// --switch-on-log FILE TEXT: once, when the game's log has TEXT (a tour step done), whatever the machine's speed.
				const [logFile, text] = switchOnLog;
				const poll = setInterval(() => {
					let log = "";
					try {
						log = fs.readFileSync(logFile, "utf8");
					} catch {
						return;
					}
					if (!log.includes(text)) return;
					clearInterval(poll);
					swap();
				}, 500);
			} else if (switchEvery > 0) setTimeout(() => {
				swap();
				setInterval(swap, switchEvery * 1000);
			}, (switchAfter || switchEvery) * 1000);
			if (!equipped) {
				setTimeout(() => {
					equipped = true;
					writeHandoff(Date.now());
				}, equipAfter * 1000);
			}
		}
		const revoked = revokeAfter > 0 && Date.now() - firstLookup >= revokeAfter * 1000;
		const uuids = (url.searchParams.get("uuids") ?? "").split(",").map((s) => s.trim().toLowerCase()).filter((s) => UUID.test(s)).slice(0, 100);
		const players = {};
		for (const id of uuids) {
			if (revoked || !equipped || (only && !only.includes(id))) continue;
			if (realAsset) { players[id] = { ...(modelsDir && (!modelsFor || modelsFor.includes(id)) ? models : {}), cape: { cosmetic_id: "11111111-2222-4333-8444-555555555556", kind: "cape", asset: realAsset } }; continue; }
			if (wornB) { players[id] = { cape: { cosmetic_id: "11111111-2222-4333-8444-555555555557", kind: "cape", asset: {
				id: "6f9619ff-8b86-4d01-b42d-00cf4fc96500", version: 1, path: "/test-capes/qa-cape-b.png", sha256: sha256B, width: widthB, height: heightB,
				url: `http://127.0.0.1:${port}/test-capes/qa-cape-b.png` } } }; continue; }
			if (modelsDir && (!modelsFor || modelsFor.includes(id))) {
				players[id] = { ...models };
				if (args.includes("--models-no-cape")) continue;
			}
			players[id] = { ...(players[id] ?? {}), cape: { cosmetic_id: "11111111-2222-4333-8444-555555555555", kind: "cape", asset: withCdn({
				id: "6f9619ff-8b86-4d01-b42d-00cf4fc964ff", version: 1, path: "/test-capes/qa-cape.png", sha256, width, height,
				url: `http://127.0.0.1:${port}/test-capes/qa-cape.png`, animation }) } };
		}
		console.log(`${new Date().toISOString()} lookup #${requests}: ${uuids.length} asked, ${Object.keys(players).length} wearing${revoked ? " (revoked)" : ""}`);
		return send(200, JSON.stringify({ players }), { "Content-Type": "application/json", "Cache-Control": "public, max-age=60" });
	}
		if (req.method === "GET" && url.pathname.startsWith("/cdn/")) {
			const real = url.pathname.slice(4);
			const body = real === "/test-capes/qa-cape.png" ? png : files.get(real);
			if (cdnFail || !body) {
				console.log(`${new Date().toISOString()} cdn 404 ${real.slice(-20)}`);
				return send(404, "", {});
			}
			console.log(`${new Date().toISOString()} cdn ${real.slice(-20)} (${body.length} bytes)`);
			return send(200, body, { "Content-Type": "image/png" });
		}
		if (req.method === "GET" && url.pathname === "/test-capes/qa-cape.png") {
		console.log(`${new Date().toISOString()} texture ${width}x${height} (${png.length} bytes)`);
		return send(200, png, { "Content-Type": "image/png", "Cache-Control": "public, max-age=31536000, immutable" });
	}
	if (req.method === "GET" && url.pathname === "/test-capes/qa-cape-b.png") {
		console.log(`${new Date().toISOString()} texture B (${pngB.length} bytes)${slowMs ? `, answered in ${slowMs} ms` : ""}`);
		return void setTimeout(() => send(200, pngB, { "Content-Type": "image/png", "Cache-Control": "public, max-age=31536000, immutable" }), slowMs);
	}
	const fromDir = filesDir && req.method === "GET" && /^\/test-capes\/animated\/[0-9a-f]{64}\.png$/.test(url.pathname)
		? path.join(filesDir, url.pathname.slice("/test-capes/animated/".length)) : null;
	if (fromDir && fs.existsSync(fromDir)) {
		const strip = fs.readFileSync(fromDir);
		console.log(`${new Date().toISOString()} strip (files) ${url.pathname.slice(-40)} (${strip.length} bytes)`);
		return send(200, strip, { "Content-Type": "image/png", "Cache-Control": "public, max-age=31536000, immutable" });
	}
	if (req.method === "GET" && files.has(url.pathname)) {
		const strip = files.get(url.pathname);
		console.log(`${new Date().toISOString()} ${url.pathname.startsWith("/test-models/") ? "model file" : "strip"} ${url.pathname.slice(-40)} (${strip.length} bytes)`);
		return send(200, strip, { "Content-Type": url.pathname.endsWith(".webp") ? "image/webp" : "image/png", "Cache-Control": "public, max-age=31536000, immutable" });
	}
	console.log(`${new Date().toISOString()} 404 ${req.method} ${url.pathname}`);
	send(404, JSON.stringify({ error: "not_found" }), { "Content-Type": "application/json" });
}).listen(port, "127.0.0.1", () => console.log(`mock Store on http://127.0.0.1:${port} (cape ${width}x${height}, sha256 ${sha256.slice(0, 12)}…${animation ? `, animated: ${animation.frame_count} frames in ${animation.strips.length} strips` : ""})`));
