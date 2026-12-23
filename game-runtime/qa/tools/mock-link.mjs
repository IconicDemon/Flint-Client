// Dev-only: a stand-in for the Flint app's game link (app/src-tauri/src/gamelink.rs) on this computer, for checking Flint's main
// menu features in a real game without the launcher, a Store session or an account: Discover (partners, partnerArt, partnerJoin),
// the showcase (showcase, showcaseArt), the "Join our Discord" card and Friends settings (community, rewardArt, discordLink,
// friends, friendsAction). Every answer has exactly the shape the launcher's Rust code sends (its game views: partners/game.rs,
// store/community_game.rs, showcase.rs, social/game.rs); the pictures are drawn here (blocky partner scenes, 16:9 slides with
// block letters, a Discord-member cape), as PNGs.
//
// usage: node qa/tools/mock-link.mjs [--port 18791] [--joined] [--no-showcase] [--no-partners] [--no-community] [--old-friends]
//        [--join ADDRESS] [--log FILE] [--theme NAME] [--theme-file FILE]
//
// - Listens on 127.0.0.1 only and prints the two variables a game needs (FLINT_LAUNCHER_LINK, FLINT_LAUNCHER_LINK_SECRET); the
//   QA runner passes its environment to the game, so: set both, then `node qa/run_qa_windows.mjs ...`.
// - --joined: the player's Discord account is linked and in Flint's server (the card's calm state, Friends' Linked row).
// - --no-showcase / --no-partners / --no-community: that feature answers nothing (an empty feed): its parts mustn't show.
// - --old-friends: Friends' "me" without lastSeen and gifts (a Friends service before they existed): those two settings hide.
// - --join ADDRESS: what partnerJoin answers (default 127.0.0.1:25599, ~/FlintQA/server's test server).
// - --wardrobe: the Store has items of every kind for the player (cosmetics, equip, emotes, cosmeticArt: store/game.rs's shape plus
//   cosmetics v2's kinds, shop, emote wheel and prices) and the skin changer answers (skinsList, skinAdd, skinArt, skinApply,
//   skinRemove: skin_library.rs's shape). Skins are made here: a username of Notch, jeb_, Dinnerbone, Alex or Steve resolves, any
//   other is "No Minecraft player is called …"; an https address ending in .png gives a skin (one with "big" in it a 128×128
//   picture, refused as Mojang's rules say). skinApply only records the ask: nothing is ever sent to Minecraft.
//   --wardrobe-empty: the Store answers, but the player owns nothing (every category's empty state).
//   --wardrobe-many: as --wardrobe, with 500 capes (a big collection, for the grid's speed).
//   --hd-anim (with --strip-dir): "Forsaken HD" (owned, worn) and "Crimson Bloom HD" (for sale), 40 frames at 32 px per unit, posters 2048x1024.
//   --worn-pet: the player wears its pet ("Lopsided Lynx", its picture padded unevenly), for the pet beside the preview player.
//   --many: the in-game Store at scale: 200 more items for sale (capes at 64x32 up to 2048x1024, and every other kind) and
//   12 partners, the first ("Megastore") selling all 200 (a storefront of 200 items), the others ten each.
//   Animated capes (--strip-dir DIR --store-port PORT): an owned "Aurora Flux" (16 frames) and a locked "Monarch's Cape" (12),
//   their manifests as the Store writes them (cape-atlas-22x17, frames_per_strip, durations_ms, strips with sha256 and bytes),
//   the strips written to DIR for qa/tools/mock-store.mjs --files DIR to serve (http://127.0.0.1:PORT/test-capes/animated/...),
//   their posters (frame 0 at the top left of a 64x32-per-unit texture) as cosmeticArt. Locked items carry the 1.0.5 game-link
//   prices (priceMinor + currency beside priceCoins, as store/game.rs's GameShopItem): money and Merit, Merit only, money only.
//   Badges (gamelink's badges and badgeSet, the website's /me badges): with --wardrobe the player owns ["default","staff"] and
//   wears "staff"; badgeSet takes one of them (refusals worded as the launcher words invalid_tag and not_owned). Without a
//   wardrobe flag, badges answers {badges: null, badge: null} (a Store without badges: the game's own marks).
// - --real-catalog DIR: the production Store's catalog instead (DIR from FlintQA scripts/r8-game-cos/fetch-catalog.mjs: its
//   catalog.json and files/<sha256>, read-only public copies), in exactly the shape the launcher hands a game (store/game.rs
//   GameItem/GameShopItem: animation manifests as anim::manifest writes them, models without addresses; cosmeticArt the item's
//   texture, modelFile its files). Owned and worn: --real-own "Name,Name" (default: the pet and Crimson Bloom), the first cape
//   and the pet of them worn. Strips come from the Store's own hosts (the game downloads them itself). The Store's home features
//   --real-hero "Name,Name" (default: the first three animated capes for sale), and its partners are the items' real creators,
//   with the Store's names, bios, links, avatars and banners when --real-creators DIR (default DIR/../creators, from FlintQA
//   scripts/ui-store/fetch-creators.mjs) has them; storeArt answers those pictures as the app does (PNG {png,type,data}, JPEG).
// - --owned-badges "tag,tag": the badges the player owns with --wardrobe (default "default,staff"; the last one worn).
// - --typing-file FILE: while FILE exists, Friends says Alex is typing to the player (social/game.rs's `typing`); a tour writes
//   and deletes it. A chat the game opens has a few messages (social/game.rs's `chat`).
// - --theme NAME: the app's theme `theme` answers (default ember); --theme-file FILE: read from FILE at each request instead (a
//   tour changes "the app's" theme mid-game by writing it), and what `setTheme` writes.
// - --font NAME: the app's font (Settings › Appearance › Font) `theme` answers with it (default, minecraft, grotesk; none by default:
//   an older app); --font-file FILE: read from FILE at each request instead (a tour switches the font mid-game).
// - --emote-room NAME --emote-accounts FILE [--emote-store URL]: the emote room (launcher social/emote_room.rs) for real, as
//   account NAME of FILE ([{username, uuid, friends_token, …}], the website's local demo accounts): emoteRoom opens the
//   Store's room (default ws://[::1]:3200) for the server the game joined, with that account's Friends token; emoteSend and
//   emoteEvents go through it as the launcher's do. cosmetics lists the account's Demo Wave on the wheel, with its model;
//   modelFile gives its animation (--emote-file FILE, checked against --emote-sha256 when given).
// - --accounts-demo: Flint's accounts (the main menu's account card, design 52): the player (FLINTQA_UUID's default, Microsoft),
//   DemonAlt (Microsoft) and IconicPractice (offline); showAccounts answers as the app does (nothing to say).
// Logs one line per request (op and its fields, never the secret).
import crypto from "node:crypto";
import fs from "node:fs";
import net from "node:net";
import zlib from "node:zlib";

const args = process.argv.slice(2);
const option = (name, fallback) => {
	const i = args.indexOf(name);
	return i >= 0 && i + 1 < args.length ? args[i + 1] : fallback;
};
const flag = (name) => args.includes(name);
const port = Number(option("--port", "18791"));
const joined = flag("--joined");
const joinAddress = option("--join", "127.0.0.1:25599");
const logFile = option("--log", null);
const themeFile = option("--theme-file", null);
let theme = option("--theme", "ember");
const THEMES = ["ember", "icecream", "moss", "bloodstone", "raspberry", "dusk", "aurora"];
const fontFile = option("--font-file", null);
const fontDefault = option("--font", null);
const appFont = () => {
	if (fontFile) {
		try {
			const read = fs.readFileSync(fontFile, "utf8").trim();
			if (read === "default" || read === "minecraft" || read === "grotesk") return read;
		} catch {
			// No file yet: the --font default.
		}
	}
	return fontDefault;
};
const appTheme = () => {
	if (themeFile) {
		try {
			const read = fs.readFileSync(themeFile, "utf8").trim();
			if (THEMES.includes(read)) return read;
		} catch {
			// No file yet: the --theme default.
		}
	}
	return theme;
};
const secret = crypto.randomBytes(32).toString("hex");

function log(line) {
	const text = `${new Date().toISOString()} ${line}`;
	console.log(text);
	if (logFile) fs.appendFileSync(logFile, text + "\n");
}

// ---------- PNG ----------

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
function png(w, h, px) {
	const raw = Buffer.alloc((w * 4 + 1) * h);
	for (let y = 0; y < h; y++) Buffer.from(px.buffer, y * w * 4, w * 4).copy(raw, y * (w * 4 + 1) + 1);
	const ihdr = Buffer.alloc(13);
	ihdr.writeUInt32BE(w, 0);
	ihdr.writeUInt32BE(h, 4);
	ihdr[8] = 8;
	ihdr[9] = 6;
	return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk("IHDR", ihdr), chunk("IDAT", zlib.deflateSync(raw)), chunk("IEND", Buffer.alloc(0))]);
}

// ---------- drawing ----------

