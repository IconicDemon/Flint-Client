// Flint compatibility matrix: every Flint line x every popular mod set that exists for it, each a hidden, muted QA tour
// (title -> new world -> Right Shift menu -> close -> F11 twice -> quit). PASS/FAIL with the crash reason, table in RUNS/compat-<stamp>.
//
//   node run-matrix.mjs [--worktree DIR] [--lines 1.21.11,26.3] [--sets vulkan,sodium-iris] [--fetch-only] [--out DIR]
//
// Mods come from Modrinth's API (newest Fabric build for the exact Minecraft version, required dependencies resolved the same
// way), sha512-checked, cached under FlintQA\mc-cache\compat-mods\<project>\<file>. Runs one game at a time inside heavy-slot,
// on the hidden desktop (r8-custom-mods\hidden-desktop.ps1), muted (options volume 0 + mute-loop.ps1), APPDATA redirected to
// FlintQA\no-appdata (never the owner's Flint Client), game folder deleted after each run.
import { spawnSync, spawn } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

const QA = process.env.FLINT_QA ?? `${process.env.USERPROFILE ?? process.env.HOME}/FlintQA`;
const CACHE = `${QA}/mc-cache/compat-mods`;
const HERE = `${QA}/scripts/compat`;
const UA = "flint-qa-compat-matrix/1.0";
const arg = (name, dflt) => {
	const i = process.argv.indexOf(name);
	return i > 0 ? process.argv[i + 1] : dflt;
};
const WORKTREE = arg("--worktree", process.env.FLINT_WORKTREE ?? process.cwd());
const LINES = arg("--lines", "26.3,26.2,26.1.2,1.21.11,1.21.10,1.21.1,1.19.2,1.19,1.8.9").split(",");
const SET_FILTER = arg("--sets", null)?.split(",");
const STAMP = new Date().toISOString().replace(/[-:]/g, "").slice(0, 13);
const OUT = arg("--out", `${QA}/runs/compat-${STAMP}`);
// --no-flint: the same sets without Flint's runtime (a baseline: is a failure the other mod's own?).
const NO_FLINT = process.argv.includes("--no-flint");

// Mod sets: Modrinth project slugs. Optional members (Indium) are added only when Modrinth has a build for the version.
const SETS = {
	"sodium-iris": { mods: ["sodium", "iris"], optional: ["indium"] },
	"sodium-extras": { mods: ["sodium", "sodium-extra", "reeses-sodium-options"] },
	vulkan: { mods: ["vulkanmod"] },
	// Performance set: every member that has a build for the version (ModernFix stops at 1.21.1, say); at least two.
	perf: { mods: [], optional: ["lithium", "ferrite-core", "modernfix", "immediatelyfast", "entityculling", "moreculling"], min: 2, modern: true },
	// 1.8.9 (Ornithe): the optimisation mods built for it.
	ornithe: { mods: [], optional: ["alternate-current", "ksyxis", "crashpatch", "asynclogger", "entityculling"], min: 1, only: "1.8.9" },
};
// Indium is only for Sodium before 0.6 with Fabric API renderers; Flint brings no Fabric API, so it is never required: only
// added when it exists for the version, as a player's set would have it.
const LOADER_OF = (line) => (line === "1.8.9" ? ["ornithe", "legacy-fabric", "fabric"] : ["fabric"]);

async function api(url) {
	for (let attempt = 0; ; attempt++) {
		const r = await fetch("https://api.modrinth.com/v2" + url, { headers: { "User-Agent": UA } });
		if (r.ok) return r.json();
		if (r.status === 404) return null;
		if (attempt > 3) throw new Error(`modrinth ${r.status} ${url}`);
		await new Promise((res) => setTimeout(res, 2000 * (attempt + 1)));
	}
}

const versionCache = new Map();
// The newest build of a project for exactly this Minecraft version and loader (release preferred over beta/alpha only when
// both exist at the same top; Modrinth lists newest first).
async function newest(project, mc) {
	const key = `${project}@${mc}`;
	if (versionCache.has(key)) return versionCache.get(key);
	const loaders = LOADER_OF(mc);
	const q = `?loaders=${encodeURIComponent(JSON.stringify(loaders))}&game_versions=${encodeURIComponent(JSON.stringify([mc]))}`;
	const list = (await api(`/project/${project}/version${q}`)) ?? [];
	const pick = list.find((v) => v.version_type === "release") ?? list[0] ?? null;
	versionCache.set(key, pick);
	return pick;
}

