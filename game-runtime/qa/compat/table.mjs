// Prints the matrix (every line x every set) from a run-matrix results folder; cells never run show "pending".
//   node table.mjs RESULTS_DIR [LOG...]   (LOG: run-matrix outputs; their "[compat] LINE SET: PASS|FAIL reason" lines win)
import fs from "node:fs";
const dir = process.argv[2];
const rows = JSON.parse(fs.readFileSync(`${dir}/results.json`, "utf8"));
for (const log of process.argv.slice(3)) {
	for (const m of fs.readFileSync(log, "utf8").matchAll(/^\[compat\] (\S+) (\S+): (PASS|FAIL) ?(.*?)(?: \(\d+s\))?\r?$/gm)) {
		const [, line, set, result, reason] = m;
		const i = rows.findIndex((x) => x.line === line && x.set === set);
		const row = { line, set, result, reason: reason.trim() };
		if (i >= 0) rows[i] = { ...rows[i], ...row }; else rows.push(row);
	}
}
const LINES = ["26.3", "26.2", "26.1.2", "1.21.11", "1.21.10", "1.21.1", "1.19.2", "1.19", "1.8.9"];
const SETS = ["sodium-iris", "sodium-extras", "vulkan", "perf", "ornithe"];
const out = ["| line | " + SETS.join(" | ") + " |", "|---|" + SETS.map(() => "---").join("|") + "|"];
for (const line of LINES) {
	const cells = SETS.map((set) => {
		if ((set === "ornithe") !== (line === "1.8.9")) return "-";
		const r = rows.find((x) => x.line === line && x.set === set);
		if (!r) return "pending";
		return r.result === "PASS" ? "PASS" : r.result === "n/a" ? "n/a" : `FAIL: ${(r.reason || "").slice(0, 90)}`;
	});
	out.push(`| ${line} | ${cells.join(" | ")} |`);
}
console.log(out.join("\n"));