const hsl = (h, s, l) => {
	h = ((h % 360) + 360) % 360;
	const k = (n) => (n + h / 30) % 12, a = s * Math.min(l, 1 - l);
	return [0, 8, 4].map((n) => Math.round(255 * (l - a * Math.max(-1, Math.min(k(n) - 3, 9 - k(n), 1)))));
};
function random(seed) {
	let h = 2166136261;
	for (const c of seed) h = Math.imul(h ^ c.charCodeAt(0), 16777619);
	return () => {
		h = Math.imul(h ^ (h >>> 15), 2246822507);
		h = Math.imul(h ^ (h >>> 13), 3266489909);
		return ((h ^= h >>> 16) >>> 0) / 4294967296;
	};
}
function canvas(w, h) {
	const px = new Uint8Array(w * h * 4);
	const put = (x, y, [r, g, b], a = 1) => {
		if (x < 0 || y < 0 || x >= w || y >= h) return;
		const o = (y * w + x) * 4;
		px[o] = Math.round(px[o] * (1 - a) + r * a);
		px[o + 1] = Math.round(px[o + 1] * (1 - a) + g * a);
		px[o + 2] = Math.round(px[o + 2] * (1 - a) + b * a);
		px[o + 3] = 255;
	};
	const rect = (x0, y0, rw, rh, c, a = 1) => {
		for (let y = Math.max(0, y0); y < Math.min(h, y0 + rh); y++) for (let x = Math.max(0, x0); x < Math.min(w, x0 + rw); x++) put(x, y, c, a);
	};
	return { w, h, px, put, rect };
}
/** A blocky Minecraft-ish scene: a sky in the listing's hue, a square sun with a glow, stepped ridges, stars at night. */
function scene(seed, hue, w, h, night) {
	const c = canvas(w, h);
	const rand = random(seed);
	for (let y = 0; y < h; y++) {
		const t = y / h;
		const col = hsl(hue + 200 * (1 - t), 0.45 + t * 0.15, night ? 0.05 + t * 0.2 : 0.1 + t * 0.32);
		c.rect(0, y, w, 1, col);
	}
	if (night) for (let i = 0; i < 90; i++) c.rect(Math.floor(rand() * w), Math.floor(rand() * h * 0.5), 3, 3, [255, 255, 255], 0.3 + rand() * 0.6);
	const gx = Math.floor(w * (0.6 + rand() * 0.25)), gy = Math.floor(h * 0.3);
	const glowR = h * 0.55, glow = hsl(hue + 25, 0.9, 0.62);
	for (let y = Math.max(0, Math.floor(gy - glowR)); y < Math.min(h, gy + glowR); y++) for (let x = Math.max(0, Math.floor(gx - glowR)); x < Math.min(w, gx + glowR); x++) {
		const d = Math.hypot(x - gx, y - gy) / glowR;
		if (d < 1) c.put(x, y, glow, 0.55 * (1 - d) * (1 - d));
	}
	const sun = Math.floor(h * 0.09);
	c.rect(gx - sun, gy - sun, 2 * sun, 2 * sun, hsl(hue + 35, 1, night ? 0.9 : 0.8));
	for (let layer = 0; layer < 3; layer++) {
		const cell = Math.floor(h / 22) * (layer + 1);
		let y = h * (0.52 + layer * 0.13);
		const amp = h * 0.1 * (1 - layer * 0.2);
		const col = hsl(hue + 200 - layer * 10, 0.3 - layer * 0.05, Math.max(0.04, 0.16 - layer * 0.05));
		for (let x = 0; x < w; x += cell) {
			y += (rand() - 0.5) * amp * 0.6;
			y = Math.max(h * (0.52 + layer * 0.13) - amp, Math.min(h * (0.52 + layer * 0.13) + amp, y));
			const top = Math.round(y / (cell / 2)) * (cell / 2);
			c.rect(x, top, cell, h - top, col, 0.85 + layer * 0.05);
		}
	}
	for (let y = Math.floor(h * 0.55); y < h; y++) c.rect(0, y, w, 1, [0, 0, 0], ((y - h * 0.55) / (h * 0.45)) * 0.35);
	return c;
}
// A 5×7 block font for the slides' headlines.
const FONT = {
	A: "01110 10001 10001 11111 10001 10001 10001", B: "11110 10001 11110 10001 10001 10001 11110", C: "01111 10000 10000 10000 10000 10000 01111",
	D: "11110 10001 10001 10001 10001 10001 11110", E: "11111 10000 11110 10000 10000 10000 11111", F: "11111 10000 11110 10000 10000 10000 10000",
	G: "01111 10000 10000 10111 10001 10001 01111", H: "10001 10001 11111 10001 10001 10001 10001", I: "11111 00100 00100 00100 00100 00100 11111",
	J: "00111 00010 00010 00010 00010 10010 01100", K: "10001 10010 11100 10010 10001 10001 10001", L: "10000 10000 10000 10000 10000 10000 11111",
	M: "10001 11011 10101 10001 10001 10001 10001", N: "10001 11001 10101 10011 10001 10001 10001", O: "01110 10001 10001 10001 10001 10001 01110",
	P: "11110 10001 10001 11110 10000 10000 10000", R: "11110 10001 10001 11110 10010 10001 10001", S: "01111 10000 01110 00001 00001 00001 11110",
	T: "11111 00100 00100 00100 00100 00100 00100", U: "10001 10001 10001 10001 10001 10001 01110", V: "10001 10001 10001 10001 01010 01010 00100",
	W: "10001 10001 10001 10101 10101 11011 10001", X: "10001 01010 00100 00100 00100 01010 10001", Y: "10001 01010 00100 00100 00100 00100 00100",
	Z: "11111 00010 00100 01000 10000 10000 11111", 0: "01110 10011 10101 10101 11001 10001 01110", 1: "00100 01100 00100 00100 00100 00100 01110",
	2: "01110 10001 00001 00110 01000 10000 11111", 3: "11110 00001 00110 00001 00001 00001 11110", 4: "10010 10010 10010 11111 00010 00010 00010",
	5: "11111 10000 11110 00001 00001 00001 11110", 6: "01110 10000 11110 10001 10001 10001 01110", "%": "11001 11010 00010 00100 01000 01011 10011",
	"!": "00100 00100 00100 00100 00100 00000 00100", "-": "00000 00000 00000 11111 00000 00000 00000", " ": "00000 00000 00000 00000 00000 00000 00000",
};
function text(c, words, x, y, scale, col, a = 1) {
	let cx = x;
	for (const ch of words) {
		const rows = (FONT[ch] ?? FONT[" "]).split(" ");
		rows.forEach((row, ry) => [...row].forEach((bit, rx) => bit === "1" && c.rect(cx + rx * scale, y + ry * scale, scale, scale, col, a)));
		cx += 6 * scale;
	}
}
const textWidth = (words, scale) => words.length * 6 * scale - scale;

// ---------- what the app answers ----------