async function download(project, version) {
	const file = version.files.find((f) => f.primary) ?? version.files[0];
	const dir = path.join(CACHE, project);
	const dest = path.join(dir, file.filename);
	const sha = (buf) => crypto.createHash("sha512").update(buf).digest("hex");
	if (fs.existsSync(dest) && sha(fs.readFileSync(dest)) === file.hashes.sha512) return dest;
	fs.mkdirSync(dir, { recursive: true });
	const r = await fetch(file.url, { headers: { "User-Agent": UA } });
	if (!r.ok) throw new Error(`download ${r.status} ${file.url}`);
	const buf = Buffer.from(await r.arrayBuffer());
	if (sha(buf) !== file.hashes.sha512) throw new Error(`sha512 mismatch for ${file.filename}`);
	fs.writeFileSync(dest, buf);
	return dest;
}

// A set's jars for a version (with required dependencies), or null when a member has no build for it.
// One project with its required dependencies (newest build of each for mc), or null when any has none.
async function closure(project, mc) {
	const out = new Map();
	const queue = [project];
	while (queue.length) {
		const p = queue.shift();
		if (out.has(p)) continue;
		const v = await newest(p, mc);
		if (!v) return { missing: p };
		out.set(p, v);
		for (const d of v.dependencies ?? []) {
			if (d.dependency_type !== "required" || !d.project_id) continue;
			const proj = await api(`/project/${d.project_id}`);
			if (proj) queue.push(proj.slug);
		}
	}
	return { out };
}

async function resolveSet(set, mc) {
	const jars = new Map();
	const notes = [];
	const members = [...SETS[set].mods.map((p) => [p, true]), ...(SETS[set].optional ?? []).map((p) => [p, false])];
	for (const [project, required] of members) {
		// Indium is for Sodium before 0.6 (1.20.x and older); newer Sodium has the renderer API itself and Indium breaks it.
		if (project === "indium" && !/^1.(19|20)/.test(mc)) continue;
		const c = await closure(project, mc);
		if (c.missing) {
			if (required) return { missing: c.missing };
			continue;
		}
		for (const [p, v] of c.out) {
			if (jars.has(p)) continue;
			jars.set(p, { version: v.version_number, file: await download(p, v) });
			notes.push(`${p} ${v.version_number}`);
		}
	}
	const min = SETS[set].min ?? 0;
	const names = [...SETS[set].mods, ...(SETS[set].optional ?? [])];
	if (min && names.filter((p) => jars.has(p)).length < min) return { missing: `${min} of ${names.join("/")}` };
	const absent = names.filter((p) => !jars.has(p));
	if (absent.length && min) notes.push(`(none for this version: ${absent.join(", ")})`);
	return { jars, notes };
}

const TOUR = `# compat matrix tour: title, a new world, the Right Shift menu open and closed, F11 there and back, quit.
wait-title 420
sleep 3
shot 01-title
create-world compat
wait-world 420 4
sleep 4
shot 02-world
press key.keyboard.right.shift down
sleep 0.1
press key.keyboard.right.shift up
sleep 3
screen
expect-screen HudPageScreen 8
shot 03-menu
press key.keyboard.escape down
sleep 0.1
press key.keyboard.escape up
sleep 2
expect-null-screen 5
press key.keyboard.f11 down
press key.keyboard.f11 up
sleep 4
window-size
shot 04-fullscreen
press key.keyboard.f11 down
press key.keyboard.f11 up
sleep 4
window-size
shot 05-windowed
quit
`;
const TOUR_189 = TOUR.replace("expect-screen HudPageScreen 8", "sleep 1").replace(/press key\.keyboard\.f11 (down|up)\n/g, (m, d) => (d === "down" ? "call com.flintclient.qa.legacy.QaFullscreen189.f11\n" : ""));

function sh(cmd, opts = {}) {
	return spawnSync("bash", ["-c", cmd], { encoding: "utf8", ...opts });
}

