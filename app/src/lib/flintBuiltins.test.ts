// Run with `npm test`. Flint AI and Flint's own mods: what is already in Flint is said, not installed twice;
// interchangeable mods fall back to one that exists for the profile's version.
import assert from "node:assert/strict";
import { test } from "node:test";
import { GROUP, FALLBACKS, holdBuiltins, keepFirstAvailable, markBuiltins, planRequests, withFallbacks, type AiIntents, type PlanGoal } from "./assistPlan.ts";
import { BUILTINS, builtinForProject, builtinForSlug, builtinWish, builtinWishes, namedInPrompt } from "./flintBuiltins.ts";

const ai = (goals: AiIntents["goals"]): AiIntents => ({ goals, constraints: { lowEndHardware: false, ramGb: null, keepVanilla: false }, exclude: [], note: null, model: "test" });

test("requests and searches for one of Flint's own mods are recognised, and FPS boosts are not", () => {
  assert.equal(builtinWish("a mod that lets me zoom with a key")?.name, "Zoom");
  assert.equal(builtinWish("toggle sprint")?.name, "Toggle Sneak/Sprint");
  assert.equal(builtinWish("keystrokes")?.name, "Keystrokes");
  assert.equal(builtinWish("armor hud")?.name, "Armor");
  assert.equal(builtinWish("status effect timer")?.name, "Effects");
  assert.equal(builtinWish("minimap")?.name, "Minimap");
  assert.equal(builtinWish("fps counter")?.name, "FPS");
  for (const no of ["fps boost for 1.21.11 low end pc", "replay mod", "shaders for 26.4", "inventory sorting", "lower fire", "best fps mods"]) {
    assert.equal(builtinWish(no), null, no);
  }
  assert.deepEqual(builtinWishes("minimap and a world map with zoom").map((b) => b.name), ["Zoom", "Minimap", "World Map"]);
  // Every entry has a unique id and a name players see in Flint's in-game menu.
  assert.equal(new Set(BUILTINS.map((b) => b.id)).size, BUILTINS.length);
});

test("projects that repeat a Flint mod are found by slug or by name, never by summary words", () => {
  assert.equal(builtinForSlug("zoomify")?.name, "Zoom");
  assert.equal(builtinForSlug("xaeros-minimap")?.name, "Minimap");
  assert.equal(builtinForSlug("sodium"), null);
  assert.equal(builtinForProject({ slug: "evergreenhud", title: "EvergreenHUD (FPS / CPS / Keystrokes HUD)" })?.name, "Keystrokes");
  assert.equal(builtinForProject({ slug: "better-sprint", title: "Better Toggle Sprint" })?.name, "Toggle Sneak/Sprint");
  assert.equal(builtinForProject({ slug: "sodium", title: "Sodium" }), null);
  assert.equal(builtinForProject({ slug: "replaymod", title: "Replay Mod" }), null);
  assert.equal(builtinForProject({ slug: "flashback", title: "Flashback" }), null);
  assert.equal(builtinForProject({ slug: "sprint-particles", title: "Sprint Particles" }), null, "a sprint mod that isn't a toggle");
});

test("a project the player named is theirs to install", () => {
  assert.ok(namedInPrompt("install zoomify please", { slug: "zoomify" }));
  assert.ok(namedInPrompt("I want Xaero's minimap", { slug: "xaeros-minimap", title: "Xaero's Minimap" }));
  assert.ok(namedInPrompt("journeymap", { slug: "journeymap", title: "JourneyMap" }));
  assert.ok(!namedInPrompt("a minimap", { slug: "xaeros-minimap", title: "Xaero's Minimap" }));
  assert.ok(!namedInPrompt("I want to zoom", { slug: "zoomify", title: "Zoomify" }));
});

test("minimap: Flint's Minimap is the answer, and one map mod is offered unticked", () => {
  const plan = planRequests("minimap", ai([{ category: "minimap", kind: "mod", label: "Minimap", why: null, searches: [], projects: ["xaeros-minimap", "journeymap"] }]), "fabric", { builtins: true });
  assert.deepEqual(plan.builtIns, ["Minimap"]);
  assert.deepEqual(
    plan.requests.map((r) => [r.project, r.group, r.builtIn]),
    [["xaeros-minimap", GROUP.alsoMods, "Minimap"]],
    "one alternative per Flint mod",
  );
});

test("best PvP mods: searches for Flint's own HUD mods are dropped, Zoomify becomes an alternative", () => {
  const plan = planRequests(
    "best PvP mods",
    ai([{ category: "pvp", kind: "mod", label: "PvP & HUD", why: "Fair PvP readouts.", searches: ["keystrokes", "toggle sprint", "hit sounds"], projects: ["zoomify"] }]),
    "fabric",
    { builtins: true },
  );
  assert.ok(plan.builtIns.includes("Keystrokes") && plan.builtIns.includes("Toggle Sneak/Sprint") && plan.builtIns.includes("Zoom"), plan.builtIns.join());
  const searched = plan.requests.filter((r) => r.query).map((r) => r.query);
  assert.ok(!searched.includes("keystrokes") && !searched.includes("toggle sprint"), searched.join());
  assert.ok(!searched.includes("armor hud") && !searched.includes("crosshair"), "the smart search's PvP searches are Flint's own mods too");
  assert.equal(plan.requests.find((r) => r.project === "zoomify")?.builtIn, "Zoom");
});