const art = new Map();
function keep(bytes) {
	const sha = crypto.createHash("sha256").update(bytes).digest("hex");
	art.set(sha, bytes);
	return sha;
}
function banner(slug, hue, night) {
	const c = scene(`${slug}:banner`, hue, 1600, 600, night);
	return keep(png(c.w, c.h, c.px));
}
function logo(letter, hue) {
	const c = canvas(256, 256);
	c.rect(0, 0, 256, 256, hsl(hue, 0.55, 0.32));
	c.rect(16, 16, 224, 224, hsl(hue, 0.6, 0.4));
	text(c, letter, 128 - 30 * 1 + 2, 128 - 35, 12, [255, 255, 255]);
	return keep(png(c.w, c.h, c.px));
}
const UUID = (n) => `7a1e0001-5c2d-4b8e-9f10-${String(n).padStart(12, "0")}`;
const partner = (n, name, kind, label, summary, hue, night, extra = {}) => ({
	id: UUID(n), name, kind, label, summary, featured: n === 1, address: null, edition: null, joinable: false, versions: null, recommended: null,
	stats: null, members: null, membersOnline: null, banner: { sha: banner(name, hue, night), width: 1600, height: 600 },
	logo: { sha: logo(name[0], hue) }, links: {}, primary: { kind: "open_url", label: null, url: null }, ...extra,
});
const fresh = (players, max) => ({ online: true, players, max });
const PARTNERS = flag("--no-partners") ? [] : [
	partner(1, "Emberfall Network", "minecraft_server", "Partner", "Survival, Bedwars and seasonal events on one network, with a friendly community and weekly updates.", 22, false, {
		address: "play.emberfall.example", edition: "java", joinable: true, versions: "1.8.9 – 26.3", recommended: "1.21.11", stats: fresh(1284, 5000),
		links: { website: "https://emberfall.example/", discord: "https://discord.gg/emberfall", store: "https://store.emberfall.example/" },
		primary: { kind: "join_server", label: "Play", url: null } }),
	partner(2, "Skyreach Isles", "minecraft_server", "Sponsored", "Skyblock with custom islands, a player market and co-op challenges every weekend.", 200, true, {
		address: "mc.skyreach.example", edition: "java", joinable: true, versions: "1.21.11+", stats: fresh(612, 2000),
		links: { website: "https://skyreach.example/", youtube: "https://www.youtube.com/@skyreach" }, primary: { kind: "join_server", label: null, url: null } }),
	partner(3, "Glasswing Games", "minecraft_server", "Partner", "Minigames for every mood: parkour, build battles and a weekly tournament.", 280, true, {
		address: "glasswing.example:25570", edition: "java", joinable: false, versions: "1.8.9", stats: { online: false, players: null, max: null },
		links: { website: "https://glasswing.example/" }, primary: { kind: "join_server", label: null, url: null } }),
	partner(4, "Redstone Guild", "discord", "Partner", "Builders and redstone engineers sharing farms, contraptions and world downloads.", 350, false, {
		members: 18240, membersOnline: 2210, links: { discord: "https://discord.gg/redstoneguild" },
		primary: { kind: "open_url", label: "Join Discord", url: "https://discord.gg/redstoneguild" } }),
	partner(5, "BlockHost", "hosting", "Sponsored", "Minecraft servers that start in seconds, with backups and mod installs built in.", 140, true, {
		links: { website: "https://blockhost.example/" }, primary: { kind: "open_url", label: "Visit website", url: "https://blockhost.example/" } }),
];
function slide(id, title, top, bottom, hue, night) {
	const c = scene(`slide:${id}`, hue, 960, 540, night);
	for (let x = 0; x < 640; x++) c.rect(x, 0, 1, 540, [0, 0, 0], 0.5 * Math.pow(1 - x / 640, 1.5));
	text(c, top, 48, 150, 9, [255, 255, 255]);
	text(c, bottom, 48, 150 + 9 * 10, 6, hsl(hue + 30, 0.95, 0.68));
	c.rect(48, 360, 210, 54, hsl(hue + 25, 0.95, 0.55));
	text(c, "PLAY NOW", 48 + (210 - textWidth("PLAY NOW", 4)) / 2, 360 + 13, 4, [24, 14, 4]);
	return { id, title, alt: title, link: `https://flintclient.com/showcase/${id}`, width: 960, height: 540, weight: 10, endsAt: null, png: png(c.w, c.h, c.px) };
}
const SLIDES = flag("--no-showcase") ? [] : [
	slide("season-4", "Emberfall Season 4 is live", "SEASON 4", "EMBERFALL", 22, false),
	slide("skyreach-x-flint", "Skyreach Isles x Flint", "SKYREACH", "FREE FLINT CAPE", 200, true),
	slide("build-battle", "Build Battle weekend", "BUILD BATTLE", "THIS WEEKEND", 280, true),
];
SLIDES[1] && (SLIDES[1].link = null);
/** The Discord member cape: Discord's blurple with a white emblem on its front (Minecraft's 64×32 cape layout). */
function memberCape() {
	const c = canvas(64, 32);
	c.px.fill(0);
	for (let y = 0; y <= 16; y++) for (let x = 0; x <= 21; x++) {
		const front = x >= 1 && x <= 10 && y >= 1;
		const base = front ? hsl(235, 0.82, 0.62 - y * 0.012) : hsl(235, 0.6, 0.38);
		c.put(x, y, base);
	}
	// A white emblem on the front: two eyes and a smile, Discord's own shape in blocks.
	for (const [x, y] of [[3, 4], [4, 4], [7, 4], [8, 4], [3, 5], [8, 5], [3, 6], [4, 6], [5, 6], [6, 6], [7, 6], [8, 6], [3, 7], [8, 7]]) c.put(x, y, [255, 255, 255]);
	for (const [x, y] of [[4, 5], [7, 5]]) c.put(x, y, hsl(235, 0.82, 0.55));
	for (let x = 1; x <= 10; x++) c.put(x, 14, hsl(32, 0.95, 0.55));
	return png(64, 32, c.px);
}
const CAPE_ID = "b2d1c0de-4c0d-4e5a-9b1e-00000000d15c";
const CAPE = memberCape();
const community = () => flag("--no-community") ? { state: "off", enabled: false, discordEnabled: false, canLink: false, invite: "https://discord.gg/flintclient", discord: null, standing: null, rewards: [] } : {
	state: "ok", enabled: true, discordEnabled: true, canLink: true, invite: "https://discord.gg/flintclient",
	discord: joined ? { username: "flintqa", displayName: "Flint QA", member: true, booster: false, guild: "verified", linkedAt: "2026-11-01T12:00:00Z" } : null,
	standing: { linked: joined, member: joined, booster: false, pending: false, state: joined ? "verified" : "disconnected" },
	rewards: [{ id: CAPE_ID, kind: "cape", name: "Discord Member Cape", requirement: "discord_member", label: "Member of the Flint Discord server",
		permanence: "conditional", status: joined ? "eligible" : "locked", animated: false, art: 1 }],
};
const me = (uuid) => flag("--old-friends") ? { uuid, name: "FlintQA", status: "online", allowRequests: true }
	: { uuid, name: "FlintQA", status: "online", allowRequests: true, lastSeen: settings.lastSeen, gifts: settings.gifts };
const settings = { lastSeen: "friends", gifts: "everyone" };
// Each friend's chat: two messages to start, then what the game sends (friendsAction send) and the friend's answers.
const chats = new Map();
const chatLog = (friend, playing) => {
	if (!chats.has(friend)) chats.set(friend, [
		{ id: 1, from: friend, to: playing, body: "gg! that bridge was close", sensitive: false, at: Date.now() - 120_000, read: true },
		{ id: 2, from: playing, to: friend, body: "haha yeah, rematch?", sensitive: false, at: Date.now() - 60_000, read: true },
	]);
	return chats.get(friend);
};

// ---------- the wardrobe (--wardrobe): Store items of every kind, the emote wheel, the skin changer ----------

const wardrobe = flag("--wardrobe") || flag("--wardrobe-empty") || flag("--wardrobe-many");
const BADGE_TAGS = ["default", "owner", "co_owner", "developer", "staff", "content_creator", "trial_creator", "vip", "special"];
const ownedBadges = flag("--wardrobe-empty") ? ["default"]
	: (option("--owned-badges", null) ?? "default,staff").split(",").map((t) => t.trim()).filter((t) => BADGE_TAGS.includes(t));
let badge = ownedBadges[ownedBadges.length - 1];
const ITEM = (n) => `5ca1ab1e-0000-4000-8000-${String(n).padStart(12, "0")}`;
/** A cape (Minecraft's 64×32 layout, or SCALE times it, as HD capes are): its front in a gradient of the hue, a band and a mark. */
const capeArtCache = new Map();
function capeArt(hue, scale = 1) {
	const key = `${hue}/${scale}`;
	if (capeArtCache.has(key)) return capeArtCache.get(key);
	const c = canvas(64, 32);
	c.px.fill(0);
	for (let y = 0; y <= 16; y++) for (let x = 0; x <= 21; x++) c.put(x, y, x >= 1 && x <= 10 && y >= 1 ? hsl(hue, 0.75, 0.6 - y * 0.018) : hsl(hue, 0.5, 0.3));
	for (let x = 1; x <= 10; x++) c.put(x, 12, hsl(hue + 40, 0.9, 0.7));
	for (const [x, y] of [[5, 5], [6, 5], [4, 6], [7, 6], [5, 7], [6, 7]]) c.put(x, y, [255, 255, 255]);
	let out;
	if (scale <= 1) out = png(64, 32, c.px);
	else {
		const W = 64 * scale, H = 32 * scale, big = new Uint8Array(W * H * 4);
		for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) {
			const o = (y * W + x) * 4, s = ((y / scale | 0) * 64 + (x / scale | 0)) * 4;
			big[o] = c.px[s]; big[o + 1] = c.px[s + 1]; big[o + 2] = c.px[s + 2]; big[o + 3] = c.px[s + 3];
			// HD detail: a fine diagonal sheen only a big cape has (so the sizes look different up close).
			if (big[o + 3] && (x + y) % (scale * 2) === 0) { big[o] = Math.min(255, big[o] + 40); big[o + 1] = Math.min(255, big[o + 1] + 40); big[o + 2] = Math.min(255, big[o + 2] + 40); }
		}
		out = png(W, H, big);
	}
	capeArtCache.set(key, out);
	return out;
}
/** A 3D item's thumbnail stand-in (the Store's is 512×512): a soft disc of the hue with a blocky shape of its kind; a pet alone on a
 * transparent picture, as the Store's pet sprites are (no disc behind it). */
