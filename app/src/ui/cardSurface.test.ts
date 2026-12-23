// The app-icon picker's cards follow a theme change made on the same page (Settings → Appearance has the theme picker above
// the app-icon picker): Ice Cream → Ember (dark) → Ice Cream, with the picker mounted.
import assert from "node:assert/strict";
import { test } from "node:test";
import { JSDOM } from "jsdom";
import { cardFor, watchCardSurface, type CardColour } from "./cardSurface.ts";

// Each theme's --surface-1 as the stubbed reader gives it (jsdom has no cascade for custom properties or canvas).
const SURFACE: Record<string, string> = { icecream: "#fffdfa", ember: "#151210" };

test("the cards' colour is read again after each theme change, tagged with its theme", async () => {
  const { window } = new JSDOM("<!doctype html><html data-theme='icecream'><body></body></html>");
  const root = window.document.documentElement;
  // Frames run by hand: a map of id to callback.
  const queued = new Map<number, () => void>();
  let next = 0;
  const frame = { request: (run: () => void) => (queued.set(++next, run), next), cancel: (id: number) => void queued.delete(id) };
  const seen: (CardColour | null)[] = [];
  const stop = watchCardSurface(root, () => SURFACE[root.dataset.theme ?? ""] ?? null, (m) => seen.push(m), frame);
  assert.deepEqual(seen, [{ theme: "icecream", colour: "#fffdfa" }], "read once at mount");

  // The settings provider applies the theme later (an effect, a view transition): the observer sees the attribute change.
  const switchTo = async (theme: string) => {
    root.dataset.theme = theme;
    await new Promise((done) => setTimeout(done, 0)); // the MutationObserver's callback
    const runs = [...queued.values()];
    queued.clear();
    runs.forEach((run) => run()); // the next frame
  };
  await switchTo("ember");
  assert.deepEqual(seen.at(-1), { theme: "ember", colour: "#151210" }, "Ember's card after the switch");
  await switchTo("icecream");
  assert.deepEqual(seen.at(-1), { theme: "icecream", colour: "#fffdfa" }, "Ice Cream's card again");
  assert.equal(seen.length, 3);

  // Another attribute on the root doesn't read again; after stopping, nothing does.
  root.dataset.font = "minecraft";
  await new Promise((done) => setTimeout(done, 0));
  assert.equal(queued.size, 0);
  stop();
  await switchTo("ember");
  assert.equal(seen.length, 3, "stopped");
});

test("a colour read under another theme is never used (no flash in the cross-fade)", () => {
  const ember = { theme: "ember", colour: "#151210" };
  assert.equal(cardFor(ember, "ember"), "#151210");
  assert.equal(cardFor(ember, "icecream"), null, "the theme changed and the new card isn't read yet: faces uncarded");
  assert.equal(cardFor(null, "ember"), null);
});
