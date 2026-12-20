// Dev-only (Windows): runs one scripted QA tour of Flint inside a real Minecraft 1.8.9, in an isolated game folder: the
// 1.8.9 counterpart of run_qa_windows.mjs. It launches the way the Flint app does for 1.8.9: Mojang's own 1.8.9 (its
// libraries, LWJGL 2 natives, assets and Java 8, jre-legacy) with the official Fabric Loader from Ornithe's meta (its
// launcher profile for 1.8.9: Calamus intermediary gen 2 and Fabric's libraries, which win over vanilla's of the same key).
// Like the app, it runs Flint's 1.8.9 on Mojang's Java 21 (java-runtime-delta); --java 8 runs Mojang's Java 8 (jre-legacy),
// as --no-runtime baselines do by default.
//
// usage: node qa/run_qa_189.mjs SCRIPT RUN [--game NAME] [--reuse] [--size WxH] [--gui N] [--timeout S] [--front]
//        [--no-runtime] [--mods DIR] [--options K:V,K:V] [--java 8|21]
//
// - Build first (from game-runtime): ./gradlew -p legacy189 build && ./gradlew -p qa/legacy189 build
// - Game folders and results live in %USERPROFILE%\FlintQA (games\<game>, runs\<run>), never in the owner's profiles; the
//   game's files come from %USERPROFILE%\FlintQA\mc-cache, every one checked against its publisher's sha1 (Mojang's version
//   file and manifest; Fabric's and Ornithe's mavens publish a .sha1 beside each jar the profile lists without one).
// - Mods: Flint's 1.8.9 runtime (build/mc-1.8.9/libs) and the QA tour (qa/build/mc-1.8.9/libs); --no-runtime leaves Flint
//   out (the baseline for FPS comparisons); --mods adds every jar in DIR.
// - Only one game runs at a time on this machine: the runner creates %USERPROFILE%\FlintQA\game.lock exclusively before
//   launching and deletes it when the game exits. A lock younger than 15 minutes means another game is running: wait and
//   retry. An older one is stale and is taken over.
// - Offline QA identity ("FlintQA", access token 0). Muted. The window is kept behind the owner's windows unless --front.
// Prints every "QA PASS/FAIL/FPS" line and the summary; exit code 0 when the tour finished with no failures.
import { spawn, spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { aotPlan, buildCache } from "./aot_cache.mjs";
import { attestEnv } from "./tools/attest.mjs";
import { cachedJavaRuntime, fetchBytes, download, resolve, rulesAllow, mavenPath, libraryKey, sha1Matches, sha1Of } from "./mc_cache.mjs";

const HERE = path.dirname(fileURLToPath(import.meta.url));
const REPO = path.resolve(HERE, "..", "..");
// The installed app's data ("Flint Client"; older versions of Flint kept it in "com.flintclient.desktop").
const APP_DATA = ["Flint Client", "com.flintclient.desktop"].map((name) => path.join(process.env.APPDATA, name)).find((dir) => fs.existsSync(dir))
	?? path.join(process.env.APPDATA, "Flint Client");
const GAME_ROOT = path.join(APP_DATA, "minecraft");
const QA_ROOT = path.join(os.homedir(), "FlintQA");
const CACHE_ROOT = path.join(QA_ROOT, "mc-cache");
// FLINTQA_GAME_LOCK=game2.lock: a functional run beside another game (the machine's second game lock, 12-17).
const LOCK = path.join(QA_ROOT, process.env.FLINTQA_GAME_LOCK || "game.lock");
const LOCK2 = path.join(QA_ROOT, "game2.lock");
// A measured run waiting for game2.lock says so here (pid, run, time), so functional runs leave game2.lock to it.
const WANT2 = path.join(QA_ROOT, "game2.want");
// Touched every minute while held; one untouched for 45 minutes is a crashed runner's.
const LOCK_STALE_MS = 45 * 60 * 1000;
const VERSION = JSON.parse(fs.readFileSync(path.join(REPO, "app", "package.json"), "utf8")).version;
const MC = "1.8.9";
const LOADER = "0.20.1";
const MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
const ORNITHE_PROFILE = `https://meta.ornithemc.net/v3/versions/fabric-loader/${MC}/${LOADER}/profile/json`;
const ORNITHE_LIBRARIES = `https://meta.ornithemc.net/v3/versions/libraries/${MC}`;
const ASSETS = "https://resources.download.minecraft.net";
const RUNTIME_JAR = path.join(REPO, "game-runtime", "build", `mc-${MC}`, "libs", `flint-game-runtime-${VERSION}+${MC}.jar`);
const QA_JAR = path.join(HERE, "build", `mc-${MC}`, "libs", `flint-qa-1.0.0+${MC}.jar`);
const BACKGROUND = path.join(HERE, "tools", "background.ps1");
const TAR = path.join(process.env.SystemRoot, "System32", "tar.exe");
// 1.8.9's options.txt keys. 260 frames is "Unlimited"; the master volume 0 mutes the game.
const FRESH_OPTIONS = ["fullscreen:false", "pauseOnLostFocus:false", "soundCategory_master:0.0", "renderDistance:8", "enableVsync:false",
	"maxFps:260", "snooperEnabled:false", "lang:en_US", "guiScale:2", "fboEnable:true", "useVbo:true"];

const log = (message) => console.log("[qa] " + message);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function parseArgs(argv) {
	const args = { positional: [], timeout: 600 };
	for (let i = 0; i < argv.length; i++) {
		const a = argv[i];
		if (a === "--reuse") args.reuse = true;
		else if (a === "--front") args.front = true;
		else if (a === "--no-runtime") args.noRuntime = true;
		else if (["--game", "--size", "--gui", "--timeout", "--mods", "--options", "--java", "--mc"].includes(a)) args[a.slice(2)] = argv[++i];
		else args.positional.push(a);
	}
	if (args.positional.length !== 2) throw new Error("usage: run_qa_189.mjs SCRIPT RUN [--game NAME] [--reuse] [--size WxH] [--gui N] [--timeout S] [--front] [--no-runtime] [--mods DIR] [--options K:V,K:V] [--java 8|21]");
	// --mc: what swap-link.mjs passes every line's runner; this one runs 1.8.9 only.
	if (args.mc !== undefined && args.mc !== MC) throw new Error(`run_qa_189.mjs runs Minecraft ${MC}, not ${args.mc}`);
	if (args.java !== undefined && !["8", "21", "25"].includes(args.java)) throw new Error("--java takes 8, 21 or 25");
	return args;
}

// ---------- the one-game-at-a-time lock ----------

let lockHeld = false;
let lock2Held = false;

/** This runner's line in a lock file. */
const lockLine = (run) => JSON.stringify({ pid: process.pid, run, at: new Date().toISOString() }) + "\n";
const ours = (file) => {
	try {
		return fs.readFileSync(file, "utf8").includes(`"pid":${process.pid},`);
	} catch {
		return false;
	}
};
/** Whether a measured run waits for game2.lock (its game2.want, under 10 minutes old, from another process). */
function wanted() {
	try {
		const age = Date.now() - fs.statSync(WANT2).mtimeMs;
		return age < 10 * 60 * 1000 && !fs.readFileSync(WANT2, "utf8").startsWith(`${process.pid} `);
	} catch {
		return false;
	}
}

async function acquireLock(run) {
	await takeLock(LOCK, run);
	lockHeld = true;
	// Touched every minute while held (one untouched for 45 minutes is a crashed runner's).
	setInterval(() => {
		for (const [file, held] of [[LOCK, lockHeld], [LOCK2, lock2Held]]) {
			try {
				if (held && ours(file)) fs.utimesSync(file, new Date(), new Date());
			} catch {
				// Gone: nothing to keep fresh.
			}
		}
	}, 60000).unref();
	// FLINTQA_MEASURED=1: frame times are measured, so no functional game runs beside it (the machine's rule, 12-17 2:50 AM):
	// holding game.lock, say so in game2.want (functional runs then leave game2.lock alone), take game2.lock as well when it
	// comes free, and measure holding both.
	if (process.env.FLINTQA_MEASURED !== "1" || LOCK === LOCK2) return;
	const want = () => {
		try {
			fs.writeFileSync(WANT2, `${process.pid} ${run} ${new Date().toISOString()}\n`);
		} catch {
			// Tried again in a minute.
		}
	};
	want();
	const keep = setInterval(want, 60000);
	try {
		await takeLock(LOCK2, run);
		lock2Held = true;
	} finally {
		clearInterval(keep);
		try {
			if (fs.readFileSync(WANT2, "utf8").startsWith(`${process.pid} `)) fs.rmSync(WANT2);
		} catch {
			// Already gone.
		}
	}
}

/** Waits until {@code file} can be created (or is stale), then holds it. */
async function takeLock(file, run) {
	fs.mkdirSync(QA_ROOT, { recursive: true });
	for (;;) {
		// A functional run under game2.lock gives way to a measured run that asked for it.
		if (!(file === LOCK2 && process.env.FLINTQA_MEASURED !== "1" && wanted())) {
			try {
				const fd = fs.openSync(file, "wx");
				fs.writeSync(fd, lockLine(run));
				fs.closeSync(fd);
				return;
			} catch (e) {
				if (e.code !== "EEXIST") throw e;
			}
			let age;
			try {
				age = Date.now() - fs.statSync(file).mtimeMs;
			} catch {
				continue; // removed between the two calls: try again at once
			}
			if (age > LOCK_STALE_MS) {
				log(`taking over a stale game lock ${file} (${Math.round(age / 60000)} min old)`);
				fs.writeFileSync(file, lockLine(run));
				return;
			}
			log(`another game holds ${file} (${Math.round(age / 1000)} s old): waiting`);
		} else {
			log(`a measured run asked for ${file} (game2.want): waiting`);
		}
		await sleep(3000);
	}
}

function releaseLock() {
	for (const [file, held] of [[LOCK2, lock2Held], [LOCK, lockHeld]]) {
		try {
			if (held && ours(file)) fs.rmSync(file);
		} catch {
			// Already gone.
		}
	}
	lockHeld = lock2Held = false;
}

// ---------- the game's files ----------

/** Fills in the sha1 of a profile library that lists none, from the .sha1 its maven publishes beside the jar. */
// When the maven doesn't answer: the sha1 remembered beside the cached jar (<jar>.sha1), else a jar already in the cache (it
// was checked against the maven's sha1 when it was downloaded) stands; a jar not in the cache still needs the maven.
async function librarySha1(lib, url, cached) {
	if (lib.sha1) return lib.sha1;
	const remembered = cached + ".sha1";
	try {
		const sha1 = (await fetchBytes(url + ".sha1")).toString("utf8").trim().split(/\s+/)[0];
		if (!/^[0-9a-f]{40}$/.test(sha1)) throw new Error(`no sha1 for ${lib.name}`);
		if (fs.existsSync(cached)) fs.writeFileSync(remembered, sha1);
		return sha1;
	} catch (e) {
		if (fs.existsSync(remembered)) return fs.readFileSync(remembered, "utf8").trim();
		if (fs.existsSync(cached)) {
			console.log(`[qa] ${lib.name}: its maven doesn't answer; using the cached jar (checked when it was downloaded)`);
			return sha1Of(cached);
		}
		throw e;
	}
}

// Mojang's Java runtimes by major version: the app gives Flint's 1.8.9 Java 21 (app/src-tauri/src/runtime.rs JAVA_FOR_LINE).
const JAVA_COMPONENTS = { 8: "jre-legacy", 21: "java-runtime-delta", 25: "java-runtime-epsilon" };

async function gameFiles(javaMajor) {
	const roots = { launcher: GAME_ROOT, cache: CACHE_ROOT };
	const versionRel = path.join("versions", MC, `${MC}.json`);
	const versionFile = path.join(CACHE_ROOT, versionRel);
	if (!fs.existsSync(versionFile)) {
		const manifest = JSON.parse(await fetchBytes(MANIFEST));
		const entry = manifest.versions.find((v) => v.id === MC);
		const found = await resolve(versionRel, entry.sha1, entry.url, roots, log);
		if (found !== versionFile) {
			fs.mkdirSync(path.dirname(versionFile), { recursive: true });
			fs.copyFileSync(found, versionFile);
		}
	}
	const vanilla = JSON.parse(fs.readFileSync(versionFile, "utf8"));

	const profileFile = path.join(CACHE_ROOT, "versions", `fabric-loader-${LOADER}-${MC}-ornithe-gen2`, "profile.json");
	if (!fs.existsSync(profileFile)) {
		log(`downloading Ornithe's Fabric profile for ${MC}`);
		await download(ORNITHE_PROFILE, profileFile, null);
	}
	const fabric = JSON.parse(fs.readFileSync(profileFile, "utf8"));
	if (fabric.inheritsFrom !== `${MC}-vanilla` && fabric.inheritsFrom !== MC) throw new Error(`unexpected inheritsFrom ${fabric.inheritsFrom}`);
	// Ornithe's library upgrades, as the launcher adds them (game.rs add_library_upgrades): a newer log4j in place of Mojang's
	// 2.0-beta9, LWJGL left as Mojang's. Kept beside the profile, so a run goes on while Ornithe's meta can't be reached.
	const upgradesFile = path.join(path.dirname(profileFile), "library-upgrades.json");
	try {
		fs.writeFileSync(upgradesFile, (await fetchBytes(ORNITHE_LIBRARIES)).toString("utf8"));
	} catch (e) {
		if (!fs.existsSync(upgradesFile)) log(`Ornithe's library upgrades can't be had (${e.message}); running without them`);
	}
	if (fs.existsSync(upgradesFile)) {
		const have = new Set(fabric.libraries.map((l) => libraryKey(l.name)));
		for (const up of JSON.parse(fs.readFileSync(upgradesFile, "utf8"))) {
			if (up.name.startsWith("org.lwjgl") || have.has(libraryKey(up.name))) continue;
			fabric.libraries.push({ name: up.name, url: up.url || "https://libraries.minecraft.net/" });
			have.add(libraryKey(up.name));
		}
	}

	const jars = [];
	const keys = new Set();
	for (const lib of fabric.libraries) {
		const rel = mavenPath(lib.name);
		const url = lib.url.replace(/\/?$/, "/") + rel;
		jars.push(await resolve(path.join("libraries", rel), await librarySha1(lib, url, path.join(CACHE_ROOT, "libraries", rel)), url, roots, log));
		keys.add(libraryKey(lib.name));
	}
	const natives = [];
	for (const lib of vanilla.libraries) {
		if (!rulesAllow(lib.rules)) continue;
		const artifact = lib.downloads?.artifact;
		if (artifact?.path && !keys.has(libraryKey(lib.name))) {
			jars.push(await resolve(path.join("libraries", artifact.path), artifact.sha1, artifact.url, roots, log));
		}
		const classifier = lib.natives?.windows?.replace("${arch}", "64");
		const native = classifier && lib.downloads?.classifiers?.[classifier];
		if (native) natives.push(await resolve(path.join("libraries", native.path), native.sha1, native.url, roots, log));
	}
	const client = vanilla.downloads.client;
	const clientJar = await resolve(path.join("versions", MC, `${MC}.jar`), client.sha1, client.url, roots, log);
	jars.push(clientJar);

	const assetsDir = path.join(CACHE_ROOT, "assets");
	const indexRel = path.join("assets", "indexes", `${vanilla.assetIndex.id}.json`);
	const indexFile = await resolve(indexRel, vanilla.assetIndex.sha1, vanilla.assetIndex.url, roots, log);
	if (!indexFile.startsWith(CACHE_ROOT)) {
		fs.mkdirSync(path.dirname(path.join(CACHE_ROOT, indexRel)), { recursive: true });
		fs.copyFileSync(indexFile, path.join(CACHE_ROOT, indexRel));
	}
	let fetched = 0;
	for (const { hash } of Object.values(JSON.parse(fs.readFileSync(indexFile, "utf8")).objects)) {
		const rel = path.join("objects", hash.slice(0, 2), hash);
		const dest = path.join(assetsDir, rel);
		if (fs.existsSync(dest)) continue;
		const theirs = path.join(GAME_ROOT, "assets", rel);
		if (sha1Matches(theirs, hash)) {
			fs.mkdirSync(path.dirname(dest), { recursive: true });
			fs.copyFileSync(theirs, dest + ".part");
			if (sha1Of(dest + ".part") !== hash) throw new Error(`asset copy damaged: ${rel}`);
			fs.renameSync(dest + ".part", dest);
		} else {
			await download(`${ASSETS}/${hash.slice(0, 2)}/${hash}`, dest, hash);
		}
		fetched++;
	}
	if (fetched) log(`assets ${vanilla.assetIndex.id}: ${fetched} added to the cache`);
	const java = await cachedJavaRuntime(JAVA_COMPONENTS[javaMajor],
		{ launcherRuntimes: path.join(APP_DATA, "runtimes"), cache: CACHE_ROOT }, log);
	return { vanilla, fabric, jars, natives, clientJar, assetsDir, java };
}

// ---------- the game folder ----------

function prepare(game, args, files) {
	const fresh = !fs.existsSync(game);
	if (!fresh && !args.reuse) throw new Error(`game folder exists: ${game} (use --reuse)`);
	const mods = path.join(game, "mods");
	fs.mkdirSync(mods, { recursive: true });
	// FLINTQA_KEEP_MODS=1: the folder as it is (Instant Swap's standby game, swap-link.mjs: the first game runs from it, its
	// natives loaded and its mods in use, and the Library added mods to it).
	if (process.env.FLINTQA_KEEP_MODS === "1") return path.join(game, "natives");
	for (const f of fs.readdirSync(mods)) fs.rmSync(path.join(mods, f));
	const jars = args.noRuntime ? [[QA_JAR, "flint-qa.jar"]] : [[RUNTIME_JAR, "flint-runtime.jar"], [QA_JAR, "flint-qa.jar"]];
	if (args.mods) {
		for (const f of fs.readdirSync(args.mods)) if (f.endsWith(".jar")) jars.push([path.join(args.mods, f), f]);
	}
	for (const [src, name] of jars) {
		if (!fs.existsSync(src)) throw new Error("missing jar: " + src);
		fs.copyFileSync(src, path.join(mods, name));
	}
	// LWJGL 2's natives, unpacked from their jars (META-INF left out), as the launcher does.
	const natives = path.join(game, "natives");
	fs.rmSync(natives, { recursive: true, force: true });
	fs.mkdirSync(natives, { recursive: true });
	for (const jar of files.natives) {
		const r = spawnSync(TAR, ["-xf", jar, "-C", natives, "--exclude", "META-INF"], { encoding: "utf8" });
		if (r.status !== 0) throw new Error(`couldn't unpack ${jar}: ${r.stderr}`);
	}
	const options = path.join(game, "options.txt");
	let lines = fs.existsSync(options) ? fs.readFileSync(options, "utf8").split(/\r?\n/).filter(Boolean) : [...FRESH_OPTIONS];
	const set = (key, value) => (lines = lines.filter((l) => !l.startsWith(key + ":")).concat(`${key}:${value}`));
	if (args.gui !== undefined) set("guiScale", args.gui);
	for (const kv of (args.options ?? "").split(",").filter(Boolean)) set(kv.slice(0, kv.indexOf(":")), kv.slice(kv.indexOf(":") + 1));
	fs.writeFileSync(options, lines.join("\n") + "\n");
	return natives;
}

function argv(game, natives, out, script, args, files) {
	const { vanilla, fabric } = files;
	const jvm = ["-Xmx2G", "-Xms512M", `-Djava.library.path=${natives}`, "-Dminecraft.launcher.brand=flint-qa", ...(fabric.arguments?.jvm ?? []),
		...(process.env.FLINTQA_JVM ? process.env.FLINTQA_JVM.split(" ").filter(Boolean) : []),
		`-Dflintqa.script=${script}`, `-Dflintqa.out=${out}`,
		// FLINTQA_CP: extra jars on the class path (the launcher-provisioned Recap encoder, say), ";"-separated (as run_qa_windows.mjs).
		"-cp", [...files.jars, ...(process.env.FLINTQA_CP ? process.env.FLINTQA_CP.split(";").filter(Boolean) : [])].join(";")];
	// FLINTQA_USER / FLINTQA_UUID: another offline identity (two QA clients in one world need two names), as run_qa_windows.mjs.
	const game_ = ["--username", process.env.FLINTQA_USER || "FlintQA", "--version", fabric.id, "--gameDir", game, "--assetsDir", files.assetsDir,
		"--assetIndex", vanilla.assetIndex.id, "--uuid", (process.env.FLINTQA_UUID || "f1e7a00000004000800000000000f1a7").replaceAll("-", ""), "--accessToken", "0", "--userProperties", "{}",
		"--userType", "legacy"];
	if (args.size) {
		const [w, h] = args.size.split("x");
		game_.push("--width", w, "--height", h);
	}
	return [files.java, [...jvm, fabric.mainClass, ...game_]];
}

async function main() {
	const args = parseArgs(process.argv.slice(2));
	const [scriptArg, run] = args.positional;
	const game = path.join(QA_ROOT, "games", args.game || run);
	const out = path.join(QA_ROOT, "runs", run);
	fs.rmSync(out, { recursive: true, force: true });
	fs.mkdirSync(out, { recursive: true });
	const javaMajor = Number(args.java ?? (args.noRuntime ? 8 : 21));
	const files = await gameFiles(javaMajor);
	log(`Java ${javaMajor} (${JAVA_COMPONENTS[javaMajor]})`);
	const natives = prepare(game, args, files);
	const script = path.resolve(scriptArg);
	fs.copyFileSync(script, path.join(out, "script.txt"));
	let [java, javaArgs] = argv(game, natives, out, script, args, files);
	// FLINTQA_AOT=DIR (Java 25): the start-up cache, as in run_qa_windows.mjs.
	const aot = process.env.FLINTQA_AOT ? aotPlan(process.env.FLINTQA_AOT, MC, javaArgs, files.clientJar) : null;
	if (aot) {
		javaArgs = aot.args;
		log("start-up cache: " + aot.note);
	}
	const logPath = path.join(out, "game.log");
	// FLINTQA_NO_LOCK=1: a second game beside the first (Instant Swap's standby game, started by swap-link.mjs).
	if (process.env.FLINTQA_NO_LOCK !== "1") await acquireLock(run);
	for (const signal of ["SIGINT", "SIGTERM", "SIGBREAK"]) process.on(signal, () => (releaseLock(), process.exit(130)));
	process.on("exit", releaseLock);
	const logFd = fs.openSync(logPath, "w");
	log(`launching ${run} in ${game}`);
	// A genuine Flint launch (signed right after the lock: a signature is only accepted for 10 minutes); FLINTQA_ATTEST=off: foreign.
	const env = attestEnv(game, "1.8.9");
	const proc = spawn(java, javaArgs, { cwd: game, env, stdio: ["ignore", logFd, logFd], windowsHide: false });
	let exited = null;
	proc.on("exit", (code) => (exited = code));
	// FLINTQA_PRIORITY=idle: a standby game's priority, below normal as the launcher now starts one (swap.rs; idle starved it).
	if (process.env.FLINTQA_PRIORITY === "idle") {
		spawnSync("powershell", ["-NoProfile", "-Command", `(Get-Process -Id ${proc.pid}).PriorityClass = "BelowNormal"`], { windowsHide: true });
	}
	if (!args.front) {
		spawn("powershell", ["-NoProfile", "-ExecutionPolicy", "Bypass", "-File", BACKGROUND, String(proc.pid)], { stdio: "ignore", windowsHide: true });
	}
	const start = Date.now();
	let result = "TIMEOUT";
	for (;;) {
		await sleep(500);
		if (exited !== null) {
			result = `EXITED ${exited}`;
			break;
		}
		if (Date.now() - start > args.timeout * 1000) {
			proc.kill();
			await sleep(1500);
			break;
		}
	}
	fs.closeSync(logFd);
	if (aot?.record && exited === 0) buildCache(java, aot, log);
	releaseLock();
	const lines = [...fs.readFileSync(logPath, "utf8").matchAll(/QA (.*?)(?:\]\]>|$)/gm)].map((m) => m[1]);
	fs.writeFileSync(path.join(out, "tour.log"), lines.join("\n") + "\n");
	const shots = path.join(out, "screenshots");
	log(`result ${result} after ${Math.round((Date.now() - start) / 1000)} s; screenshots: ${fs.existsSync(shots) ? fs.readdirSync(shots).length : 0}`);
	let failed = 0;
	let finished = false;
	for (const body of lines) {
		if (/^(PASS|FAIL|DONE|FPS)/.test(body)) log("  " + body);
		failed += body.startsWith("FAIL") ? 1 : 0;
		finished ||= body.startsWith("DONE");
	}
	process.exit(finished && failed === 0 ? 0 : 1);
}

main().catch((e) => {
	releaseLock();
	console.error("[qa] " + e.message);
	process.exit(2);
});