function thumbArt(kind, hue, lopsided = false) {
	const S = 128, base = canvas(S, S);
	// lopsided: the shape pushed to the top right (about half the picture empty on the left and below), as a real picture's
	// uneven transparent padding: the game must still centre it in a tile and stand it on the floor.
	const c = lopsided ? { ...base, rect: (x, y, w, h, col, a) => base.rect(x + 26, y - 34, w, h, col, a) } : base;
	c.px.fill(0);
	for (let y = 0; y < S; y++) for (let x = 0; x < S; x++) {
		const d = Math.hypot(x - S / 2, y - S / 2) / (S / 2);
		if (d < 1 && kind !== "pet") c.put(x, y, hsl(hue, 0.5, 0.12 + 0.1 * (1 - d)), 0.9);
	}
	const fg = hsl(hue, 0.85, 0.62), hi = hsl(hue + 30, 0.95, 0.78);
	const shapes = {
		wings: () => { for (let i = 0; i < 6; i++) { c.rect(20 + i * 5, 30 + i * 6, 34 - i * 5, 8, fg); c.rect(74, 30 + i * 6, 34 - i * 5, 8, fg); } c.rect(58, 36, 12, 50, hi); },
		headwear: () => { c.rect(34, 70, 60, 12, fg); c.rect(46, 40, 36, 32, fg); c.rect(46, 60, 36, 6, hi); },
		bodywear: () => { c.rect(40, 34, 48, 60, fg); c.rect(24, 34, 16, 34, fg); c.rect(88, 34, 16, 34, fg); c.rect(58, 34, 12, 60, hi); },
		pet: () => { c.rect(40, 50, 48, 32, fg); c.rect(80, 34, 22, 22, fg); c.rect(44, 82, 8, 14, fg); c.rect(76, 82, 8, 14, fg); c.rect(92, 40, 4, 4, [20, 20, 20]); },
		aura: () => { for (let a = 0; a < 24; a++) { const t = (a / 24) * Math.PI * 2; c.rect(Math.round(64 + Math.cos(t) * 40) - 4, Math.round(64 + Math.sin(t) * 40) - 4, 8, 8, a % 2 ? fg : hi); } },
		shield: () => { c.rect(38, 28, 52, 52, fg); c.rect(46, 80, 36, 12, fg); c.rect(56, 92, 16, 8, fg); c.rect(60, 32, 8, 60, hi); },
		gloves: () => { c.rect(30, 50, 26, 34, fg); c.rect(72, 50, 26, 34, fg); c.rect(30, 40, 6, 12, fg); c.rect(92, 40, 6, 12, fg); },
		emote: () => { c.rect(40, 40, 48, 48, fg); c.rect(52, 54, 6, 6, [20, 20, 20]); c.rect(70, 54, 6, 6, [20, 20, 20]); c.rect(52, 72, 24, 6, [20, 20, 20]); },
	};
	(shapes[kind] ?? (() => c.rect(44, 44, 40, 40, fg)))();
	return png(S, S, c.px);
}
const day = 86_400_000, now0 = Date.parse("2026-11-11T12:00:00Z");
// ---------- animated capes (with --strip-dir) ----------
const stripDir = option("--strip-dir", null);
const storePort = Number(option("--store-port", "8797"));
/** An animated cape as the Store makes one: frames of the 22x17 cape atlas at SCALE, PNG strips of floor(2048 / height) frames. */
function animatedCape(name, scale, durations, frame) {
	const n = durations.length, w = 22 * scale, h = 17 * scale, per = Math.max(1, Math.floor(2048 / h)), strips = [];
	for (let first = 0; first < n; first += per) {
		const count = Math.min(per, n - first), px = new Uint8Array(w * h * count * 4);
		for (let k = 0; k < count; k++) px.set(frame(first + k, n, scale), k * w * h * 4);
		const bytes = png(w, h * count, px), sha256 = crypto.createHash("sha256").update(bytes).digest("hex");
		fs.mkdirSync(stripDir, { recursive: true });
		fs.writeFileSync(`${stripDir}/${sha256}.png`, bytes);
		strips.push({ path: `animated/${sha256}.png`, sha256, bytes: bytes.length, frames: count, url: `http://127.0.0.1:${storePort}/test-capes/animated/${sha256}.png` });
	}
	// The poster at the animation's own scale (an HD cape's is 2048x1024: the game must fit it, never refuse it).
	const ps = scale, step = 1, pw = 64 * ps, ph = 32 * ps, poster = new Uint8Array(pw * ph * 4), f0 = frame(0, n, scale);
	for (let y = 0; y < 17 * ps; y++) for (let x = 0; x < 22 * ps; x++) {
		const s = ((y * step) * w + x * step) * 4;
		poster.set(f0.subarray(s, s + 4), (y * pw + x) * 4);
	}
	const animation = { v: 1, layout: "cape-atlas-22x17", width: w, height: h, scale, frame_count: n, durations_ms: durations,
		duration_ms: durations.reduce((a, d) => a + d, 0), frames_per_strip: per, strips };
	log(`animated cape ${name}: ${n} frames at ${scale} px per unit, ${strips.length} strips`);
	return { animation, poster: png(pw, ph, poster) };
}
/** A frame: the cape's front in bands that sweep down as it plays (a hue of its own each frame), the back darker, the edges grey. */
function sweepFrame(hue0, spread) {
	return (i, n, scale) => {
		const w = 22 * scale, h = 17 * scale, px = new Uint8Array(w * h * 4);
		for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
			const ux = Math.floor(x / scale), uy = Math.floor(y / scale);
			let c;
			if (uy === 0) c = ux >= 1 && ux <= 20 ? [70, 70, 70] : null;
			else if (ux === 0 || ux === 11) c = [90, 90, 90];
			else if (ux >= 12) c = hsl(hue0 + (i * spread) / n + 180, 0.5, 0.3);
			else { const band = Math.floor((uy - 1 + (16 * i) / n) / 2) % 2; c = hsl(hue0 + (i * spread) / n + uy * 6, 0.85, band ? 0.62 : 0.45); }
			if (c) px.set([...c, 255], (y * w + x) * 4);
		}
		return px;
	};
}
const ANIMATED = stripDir ? {
	flux: animatedCape("Aurora Flux", 8, Array.from({ length: 16 }, (_, i) => (i % 4 === 0 ? 140 : 90)), sweepFrame(160, 200)),
	monarch: animatedCape("Monarch's Cape", 8, [120, 80, 120, 80, 160, 80, 120, 80, 120, 80, 160, 80], sweepFrame(20, 70)),
	// --hd-anim: an HD animated cape as the owner's real ones (Forsaken, Crimson Bloom): 40 frames at 32 px per unit (2048x1024 a cape).
	...(flag("--hd-anim") ? { hd: animatedCape("Forsaken HD", 32, Array.from({ length: 40 }, () => 80), sweepFrame(300, 140)) } : {}),
} : {};
const ITEMS = flag("--wardrobe-empty") ? [] : [
	...(stripDir && flag("--hd-anim") ? [[6, "cape", "Forsaken HD", 300, true, "hd"]] : []),
	...(stripDir ? [[5, "cape", "Aurora Flux", 160, true, "flux"]] : []),
	[1, "cape", "Ember Cape", 22, true], [2, "cape", "Frost Cape", 200, true], [3, "cape", "Verdant Cape", 120, true], [4, "cape", "Midnight Cape", 260, true],
	[10, "wings", "Ember Wings", 22, true], [11, "wings", "Glass Wings", 190, true], [12, "wings", "Moth Wings", 40, false],
	[20, "headwear", "Little Crown", 48, true], [21, "headwear", "Halo", 55, false],
	[30, "bodywear", "Explorer Scarf", 0, true], [31, "bodywear", "Backpack", 30, false],
	[40, "pet", "Shoulder Fox", 25, true], [41, "pet", "Tiny Axolotl", 320, true], [42, "pet", "Lopsided Lynx", 45, true],
	[50, "aura", "Ember Ring", 15, true], [51, "aura", "Starfall", 230, false],
	[60, "shield", "Oak Guard", 35, true],
	[70, "gloves", "Ember Gloves", 18, true],
	[80, "emote", "Wave", 50, true], [81, "emote", "Dance", 300, true], [82, "emote", "Clap", 140, true], [83, "emote", "Bow", 200, false],
	[90, "jetpack", "Jet Pack", 210, false],
].map(([n, kind, name, hue, art, animated], i) => ({ n, kind, name, hue, art, animated, addedAt: now0 - i * day }));
// --wardrobe-many: 500 capes in all (a big collection: the grid must stay smooth and open at once).
if (flag("--wardrobe-many")) for (let k = 0; ITEMS.filter((i) => i.kind === "cape").length < 500; k++) {
	ITEMS.push({ n: 1000 + k, kind: "cape", name: `Test Cape ${String(k + 1).padStart(3, "0")}`, hue: (k * 37) % 360, art: true, addedAt: now0 - (30 + k) * day });
}
const SHOP = flag("--wardrobe-empty") ? [] : [
	// [n, kind, name, hue, Merit, unlock, money in minor units, currency, animation]: the real catalog's Monarch's Cape is 1615 Merit or 5.94 USD.
	...(stripDir && flag("--hd-anim") ? [[103, "cape", "Crimson Bloom HD", 340, 900, null, 999, "USD", "hd"]] : []),
	...(stripDir ? [[102, "cape", "Monarch's Cape", 30, 1615, null, 594, "USD", "monarch"]] : []),
	[100, "cape", "Aurora Cape", 160, 500, null, 499, "USD", null, 16], [101, "cape", "Copper Cape", 30, 350, null, null, null, null, 4], [110, "wings", "Phoenix Wings", 10, 1200, null, 1299, "USD"],
	[120, "headwear", "Wizard Hat", 270, 600, null, 599, "USD"], [140, "pet", "Baby Dragon", 0, null, null, 999, "USD"], [150, "aura", "Snow Globe", 200, 800],
	[180, "emote", "Backflip", 50, 400, null, 299, "USD"],
	// The Flint Discord rewards, as the app sends them: earned, not sold (no price), with how they unlock.
	[190, "cape", "Flint Bound", 230, null, "discord_member"], [191, "cape", "Overcharged", 320, null, "discord_booster"],
].map(([n, kind, name, hue, price, unlock, minor, currency, animated, scale]) => ({ n, kind, name, hue, price, unlock, minor, currency, animated, scale }));
// --many: 200 more for sale, two in three capes at every source size (64x32 … 2048x1024), the rest of every other kind.
const MANY_KINDS = ["wings", "headwear", "pet", "aura", "shield", "gloves", "emote", "bodywear"];
const MANY_WORDS = ["Nebula", "Cinder", "Glacier", "Thorn", "Lumen", "Rift", "Hollow", "Saffron", "Onyx", "Tide", "Briar", "Quartz", "Vesper", "Ashen", "Coral", "Drift"];
if (flag("--many")) for (let k = 0; k < 200; k++) {
	const cape = k % 3 !== 2, kind = cape ? "cape" : MANY_KINDS[k % MANY_KINDS.length];
	const noun = cape ? "Cape" : kind === "headwear" ? "Hat" : kind[0].toUpperCase() + kind.slice(1);
	SHOP.push({ n: 3000 + k, kind, name: `${MANY_WORDS[k % 16]} ${noun} ${String(k + 1).padStart(3, "0")}`, hue: (k * 47) % 360,
		price: 150 + (k % 20) * 75, unlock: null, minor: k % 4 === 0 ? 199 + k * 5 : null, currency: k % 4 === 0 ? "USD" : null, animated: null,
		scale: cape ? [1, 2, 4, 8, 16, 32][k % 6] : 1, addedAt: now0 - k * 3600_000 });
}
const worn = flag("--wardrobe-empty") ? {} : { cape: ITEM(stripDir && flag("--hd-anim") ? 6 : 1), back: ITEM(10), ...(flag("--worn-pet") ? { pet: ITEM(42) } : {}) };
let wheel = flag("--wardrobe-empty") ? [null, null, null, null, null, null, null, null] : [ITEM(80), null, ITEM(81), null, null, null, null, null];
let invVersion = 40;
const SLOT_OF = { cape: "cape", wings: "back", headwear: "head", bodywear: "body", aura: "aura", pet: "pet", shield: "shield", gloves: "hands" };
function cosmetics() {
	return {
		storeUrl: "https://store.flintclient.com", name: "FlintQA", stale: false, problem: null, fetchedAt: Date.now(), version: invVersion,
		items: ITEMS.map((i) => ({ id: ITEM(i.n), slug: i.name.toLowerCase().replace(/ /g, "-"), kind: i.kind, slot: SLOT_OF[i.kind] ?? null, name: i.name,
			gift: i.n === 3, giftFrom: i.n === 3 ? "Alex" : null, test: false, art: i.art ? 1 : null, addedAt: i.addedAt,
			...(i.animated && ANIMATED[i.animated] ? { animation: ANIMATED[i.animated].animation } : {}) })),
		shop: SHOP.map((i) => ({ id: ITEM(i.n), kind: i.kind, name: i.name, priceCoins: i.price, art: 1, ...(i.unlock ? { source: "reward", unlock: i.unlock } : { source: "store" }),
			...(i.minor != null ? { priceMinor: i.minor, currency: i.currency } : {}),
			...(i.animated && ANIMATED[i.animated] ? { animation: ANIMATED[i.animated].animation, animated: true } : {}) })),
		equipped: { ...worn }, emotes: [...wheel],
	};
}
// ---------- the in-game Flint Store (1.0.5 ops): wallet, storeCatalog, storeHome, creators, creator, storeArt, storeBuy, giftLink ----------
let merits = flag("--store-poor") ? 300 : 1200;
const COLLECTIONS = [
	{ slug: "ember", title: "Ember Collection", match: (i) => i.name.startsWith("Ember") || i.name === "Copper Cape" },
	{ slug: "frost", title: "Frost Collection", match: (i) => /Frost|Snow|Glass|Aurora/.test(i.name) },
];
const CREATORS = [
	{ handle: "emberlight", name: "Emberlight", accent: "#ff8139", bio: "Warm capes and wings.", links: [{ url: "https://x.com/emberlight", label: "@emberlight" }, { url: "https://youtube.com/@emberlight", label: "Emberlight" }], owns: [100, 101, 110, 1, 10] },
	{ handle: "frostbyte", name: "Frostbyte", accent: "#4aa8ff", bio: "Cold things.", links: [{ url: "https://twitch.tv/frostbyte", label: "frostbyte" }], owns: [120, 150, 2, 11] },
	{ handle: "pixelmoth", name: "Pixelmoth", accent: "#9b6bff", bio: "", links: [], owns: [140, 180, 12] },
];
if (flag("--many")) {
	const many = SHOP.filter((i) => i.n >= 3000).map((i) => i.n);
	// Megastore sells all 200 (and the animated Monarch's Cape first, so its card's previews play): the 200-item grid.
	CREATORS.unshift({ handle: "megastore", name: "Megastore", accent: "#ffb347", bio: "Two hundred things.", links: [{ url: "https://x.com/megastore", label: "@megastore" }], owns: [102, ...many] });
	const NAMES = [["novaforge", "Novaforge", "#ff5d73"], ["quietpine", "Quietpine", "#5fd38d"], ["glintwork", "Glintwork", "#f5d142"], ["umbrae", "Umbrae", "#8a7dff"],
		["saltmarsh", "Saltmarsh", "#4fc3d9"], ["kilnlight", "Kilnlight", "#ff9a3c"], ["mossgrave", "Mossgrave", "#7bbf4a"], ["velvetine", "Velvetine", "#e06fd0"]];
	NAMES.forEach(([handle, name, accent], j) => CREATORS.push({ handle, name, accent, bio: "", links: [], owns: many.slice(120 + j * 10, 130 + j * 10) }));
}
function storeItem(i, owned) {
	return { id: ITEM(i.n), slug: i.name.toLowerCase().replace(/[^a-z0-9]+/g, "-"), kind: i.kind, slot: SLOT_OF[i.kind] ?? null, name: i.name,
		priceCoins: owned ? (i.price ?? 900) : i.price, art: 1, owned, addedAt: i.addedAt ?? now0, source: i.unlock ? "reward" : "store",
		...(i.unlock ? { unlock: i.unlock } : {}), ...(i.minor != null ? { priceMinor: i.minor, currency: i.currency } : {}),
		collections: COLLECTIONS.filter((c) => c.match(i)).map((c) => c.slug),
		...(i.animated && ANIMATED[i.animated] ? { animation: ANIMATED[i.animated].animation, animated: true } : {}) };
}
function storeCatalog() {
	const items = [...SHOP.filter((i) => !i.unlock).map((i) => storeItem(i, false)), ...ITEMS.filter((i) => i.kind !== "bodywear" && i.kind !== "jetpack").map((i) => storeItem(i, true))];
	return { items, collections: COLLECTIONS.map(({ slug, title }) => ({ slug, title, description: "", ids: items.filter((x) => x.collections.includes(slug)).map((x) => x.id) })) };
}
function byN(n) { return SHOP.find((x) => x.n === n) ?? ITEMS.find((x) => x.n === n); }
function creatorJson(c) {
	return { handle: c.handle, name: c.name, accent: c.accent, bio: c.bio, links: c.links, itemCount: c.owns.length, avatar: `avatar-${c.handle}`,
		banner: flag("--store-art") ? `banner-${c.handle}` : null, previewIds: c.owns.map((n) => ITEM(n)) };
}
function storeArt(id) {
	const hue = [...id].reduce((h, ch) => (h * 31 + ch.charCodeAt(0)) % 360, 7);
	return { png: thumbArt("aura", hue).toString("base64") };
}
function storeBuy(request) {
	const i = SHOP.find((x) => ITEM(x.n) === request.id);
	if (!i) return { error: ITEMS.some((x) => ITEM(x.n) === request.id) ? "already_owned" : "not_for_sale" };
	if (i.price == null) return { error: "not_for_sale" };
	if (request.expectedPrice !== i.price) return { error: "price_changed" };
	if (merits < i.price) return { error: "insufficient_coins" };
	merits -= i.price;
	SHOP.splice(SHOP.indexOf(i), 1);
	ITEMS.push({ ...i, art: true, addedAt: Date.now() });
	invVersion++;
	return { ok: true, balance: merits, orderId: "00000000-0000-4000-8000-0000000000aa" };
}