// The game's first real failure: a mixin apply error, an incompatible-mods screen, a crash report's description, an exception.
function reason(runDir, gameDir) {
	const log = fs.existsSync(`${runDir}/game.log`) ? fs.readFileSync(`${runDir}/game.log`, "utf8") : "";
	const pats = [
		/Mixin apply for mod \S+ failed[^\n]*/,
		/InvalidInjectionException[^\n]*/,
		/Incompatible mods? found[^\n]*(?:\n[^\n]*){0,4}/,
		/net\.fabricmc\.loader\.impl\.FormattedException[^\n]*/,
		/Mod resolution failed[^\n]*(?:\n[^\n]*){0,3}/,
		/Description: [^\n]*\n\n[^\n]*/,
		/QA FAIL[^\n]*/,
		/Exception in thread[^\n]*/,
		/Caused by: [^\n]*/,
	];
	if (/A fatal error has been detected by the Java Runtime/.test(log) && fs.readdirSync(runDir).some((f) => f.startsWith("hs_err_pid"))) pats.length = 3;
	for (const p of pats) {
		const m = log.match(p);
		if (m) return m[0].replace(/\s+/g, " ").slice(0, 400);
	}
	// A JVM crash: its first Java frame (from the hs_err log kept in the run folder).
	const hs = fs.readdirSync(runDir).find((f) => f.startsWith("hs_err_pid"));
	if (hs) {
		const text = fs.readFileSync(`${runDir}/${hs}`, "utf8");
		const frame = text.match(/^[jJ] +\S+/m)?.[0] ?? text.match(/Problematic frame:\r?\n# ([^\r\n]*)/)?.[1] ?? "";
		return `JVM crash (${hs}): ${frame}`.slice(0, 400);
	}
	const crashDir = `${runDir}/crash-reports`;
	if (fs.existsSync(crashDir)) for (const f of fs.readdirSync(crashDir)) return "crash report " + f;
	return log ? "no DONE in tour (see game.log)" : "no game.log";
}

async function runOne(line, set, jars) {
	const run = `compat-${line}-${set}${NO_FLINT ? "-base" : ""}`.replace(/\./g, "_");
	const modsDir = `${QA}/games/${run}-mods`;
	fs.rmSync(modsDir, { recursive: true, force: true });
	fs.mkdirSync(modsDir, { recursive: true });
	for (const { file } of jars.values()) fs.copyFileSync(file, path.join(modsDir, path.basename(file)));
	const tour = `${HERE}/tour-${line === "1.8.9" ? "189" : "modern"}.txt`;
	const gameDir = `${QA}/games/${run}`;
	fs.rmSync(gameDir, { recursive: true, force: true });
	// VulkanMod: its fullscreen as a window over the monitor, never an exclusive display-mode change.
	if (set === "vulkan") {
		fs.mkdirSync(`${gameDir}/config`, { recursive: true });
		fs.writeFileSync(`${gameDir}/config/vulkanmod_settings.json`, JSON.stringify({ windowedFullscreen: true }));
	}
	const g = `${WORKTREE}/game-runtime`;
	const runner = line === "1.8.9"
		? `node qa/run_qa_189.mjs "${tour}" ${run} --game ${run} --reuse --size 1280x720 --timeout 900 --mods "${modsDir}"${NO_FLINT ? " --no-runtime" : ""}`
		: `node qa/run_qa_windows.mjs "${tour}" ${run} --mc ${line} --game ${run} --reuse --size 1280x720 --timeout 900 --mods "${modsDir}"${NO_FLINT ? " --no-runtime" : ""}`;
	const runnerLog = `${QA}/runs/${run}-runner.log`;
	const mute = spawn("powershell", ["-NoProfile", "-ExecutionPolicy", "Bypass", "-File", `${QA}/scripts/cosmperf/mute-loop.ps1`, "-Game", run, "-Seconds", "1000"],
		{ stdio: "ignore", windowsHide: true });
	// The run as a .cmd file: heavy-slot joins its arguments with spaces, so the hidden desktop gets one plain path.
	const win = (s) => s.split("/").join("\\");
	const cmdFile = `${QA}/games/${run}.cmd`;
	fs.writeFileSync(cmdFile, ["@echo off", `cd /d ${win(g)}`, `set APPDATA=${win(QA)}\\no-appdata`, "set FLINTQA_JVM=-Dflint.qa.noGrab=true", "set FLINTQA_LOCK_POLL_MS=1000", runner].join("\r\n") + "\r\n");
	const started = Date.now();
	const r = spawnSync("node", [`${QA}/scripts/heavy-slot.mjs`, "--label", `compat-${run}`, "--", "powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File",
		`${QA}/scripts/r8-custom-mods/hidden-desktop.ps1`, "-CommandLine", `"cmd /c ${win(cmdFile)}"`, "-Log", win(runnerLog)], { encoding: "utf8" });
	try {
		spawnSync("taskkill", ["/F", "/T", "/PID", String(mute.pid)], { stdio: "ignore" });
	} catch {}
	const runDir = `${QA}/runs/${run}`;
	const tourLog = fs.existsSync(`${runDir}/tour.log`) ? fs.readFileSync(`${runDir}/tour.log`, "utf8") : "";
	const done = /^DONE failures=0/m.test(tourLog);
	// Keep what explains a failure before the game folder goes: JVM crash logs and Minecraft's crash reports.
	for (const f of fs.existsSync(gameDir) ? fs.readdirSync(gameDir) : []) if (/^hs_err_pid[0-9]+[.]log$/.test(f)) fs.copyFileSync(`${gameDir}/${f}`, `${runDir}/${f}`);
	if (fs.existsSync(`${gameDir}/crash-reports`)) fs.cpSync(`${gameDir}/crash-reports`, `${runDir}/crash-reports`, { recursive: true });
	const why = done ? "" : reason(runDir, gameDir);
	const secs = Math.round((Date.now() - started) / 1000);
	fs.rmSync(cmdFile, { force: true });
	fs.rmSync(gameDir, { recursive: true, force: true });
	fs.rmSync(modsDir, { recursive: true, force: true });
	return { result: done ? "PASS" : "FAIL", reason: why, secs, exit: r.status };
}

async function main() {
	fs.mkdirSync(OUT, { recursive: true });
	fs.writeFileSync(`${HERE}/tour-modern.txt`, TOUR);
	fs.writeFileSync(`${HERE}/tour-189.txt`, TOUR_189);
	// Several invocations can share one --out: rows of other lines and sets are kept, a re-run replaces its own.
	const ALL_LINES = ["26.3", "26.2", "26.1.2", "1.21.11", "1.21.10", "1.21.1", "1.19.2", "1.19", "1.8.9"];
	const old = fs.existsSync(`${OUT}/results.json`) ? JSON.parse(fs.readFileSync(`${OUT}/results.json`, "utf8")) : [];
	const rows = [];
	const save = () => {
		const mine = new Set(rows.map((r) => r.line + "|" + r.set));
		const all = [...old.filter((r) => !mine.has(r.line + "|" + r.set)), ...rows];
		const order = (r) => ALL_LINES.indexOf(r.line) * 10 + Object.keys(SETS).indexOf(r.set);
		all.sort((a, b) => order(a) - order(b));
		fs.writeFileSync(`${OUT}/results.json`, JSON.stringify(all, null, 1));
		const table = ["| line | set | result | reason / mods |", "|---|---|---|---|",
			...all.map((r) => `| ${r.line} | ${r.set} | ${r.result} | ${(r.reason || r.mods || "").split("|").join("/")} |`)].join("\n");
		fs.writeFileSync(`${OUT}/matrix.md`, table + "\n");
		return table;
	};
	const plan = [];
	for (const line of LINES) {
		for (const set of Object.keys(SETS)) {
			if (SET_FILTER && !SET_FILTER.includes(set)) continue;
			if ((SETS[set].only && SETS[set].only !== line) || (SETS[set].modern && line === "1.8.9")) continue;
			const res = await resolveSet(set, line);
			if (res.missing) {
				rows.push({ line, set, result: "n/a", reason: `no ${res.missing} build for ${line}` });
				continue;
			}
			plan.push({ line, set, res });
		}
	}
	for (const p of plan) console.log(`[compat] ${p.line} ${p.set}: ${p.res.notes.join(", ")}`);
	save();
	if (process.argv.includes("--fetch-only")) {
		for (const r of rows) console.log(`[compat] ${r.line} ${r.set}: ${r.reason}`);
		return;
	}
	for (const { line, set, res } of plan) {
		// --wait-build FILE: a build log (build-lines.sh's output); a line runs only once its "BUILD <line>" line is there.
		const waitBuild = arg("--wait-build", null);
		while (waitBuild && !new RegExp(`^BUILD ${line.split(".").join("\\.")} `, "m").test(fs.existsSync(waitBuild) ? fs.readFileSync(waitBuild, "utf8") : "")) {
			await new Promise((r) => setTimeout(r, 10000));
		}
		console.log(`[compat] running ${line} ${set} ...`);
		const out = await runOne(line, set, res.jars);
		console.log(`[compat] ${line} ${set}: ${out.result} ${out.reason} (${out.secs}s)`);
		rows.push({ line, set, mods: res.notes.join(", "), ...out });
		save();
	}
	const table = save();
	console.log(table);
}

main().catch((e) => {
	console.error("[compat] " + e.stack);
	process.exit(2);
});
