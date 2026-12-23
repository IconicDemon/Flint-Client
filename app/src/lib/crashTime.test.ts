import assert from "node:assert/strict";
import { test } from "node:test";
import { crashTime } from "./format.ts";
import { t } from "./i18n.ts";

// The Logs picker's "Crash · {time}" over the open file, for crashes from any day (the demo only has today's).
test("a crash says its clock time today, and its day otherwise", () => {
  const evening = new Date(2026, 11, 21, 19, 30).getTime() / 1000;
  const at = (...d: [number, number, number, number, number]) => new Date(...d).getTime() / 1000;
  const label = (seconds: number) => t("workspace.logs.crashAt", { time: crashTime(seconds, evening) });
  assert.equal(label(at(2026, 11, 21, 17, 45)), "Crash · 5:45 PM");
  assert.equal(label(at(2026, 11, 20, 17, 45)), "Crash · Yesterday, 5:45 PM");
  assert.equal(label(at(2026, 11, 19, 9, 5)), "Crash · Dec 19");
  assert.equal(label(at(2025, 11, 19, 9, 5)), "Crash · Dec 19, 2025");
  // Just after midnight it's a new day: last night's crash is yesterday's.
  const midnight = at(2026, 11, 22, 0, 5);
  assert.equal(t("workspace.logs.crashAt", { time: crashTime(at(2026, 11, 21, 23, 50), midnight) }), "Crash · Yesterday, 11:50 PM");
});