/** The pets whose pictures have lopsided padding (Lopsided Lynx, owned and worn with --worn-pet; Baby Dragon, for sale). */
const LOPSIDED = new Set([42, 140]);
function cosmeticArt(id) {
	// The Store's others (the shop) have their pictures too, as the launcher's catalog thumbnails would be.
	const i = ITEMS.find((x) => ITEM(x.n) === id) ?? SHOP.map((x) => ({ ...x, art: true })).find((x) => ITEM(x.n) === id);
	if (!i || !i.art) return { error: "This item has no texture." };
	if (i.animated && ANIMATED[i.animated]) return { png: ANIMATED[i.animated].poster.toString("base64") };
	return { png: (i.kind === "cape" ? capeArt(i.hue, i.scale ?? 1) : thumbArt(i.kind, i.hue, LOPSIDED.has(i.n))).toString("base64") };
}
/** A skin in Minecraft's 64×64 layout, in the colours a name gives (slim: the outer arm columns left empty). */
function skinPng(seed, { size = 64, slim = false } = {}) {
	const c = canvas(size, size);
	c.px.fill(0);
	const r = random(seed), hue = Math.floor(r() * 360);
	const tone = hsl(25 + r() * 15, 0.45, 0.45 + r() * 0.25), shirt = hsl(hue, 0.6, 0.45), pants = hsl(hue + 180, 0.35, 0.3), hair = hsl(hue + 90, 0.4, 0.2);
	c.rect(0, 0, 32, 16, tone);
	c.rect(8, 0, 16, 8, hair); c.rect(0, 8, 8, 3, hair); c.rect(8, 8, 8, 2, hair); c.rect(16, 8, 8, 3, hair); c.rect(24, 8, 8, 3, hair);
	c.rect(9, 12, 2, 1, [255, 255, 255]); c.rect(13, 12, 2, 1, [255, 255, 255]); c.rect(10, 12, 1, 1, hsl(hue, 0.8, 0.4)); c.rect(13, 12, 1, 1, hsl(hue, 0.8, 0.4));
	c.rect(11, 14, 2, 1, [120, 60, 50]);
	c.rect(16, 16, 24, 16, shirt); c.rect(40, 16, 16, 16, shirt); c.rect(32, 48, 16, 16, shirt);
	c.rect(40, 28, 16, 4, tone); c.rect(32, 60, 16, 4, tone);
	c.rect(0, 16, 16, 16, pants); c.rect(16, 48, 16, 16, pants);
	c.rect(0, 28, 16, 4, [40, 40, 40]); c.rect(16, 60, 16, 4, [40, 40, 40]);
	if (slim) for (let y = 20; y < 32; y++) for (const x of [54, 55]) { const o = (y * size + x) * 4; c.px[o + 3] = 0; }
	return png(size, size, c.px);
}
const PLAYERS = { notch: ["Notch", false], jeb_: ["jeb_", false], dinnerbone: ["Dinnerbone", false], alex: ["Alex", true], steve: ["Steve", false] };
const skinFiles = new Map();
let skinList = [];
const applied = [];
function keepSkin(bytes, entry) {
	const id = crypto.createHash("sha256").update(bytes).digest("hex");
	skinFiles.set(id, bytes);
	const skin = { id, legacy: false, addedAt: Date.now(), ...entry };
	skinList = [skin, ...skinList.filter((s) => s.id !== id)].slice(0, 60);
	return skin;
}
if (wardrobe && !flag("--wardrobe-empty") && !flag("--no-skins")) keepSkin(skinPng("Steve"), { name: "Steve", source: "username", origin: "Steve", variant: "classic" });
function skinAdd(request) {
	if (request.username != null) {
		const name = String(request.username).trim();
		if (!/^[A-Za-z0-9_]{1,25}$/.test(name)) return { error: "A Minecraft username has only letters, digits and _ (up to 16 characters)." };
		const known = PLAYERS[name.toLowerCase()];
		if (!known) return { error: `No Minecraft player is called ${name}.` };
		const skin = keepSkin(skinPng(known[0], { slim: known[1] }), { name: known[0], source: "username", origin: known[0], variant: known[1] ? "slim" : "classic" });
		return { skin, skins: skinList };
	}
	if (request.url != null) {
		const url = String(request.url).trim();
		if (!/^https:\/\//i.test(url)) return { error: "Use the picture's https:// address." };
		if (!/\.png$/i.test(url)) return { error: "That address isn't a PNG picture. A Minecraft skin is a 64×64 (or old 64×32) PNG." };
		if (/big/i.test(url)) return { error: "That picture is 128×128. A Minecraft skin is a 64×64 (or old 64×32) PNG." };
		const file = url.split("/").pop().replace(/\.png$/i, "").slice(0, 32) || "Skin";
		const skin = keepSkin(skinPng(url), { name: file, source: "url", origin: url, variant: "classic" });
		return { skin, skins: skinList };
	}
	return { error: "bad request" };
}

/* ---------- the emote room, for real (--emote-room) ---------- */
const emoteName = option("--emote-room", null);
const WAVE = "c6a771fe-05ee-4aa5-a587-592560c12aa6";
const room = { account: null, socket: null, live: false, address: null, seq: 0, events: [], offset: 0, waiters: [] };
if (emoteName) {
	const accounts = JSON.parse(fs.readFileSync(option("--emote-accounts", ""), "utf8"));
	room.account = accounts.find((a) => a.username.toLowerCase() === emoteName.toLowerCase());
	if (!room.account) throw new Error("no account " + emoteName);
	room.file = fs.readFileSync(option("--emote-file", ""));
	const sha = option("--emote-sha256", null);
	if (sha && crypto.createHash("sha256").update(room.file).digest("hex") !== sha) throw new Error("the wave's file isn't the Store's");
}
const roomStore = option("--emote-store", "ws://[::1]:3200");
const dashed = (u) => u.replace(/-/g, "").replace(/(.{8})(.{4})(.{4})(.{4})(.{12})/, "$1-$2-$3-$4-$5");
/** As the launcher's normalize: host lowercased without a trailing dot, ":" and the port (25565 when none). */
function normalized(address) {
	const a = String(address).trim();
	const m = a.match(/^(.*?)(?::(\d+))?$/);
	return m[1].toLowerCase().replace(/\.$/, "") + ":" + (m[2] ?? "25565");
}
function pushEvent(e) {
	room.events.push({ seq: ++room.seq, ...e });
	if (room.events.length > 64) room.events.shift();
	for (const w of room.waiters.splice(0)) w();
}
function openRoom(address) {
	if (room.socket) try { room.socket.close(1000); } catch {}
	room.socket = null;
	room.live = false;
	room.address = address;
	if (!address) return;
	const id = crypto.createHash("sha256").update(normalized(address)).digest("hex");
	const url = `${roomStore}/api/v1/social/emotes/?uuid=${dashed(room.account.uuid)}&room=${id}`;
	log(`  (room) opening for ${normalized(address)} as ${room.account.username}`);
	const ws = new WebSocket(url);
	room.socket = ws;
	ws.addEventListener("open", () => ws.send(JSON.stringify({ type: "auth", token: room.account.friends_token })));
	ws.addEventListener("message", (m) => {
		let v;
		try { v = JSON.parse(String(m.data)); } catch { return; }
		const me = room.account.uuid.replace(/-/g, "").toLowerCase();
		const uuid = typeof v.uuid === "string" ? v.uuid.replace(/-/g, "").toLowerCase() : null;
		if (v.type === "ready") {
			room.live = true;
			room.offset = Date.parse(v.server_time) - Date.now();
			log(`  (room) ready as ${uuid}`);
		} else if (v.type === "emote" && uuid && uuid !== me) {
			const ago = Math.max(0, Date.now() + room.offset - Date.parse(v.at));
			log(`  (room) emote ${v.cosmetic_id} from ${uuid} ${ago} ms ago`);
			pushEvent({ kind: "emote", uuid, cosmeticId: v.cosmetic_id, agoMs: ago });
		} else if (v.type === "emote" && uuid === me) {
			log("  (room) ECHO of our own emote");
		} else if (v.type === "emote_stop" && uuid && uuid !== me) {
			log(`  (room) stop from ${uuid}`);
			pushEvent({ kind: "stop", uuid });
		} else if (v.type === "emote_refused") {
			log(`  (room) refused ${v.cosmetic_id}: ${v.reason}`);
			pushEvent({ kind: "refused", cosmeticId: v.cosmetic_id, reason: v.reason });
		}
	});
	ws.addEventListener("close", (e) => {
		log(`  (room) closed ${e.code}`);
		if (room.socket === ws) room.live = false;
	});
	ws.addEventListener("error", () => log("  (room) socket error"));
}
const waveItem = () => ({ id: WAVE, slug: "demo-wave", kind: "emote", slot: null, name: "Demo Wave", gift: false, giftFrom: null, test: true, art: null,
	model: { animation: { bytes: room.file.length } } });
async function roomAnswer(request) {
	switch (request.op) {
		case "cosmetics": return { storeUrl: "https://store.flintclient.com", name: room.account.username, stale: false, problem: null, fetchedAt: Date.now(),
			version: 1, items: [waveItem()], shop: [], equipped: {}, emotes: [WAVE, null, null, null, null, null, null, null] };
		case "modelFile": return request.id === WAVE && request.part === "animation" ? { base64: room.file.toString("base64") } : { error: "This item doesn't have that file." };
		case "emoteRoom": openRoom(request.server ?? null); return { joined: request.server != null, live: room.live };
		case "emoteSend": {
			const frame = request.kind === "emote" ? JSON.stringify({ type: "emote", cosmetic_id: request.cosmeticId }) : JSON.stringify({ type: "emote_stop" });
			const sent = room.live && room.socket?.readyState === 1;
			if (sent) room.socket.send(frame);
			log(`  (room) ${request.kind} ${request.cosmeticId ?? ""} ${sent ? "sent" : "not live: dropped"}`);
			return { sent };
		}
		case "emoteEvents": {
			const since = Number(request.since ?? 0);
			if (!room.events.some((e) => e.seq > since) && request.waitMs > 0) {
				await new Promise((done) => { room.waiters.push(done); setTimeout(done, Math.min(request.waitMs, 25000)); });
			}
			return { events: room.events.filter((e) => e.seq > since), seq: room.seq, live: room.live, items: { [WAVE]: waveItem() } };
		}
	}
	return null;
}

// ---------- --real-catalog: the production catalog ----------
const realDir = option("--real-catalog", null);
const REAL = realDir ? JSON.parse(fs.readFileSync(`${realDir}/catalog.json`, "utf8")).items : [];
const realOwn = new Set((option("--real-own", null) ?? [REAL.find((i) => i.kind === "pet")?.name, "Crimson Bloom"].filter(Boolean).join(",")).split(","));
const realWorn = {};
for (const i of REAL) if (realOwn.has(i.name) && !realWorn[SLOT_OF[i.kind]]) realWorn[SLOT_OF[i.kind]] = i.cosmetic_id;
const realFile = (sha) => fs.readFileSync(`${realDir}/files/${sha}`);
function realStrip(s) {
	const out = { url: s.url, sha256: s.sha256, bytes: s.bytes, frames: s.frames };
	if (s.cdn_url) out.cdn_url = s.cdn_url;
	return out;
}
function realManifest(a) {
	if (!a) return undefined;
	const out = { v: 1, layout: "cape-atlas-22x17", scale: a.scale, width: a.width, height: a.height, frame_count: a.frame_count,
		durations_ms: a.durations_ms, duration_ms: a.duration_ms, frames_per_strip: a.frames_per_strip, strips: a.strips.map(realStrip) };
	if (a.preview && a.preview.scale < a.scale) out.preview = { scale: a.preview.scale, width: a.preview.width, height: a.preview.height,
		frames_per_strip: a.preview.frames_per_strip, strips: a.preview.strips.map(realStrip) };
	return out;
}
function realModel(m) {
	if (!m) return undefined;
	const file = (x) => (x ? { bytes: x.bytes, ...(x.width ? { width: x.width, height: x.height } : {}) } : undefined);
	return { geometry: file(m.geometry), texture: file(m.texture), animation: file(m.animation), thumbnail: file(m.thumbnail),
		textureFrames: m.texture_frames ?? undefined, frameMs: Array.isArray(m.frame_ms) ? m.frame_ms : m.frame_ms ? [m.frame_ms] : [],
		attach: m.attach, hidesCape: !!m.hides_cape };
}
function realItem(i, owned) {
	return { id: i.cosmetic_id, slug: i.slug, kind: i.kind, slot: SLOT_OF[i.kind] ?? null, name: i.name, gift: false, giftFrom: null, test: false,
		art: i.asset?.version ?? null, addedAt: Date.parse(i.released_at ?? "") || now0, owned, priceCoins: i.price_coins, source: "store",
		...(i.direct_price_minor != null ? { priceMinor: i.direct_price_minor, currency: i.direct_currency } : {}),
		...(i.asset?.animation ? { animation: realManifest(i.asset.animation), animated: true } : {}),
		...(i.asset?.model ? { model: realModel(i.asset.model) } : {}), collections: [] };
}
/** The catalog's creators (the item's own maker), most items first. */
function realCreators() {
	const by = new Map();
	for (const i of REAL) {
		const h = i.creator?.handle;
		if (!h) continue;
		if (!by.has(h)) by.set(h, { handle: h, name: i.creator.display_name ?? h, items: [] });
		by.get(h).items.push(i);
	}
	return [...by.values()].sort((a, b) => b.items.length - a.items.length);
}
// The Store's real creators (GET /api/v1/creators/) and their avatars and banners, from FlintQA scripts/ui-store/fetch-creators.mjs:
// DIR/creators.json and DIR/<id>.png|jpg, id the app's art id (store/storefront.rs art_id: the first 32 hex of the address's
// sha256). --real-creators DIR (default: the catalog's sibling folder `creators`); none there: every creator's letter tile.
const realCreatorsDir = option("--real-creators", realDir ? `${realDir}/../creators` : null);
/** Art id → its file and type ("png" or "jpeg"), for storeArt. */
const REAL_ART = new Map();
/** The art id of `url` when its picture is on disk, else null (the game's fallback). */
function realArt(url) {
	let id;
	try { id = crypto.createHash("sha256").update(new URL(url).href).digest("hex").slice(0, 32); } catch { return null; }
	for (const [ext, type] of [["png", "png"], ["jpg", "jpeg"]]) {
		const file = `${realCreatorsDir}/${id}.${ext}`;
		if (fs.existsSync(file)) { REAL_ART.set(id, { file, type }); return id; }
	}
	return null;
}
const hostOf = (url) => { try { return new URL(url).hostname; } catch { return null; } };
/** Handle (lower case) → the Store's creator as the app parses it (parse_creator): name, accent, bio, links, art ids. */
const REAL_MAKERS = new Map();
if (realCreatorsDir && fs.existsSync(`${realCreatorsDir}/creators.json`)) {
	for (const c of JSON.parse(fs.readFileSync(`${realCreatorsDir}/creators.json`, "utf8")).creators ?? []) {
		const v = { ...(c.detail?.handle ? c.detail : {}), ...(c.list ?? c) };
		if (typeof v.handle !== "string") continue;
		REAL_MAKERS.set(v.handle.toLowerCase(), { name: v.display_name ?? null, accent: /^#[0-9a-f]{6}$/i.test(v.accent ?? "") ? v.accent.toLowerCase() : null,
			bio: v.bio ?? "", links: (v.links ?? []).filter((l) => l?.url).slice(0, 8).map((l) => ({ url: l.url, label: l.label || hostOf(l.url) })),
			avatar: realArt(c.avatar_url ?? v.avatar_url), banner: realArt(c.banner_url ?? v.banner_url) });
	}
}
function realCreatorJson(c) {
	const m = REAL_MAKERS.get(c.handle.toLowerCase());
	return { handle: c.handle, name: m?.name ?? c.name, accent: m?.accent ?? null, bio: m?.bio ?? "", links: m?.links ?? [], itemCount: c.items.length,
		avatar: m?.avatar ?? null, banner: m?.banner ?? null, previewIds: c.items.slice(0, 10).map((i) => i.cosmetic_id) };
}
/** storeArt as the app's art_reply: a PNG as {png, type, data}, a JPEG as {type: "jpeg", data}. */
function realStoreArt(id) {
	const a = REAL_ART.get(id);
	if (!a) return { error: "not_found" };
	const data = fs.readFileSync(a.file).toString("base64");
	return a.type === "png" ? { png: data, type: "png", data } : { type: "jpeg", data };
}
function realAnswer(request) {
	switch (request.op) {
		case "cosmetics": return { storeUrl: "https://store.flintclient.com", name: "FlintQA", stale: false, problem: null, fetchedAt: Date.now(), version: 1,
			items: REAL.filter((i) => realOwn.has(i.name)).map((i) => realItem(i, true)),
			shop: REAL.filter((i) => !realOwn.has(i.name)).map((i) => realItem(i, false)), equipped: { ...realWorn }, emotes: [null, null, null, null, null, null, null, null] };
		case "storeCatalog": return { items: REAL.map((i) => realItem(i, realOwn.has(i.name))), collections: [] };
		case "storeHome": {
			const named = (option("--real-hero", null) ?? "").split(",").map((x) => x.trim()).filter(Boolean);
			const hero = named.length ? named.map((n) => REAL.find((i) => i.name === n)).filter(Boolean)
				: REAL.filter((i) => !realOwn.has(i.name) && i.kind === "cape" && i.asset?.animation && i.price_coins != null).slice(0, 3);
			return { banners: hero.map((i, k) => ({ id: `h${k}`, title: i.name, alt: "", art: `hero-${k}`, width: 1600, height: 900, collection: null,
				linkCosmeticId: i.cosmetic_id, linkUrl: null })), featured: [], collections: [], rotateMs: 6000 };
		}
		case "creators": return { creators: realCreators().map(realCreatorJson) };
		case "creator": {
			const c = realCreators().find((x) => x.handle === request.handle);
			if (!c) return { error: "not_found" };
			return { creator: realCreatorJson(c), items: c.items.map((i) => realItem(i, realOwn.has(i.name))), featured: [], sections: [] };
		}
		// The home's hero banners (hero-N) stay drawn here (--wardrobe's storeArt); creators' pictures are the Store's.
		case "storeArt": return /^hero-\d+$/.test(String(request.id)) ? null : realStoreArt(String(request.id));
		case "cosmeticArt": {
			const i = REAL.find((x) => x.cosmetic_id === request.id);
			return i?.asset?.sha256 ? { png: realFile(i.asset.sha256).toString("base64") } : { error: "This item has no texture." };
		}
		case "modelFile": {
			const i = REAL.find((x) => x.cosmetic_id === request.id);
			const part = i?.asset?.model?.[request.part];
			return part?.sha256 ? { base64: realFile(part.sha256).toString("base64") } : { error: "This item doesn't have that file." };
		}
		case "equip": {
			const slot = request.slot ?? "cape";
			if (request.id) realWorn[slot] = request.id; else delete realWorn[slot];
			return realAnswer({ op: "cosmetics" });
		}
	}
	return null;
}

async function answer(request) {
	if (realDir) {
		const real = realAnswer(request);
		if (real) return real;
	}
	if (emoteName) {
		const roomReply = await roomAnswer(request);
		if (roomReply) return roomReply;
	}
	const b64 = (bytes) => bytes.toString("base64");
	if (wardrobe) {
		switch (request.op) {
			case "cosmetics": return cosmetics();
			case "badges": return { badges: ownedBadges, badge };
			case "badgeSet": {
				if (!BADGE_TAGS.includes(request.tag)) return { error: "That isn't a Flint badge." };
				if (!ownedBadges.includes(request.tag)) return { error: "This account doesn't have that badge." };
				badge = request.tag;
				return { badges: ownedBadges, badge };
			}
			case "equip": {
				const slot = request.slot ?? "cape";
				if (!Object.values(SLOT_OF).includes(slot)) return { error: "bad request" };
				if (request.id) {
					const item = ITEMS.find((i) => ITEM(i.n) === request.id);
					if (!item) return { error: "This account doesn't own that item (any more). The Flint Store decides what you own." };
					if (SLOT_OF[item.kind] !== slot) return { error: "That item can't be worn there." };
					worn[slot] = request.id;
				} else delete worn[slot];
				invVersion++;
				return cosmetics();
			}
			case "emotes": {
				const slots = request.slots;
				if (!Array.isArray(slots) || slots.length !== 8) return { error: "That emote can't go on your emote wheel." };
				for (const id of slots) if (id != null && !ITEMS.some((i) => ITEM(i.n) === id && i.kind === "emote")) return { error: "That emote can't go on your emote wheel." };
				wheel = slots.map((s) => s ?? null);
				invVersion++;
				return cosmetics();
			}
			case "cosmeticArt": return cosmeticArt(request.id);
			case "wallet": return flag("--store-off") ? { error: "unavailable" } : { merits };
			case "storeCatalog": return flag("--store-off") ? { error: "unavailable" } : storeCatalog();
			case "storeHome": return flag("--store-art")
				? { banners: [{ id: "b1", title: "Ember Collection", alt: "", art: "banner-ember", width: 1600, height: 900, collection: "ember", linkCosmeticId: null, linkUrl: null },
					{ id: "b2", title: "Frost Collection", alt: "", art: "banner-frost", width: 1600, height: 900, collection: "frost", linkCosmeticId: null, linkUrl: null }],
					featured: [ITEM(110), ITEM(100), ITEM(150), ITEM(120)], collections: [], rotateMs: 6000 }
				: { banners: [], featured: [], collections: [], rotateMs: 6000 };
			case "creators": return { creators: CREATORS.map(creatorJson) };
			case "creator": {
				const c = CREATORS.find((x) => x.handle === request.handle);
				if (!c) return { error: "not_found" };
				return { creator: creatorJson(c), items: c.owns.map((n) => byN(n)).filter(Boolean).map((i) => storeItem(i, ITEMS.includes(i))), featured: [], sections: [] };
			}
			case "storeArt": return storeArt(String(request.id));
			case "storeBuy": return storeBuy(request);
			case "giftLink": return { url: `https://store.flintclient.com/cosmetics/x/?for=gift&to=${encodeURIComponent(String(request.to ?? ""))}` };
			case "skinsList": return { skins: skinList };
			case "skinAdd": return skinAdd(request);
			case "skinArt": {
				const bytes = skinFiles.get(request.id);
				return bytes ? { png: b64(bytes) } : { error: "That skin isn't in your list any more." };
			}
			case "skinApply": {
				if (!skinFiles.has(request.id)) return { error: "That skin isn't in your list any more." };
				applied.push({ id: request.id, variant: request.variant, at: Date.now() });
				log(`  (mock) skinApply recorded only, nothing sent to Minecraft: ${request.id.slice(0, 12)} ${request.variant}`);
				return { applied: request.id, variant: request.variant };
			}
			case "skinRemove": {
				skinList = skinList.filter((s) => s.id !== request.id);
				skinFiles.delete(request.id);
				return { skins: skinList };
			}
		}
	}
	switch (request.op) {
		case "accounts": return flag("--accounts-demo") ? { active: "f1e7a00000004000800000000000f1a7", accounts: [
			{ uuid: "f1e7a00000004000800000000000f1a7", username: "FlintQA", offline: false },
			{ uuid: "0d3a1f7c9b2e4c6d8e1f2a3b4c5d6e7f", username: "DemonAlt", offline: false },
			{ uuid: "7a6b5c4d3e2f40918a7b6c5d4e3f2a1b", username: "IconicPractice", offline: true },
		], signIn: { state: "idle" } } : { active: null, accounts: [], signIn: { state: "idle" } };
		case "showAccounts": return {};
		case "partners": return { source: "network", problem: null, servers: PARTNERS.filter((p) => p.kind === "minecraft_server").length, partners: PARTNERS };
		case "partnerArt": {
			const bytes = art.get(request.sha);
			return bytes ? { type: "png", data: b64(bytes) } : { error: "not found" };
		}
		case "partnerJoin": {
			const p = PARTNERS.find((x) => x.id === request.id);
			if (!p || p.kind !== "minecraft_server") return { error: "This partner isn't listed any more. Open Library → Partnerships to see the current listings." };
			if (!p.joinable) return { error: `${p.name} doesn't take Minecraft ${request.version}. Pick a profile on a version it lists.` };
			return { name: p.name, address: joinAddress };
		}
		case "showcase": return { rotateMs: 6000, slides: SLIDES.map(({ png: _, ...s }) => s) };
		case "showcaseArt": {
			const s = SLIDES.find((x) => x.id === request.id);
			return s ? { type: "png", data: b64(s.png) } : { error: "not found" };
		}
		case "community": return community();
		case "rewardArt": return request.id === CAPE_ID ? { png: b64(CAPE) } : { error: "This reward isn't in the Flint Store's community rewards." };
		case "discordLink": return { state: "off" };
		case "friends": {
			const uuid = String(request.playing ?? "");
			const ALEX = "ec561538f3fd461daff5086b22154bce";
			const typingFile = option("--typing-file", null);
			const typing = typingFile && fs.existsSync(typingFile) ? [ALEX] : [];
			const chat = request.chat ? { with: String(request.chat), loaded: true, more: false, messages: [...chatLog(String(request.chat), uuid)] } : undefined;
			return { configured: true, phase: "ready", me: me(uuid), typing, ...(chat ? { chat } : {}), friends: [
				{ uuid: "ec561538f3fd461daff5086b22154bce", name: "Alex", status: "online", inGame: true, lastSeen: null, pinned: true, unread: 0 },
				{ uuid: "1b0e5c7a2f3d4e6b8c9d0a1b2c3d4e5f", name: "Steve", status: "offline", inGame: false, lastSeen: Date.now() - 3 * 3600_000, pinned: false, unread: 0 },
			], incoming: [], outgoing: [], offline: false, stale: false, error: null, syncedAt: Date.now() };
		}
		case "friendsAction": {
			const action = request.action ?? {};
			if (action.kind === "settings") {
				if (action.lastSeen) settings.lastSeen = action.lastSeen;
				if (action.gifts) settings.gifts = action.gifts;
				return { me: me(String(request.playing ?? "")) };
			}
			if (action.kind === "send") {
				// As social/game.rs: the stored message back; the friend answers a moment later (the chat's next sync shows it).
				const playing = String(request.playing ?? "");
				const to = String(action.to ?? "");
				const log = chatLog(to, playing);
				const message = { id: log.length + 1, from: playing, to, body: String(action.body ?? ""), sensitive: !!action.sensitive, at: Date.now(), read: false };
				log.push(message);
				setTimeout(() => log.push({ id: log.length + 1, from: to, to: playing, body: `got it: ${message.body}`, sensitive: false, at: Date.now(), read: false }), 1500);
				return { message };
			}
			return {};
		}
		case "cosmetics": return { error: "Sign in to the Flint Store in the Flint app (its Store page) to wear your cosmetics here." };
		case "badges": return { badges: null, badge: null };
		case "media": return { error: "busy" };
		case "theme": {
			const font = appFont();
			return font ? { theme: appTheme(), font } : { theme: appTheme() };
		}
		case "setTheme": {
			if (!THEMES.includes(request.theme)) return { error: "bad request" };
			theme = request.theme;
			if (themeFile) fs.writeFileSync(themeFile, theme);
			return {};
		}
		case "setFont": {
			// The game's in-game Font picker tells the app its choice (default/minecraft/sora); the app persists it.
			if (!["default", "minecraft", "sora"].includes(request.font)) return { error: "bad request" };
			if (fontFile) fs.writeFileSync(fontFile, request.font);
			return {};
		}
		default: return { error: "bad request" };
	}
}

const server = net.createServer((socket) => {
	let line = "";
	socket.setEncoding("utf8");
	socket.on("data", async (data) => {
		line += data;
		const end = line.indexOf("\n");
		if (end < 0) return;
		let reply;
		try {
			const request = JSON.parse(line.slice(0, end));
			if (request.secret !== secret) reply = { ok: false, error: "unauthorized" };
			else {
				const { secret: _, v, ...shown } = request;
				const body = await answer(request);
				reply = body.error ? { ok: false, error: body.error } : { ok: true, ...body };
				const fields = Object.entries(shown).filter(([k]) => k !== "op").map(([k, v]) => `${k}=${typeof v === "object" ? JSON.stringify(v) : v}`).join(" ");
				log(`${request.op}${fields ? " " + fields : ""} -> ${reply.ok ? "ok" : reply.error}`);
			}
		} catch {
			reply = { ok: false, error: "bad request" };
		}
		socket.end(JSON.stringify(reply) + "\n");
	});
	socket.on("error", () => {});
});
server.listen(port, "127.0.0.1", () => {
	console.log(`FLINT_LAUNCHER_LINK=127.0.0.1:${port}`);
	console.log(`FLINT_LAUNCHER_LINK_SECRET=${secret}`);
	if (logFile) fs.writeFileSync(logFile + ".env", `FLINT_LAUNCHER_LINK=127.0.0.1:${port}\nFLINT_LAUNCHER_LINK_SECRET=${secret}\n`);
	log(`mock game link up: ${PARTNERS.length} partners, ${SLIDES.length} slides, community ${joined ? "joined" : "not joined"}`);
});