test("without Flint's runtime (vanilla, or the in-game menu off) nothing is held back", () => {
  const intents = ai([{ category: "pvp", kind: "mod", label: "PvP", why: null, searches: ["keystrokes"], projects: ["zoomify"] }]);
  const off = planRequests("best PvP mods", intents, "fabric", { builtins: false });
  assert.deepEqual(off.builtIns, []);
  assert.ok(off.requests.some((r) => r.project === "zoomify" && !r.builtIn));
  assert.ok(off.requests.some((r) => r.query === "keystrokes"));
});

test("a named project stays a normal pick even when Flint has the same mod", () => {
  const plan = planRequests("install zoomify", ai([{ category: "hud", kind: "mod", label: "Zoom", why: null, searches: [], projects: ["zoomify"] }]), "fabric", { builtins: true });
  const zoomify = plan.requests.find((r) => r.project === "zoomify");
  assert.ok(zoomify && !zoomify.builtIn && zoomify.group !== GROUP.alsoMods);
});

test("resource packs and shader packs are never treated as repeats of Flint mods", () => {
  const goals: PlanGoal[] = [{ category: "pvp", kind: "resourcepack", label: "PvP packs", projects: ["pvp-crosshair"], searches: ["crosshair"], from: "ai" }];
  const held = holdBuiltins(goals, "pvp crosshair pack");
  assert.deepEqual(held.goals[0].projects, ["pvp-crosshair"]);
  assert.deepEqual(held.goals[0].searches, ["crosshair"]);
});

test("replay: Flashback is asked for too, and only the first with a build for the version is kept", () => {
  const goals: PlanGoal[] = [{ category: "replay", kind: "mod", label: "Replay", projects: ["replaymod"], searches: [], from: "ai" }];
  assert.deepEqual(withFallbacks(goals)[0].projects, ["replaymod", "flashback"]);
  const plan = planRequests("replay mod", ai([{ category: "replay", kind: "mod", label: "Replay", why: null, searches: [], projects: ["replaymod"] }]), "fabric", { builtins: true });
  assert.deepEqual(plan.requests.filter((r) => r.project).map((r) => [r.project, !!r.fallback]), [["replaymod", false], ["flashback", true]]);

  const item = (slug: string, title: string, status: string, source = "assistant", requiredBy?: string) => ({ projectId: `id-${slug}`, slug, title, status, source, requiredBy });
  // 26.4: no Replay Mod build, so Flashback stays and Replay Mod (and what only it needed) goes.
  const on264 = keepFirstAvailable(
    [item("replaymod", "Replay Mod", "unavailable"), item("flashback", "Flashback", "ok"), item("fabric-api", "Fabric API", "ok", "dependency", "Flashback"), item("lib", "Replay Lib", "ok", "dependency", "Replay Mod")],
    new Set(["flashback"]),
  );
  assert.deepEqual(on264.map((i) => i.slug), ["flashback", "fabric-api"]);
  // 1.21.11: both exist, Replay Mod (the first) is kept.
  const on12111 = keepFirstAvailable([item("replaymod", "Replay Mod", "ok"), item("flashback", "Flashback", "ok")], new Set(["flashback"]));
  assert.deepEqual(on12111.map((i) => i.slug), ["replaymod"]);
  // Neither: the first is shown with its reason.
  assert.deepEqual(keepFirstAvailable([item("replaymod", "Replay Mod", "unavailable"), item("flashback", "Flashback", "unavailable")], new Set(["flashback"])).map((i) => i.slug), ["replaymod"]);
  // Named by the player, both stay.
  assert.equal(keepFirstAvailable([item("replaymod", "Replay Mod", "ok"), item("flashback", "Flashback", "ok")], new Set()).length, 2);
  assert.ok(FALLBACKS.every((set) => set.length >= 2));
});

test("a search that found a repeat of a Flint mod is marked, a named one is not", () => {
  const items = [
    { projectId: "a", slug: "evergreenhud", title: "EvergreenHUD (FPS / CPS / Keystrokes HUD)", status: "ok", source: "assistant" },
    { projectId: "b", slug: "sodium", title: "Sodium", status: "ok", source: "assistant" },
    { projectId: "c", slug: "zoomify", title: "Zoomify", status: "ok", source: "user" },
    { projectId: "d", slug: "fabric-api", title: "Fabric API", status: "ok", source: "dependency" },
  ];
  const marked = markBuiltins(items, "install zoomify and the best pvp hud");
  assert.deepEqual(
    marked.map((i) => (i as { builtIn?: string }).builtIn ?? null),
    ["Keystrokes", null, null, null],
  );
});

test("on 1.8.9 only the mods Flint's 1.8.9 runtime has count as built in (no Minimap or World Map there)", () => {
  assert.equal(builtinWish("minimap", "1.8.9"), null);
  assert.equal(builtinWish("minimap", "26.4")?.name, "Minimap");
  assert.equal(builtinWish("keystrokes", "1.8.9")?.name, "Keystrokes");
  assert.equal(builtinForSlug("xaeros-minimap", "1.8.9"), null);
  const legacy = planRequests("minimap", null, "fabric", { builtins: true, gameVersion: "1.8.9" });
  assert.deepEqual(legacy.builtIns, []);
  assert.deepEqual(legacy.requests.map((r) => r.project), ["xaeros-minimap"], "asked for as a pick: the resolver says whether 1.8.9 has a build");
  const modern = planRequests("minimap", null, "fabric", { builtins: true, gameVersion: "1.21.11" });
  assert.deepEqual(modern.builtIns, ["Minimap"]);
  const pvp = planRequests("best PvP mods", null, "fabric", { builtins: true, gameVersion: "1.8.9" });
  assert.ok(["Keystrokes", "Toggle Sneak/Sprint", "Zoom"].every((n) => pvp.builtIns.includes(n)), pvp.builtIns.join());
});
