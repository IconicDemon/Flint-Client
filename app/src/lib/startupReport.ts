// How long Flint took to open, for its log (every build): the page's script start, its first data and its first painted
// screen, sent once to the backend (`app_started`), which writes one line counting from the moment Flint started. Four
// numbers and one call per page load; nothing else is measured or kept.
import { callCommand } from "./api";

const marks = { script: -1, bootData: -1 };
let reported = false;

export function markStartup(name: keyof typeof marks) {
  if (marks[name] < 0) marks[name] = performance.now();
}

/** The first screen is painted (`paintedAt` on the page's clock): reports the start-up once. Never throws. */
export function reportStartup(paintedAt: number) {
  if (reported || marks.script < 0) return;
  reported = true;
  const screen = { timeOrigin: performance.timeOrigin, script: marks.script, bootData: Math.max(marks.bootData, marks.script), painted: paintedAt };
  callCommand<void>("app_started", { screen }).catch(() => undefined);
}
