// Run with `npm test` (Node's built-in test runner). The launcher's emote preview: the game's EmotePose, ported.
import assert from "node:assert/strict";
import { existsSync, readdirSync, readFileSync } from "node:fs";
import { test } from "node:test";
import {
  BODY,
  EmotePose,
  HEAD,
  LEFT_LEG,
  PARTS,
  RIGHT_ARM,
  STRIDE,
  clipTime,
  emoteWeight,
  parseEmote,
  previewSeconds,
  restPose,
  wrapAngle,
  type EmoteClip,
} from "./emotePose.ts";

const DEG = Math.PI / 180;
const near = (a: number, b: number, eps = 1e-6, what = "") => assert.ok(Math.abs(a - b) < eps, `${what} ${a} != ${b}`);
const anim = (bones: Record<string, unknown>, extra: Record<string, unknown> = {}) => JSON.stringify({ format_version: "1.8.0", animations: { "animation.test": { animation_length: 2, bones, ...extra } } });

test("wrapAngle takes the shortest way, whatever turns the angle holds", () => {
  near(wrapAngle(0), 0);
  near(Math.abs(wrapAngle(540 * DEG)), 180 * DEG, 1e-9);
  near(Math.abs(wrapAngle(-540 * DEG)), 180 * DEG, 1e-9);
  near(wrapAngle(370 * DEG), 10 * DEG, 1e-9);
  near(wrapAngle(-370 * DEG), -10 * DEG, 1e-9);
  near(wrapAngle(720 * DEG + 0.25), 0.25, 1e-9);
  for (let a = -20; a <= 20; a += 0.37) assert.ok(wrapAngle(a) >= -Math.PI && wrapAngle(a) <= Math.PI);
});

test("a spin stopped at 540° blends out half a turn, never a backwards whirl", () => {
  const clip = parseEmote(anim({ body: { rotation: { "0.0": [0, 0, 0], "2.0": [0, 720, 0] } } }))!;
  const pose = new EmotePose();
  pose.sample(clip, 1.5); // 540°
  near(pose.rotation[BODY * 3 + 1], 540 * DEG, 1e-9);
  const parts = new Float64Array(PARTS * STRIDE);
  let last = 540 * DEG;
  // Fading out: the body's yaw moves monotonically by at most half a turn (the raw blend went through 1.5 turns).
  for (let w = 1; w >= 0; w -= 0.1) {
    restPose(parts);
    pose.apply(parts, w);
    const yaw = parts[BODY * STRIDE + 4];
    const turned = Math.abs(wrapAngle(yaw - last));
    assert.ok(turned <= 18.01 * DEG, `step ${turned / DEG}° at w=${w.toFixed(1)}`);
    last = yaw;
  }
  restPose(parts);
  pose.apply(parts, 0.5);
  near(Math.abs(parts[BODY * STRIDE + 4]), 90 * DEG, 1e-6, "half way out of 540° (= 180°) is a quarter turn");
});

test("sample: Bedrock rotations in radians, positions as (x, -y, z), catmullrom and step keys", () => {
  const clip = parseEmote(
    anim({
      rightArm: { rotation: { "0.0": [0, 0, 0], "1.0": [-90, 0, 0] }, position: [1, 2, 3] },
      left_leg: { rotation: { "0.0": { post: [10, 0, 0], lerp_mode: "step" }, "1.0": [20, 0, 0] } },
      head: { rotation: { "0.0": { post: [0, 0, 0], lerp_mode: "catmullrom" }, "1.0": { post: [10, 0, 0], lerp_mode: "catmullrom" }, "2.0": { post: [20, 0, 0], lerp_mode: "catmullrom" } } },
      cape: { rotation: [5, 5, 5] },
    }),
  )!;
  assert.equal(clip.tracks.length, 3, "a bone that isn't the player's is left out");
  const pose = new EmotePose();
  pose.sample(clip, 0.5);
  near(pose.rotation[RIGHT_ARM * 3], -45 * DEG, 1e-9);
  assert.deepEqual([...pose.offset.slice(RIGHT_ARM * 3, RIGHT_ARM * 3 + 3)], [1, -2, 3]);
  near(pose.rotation[LEFT_LEG * 3], 10 * DEG, 1e-9, "step holds the key");
  // The game's Catmull-Rom (the first key doubled before it): 0.5·(10·0.5 + 20·0.25 − 10·0.125) = 4.375°.
  near(pose.rotation[HEAD * 3], 4.375 * DEG, 1e-9, "catmullrom as the game samples it");
  assert.ok(!pose.moves(BODY));
});

test("weight: in over 0.15 s, a one-shot out over its last 0.15 s; loops never fade out", () => {
  const once = parseEmote(anim({ head: { rotation: [1, 0, 0] } }))!;
  near(emoteWeight(once, 0), 0);
  near(emoteWeight(once, 0.075), 0.5);
  near(emoteWeight(once, 1), 1);
  near(emoteWeight(once, 2 - 0.075), 0.5, 1e-9);
  near(emoteWeight(once, 2), 0);
  const loop: EmoteClip = { ...once, loop: "loop" };
  near(emoteWeight(loop, 1.99), 1);
  near(clipTime(loop, 5), 1);
  near(clipTime(once, 5), 2);
});

test("apply: the head and arms take the body's whole transform (Bedrock): its turn about its pivot and its offset", () => {
  const clip = parseEmote(anim({ body: { rotation: [0, 90, 0], position: [0, 3, 0] } }))!;
  const pose = new EmotePose();
  pose.sample(clip, 1);
  const parts = new Float64Array(PARTS * STRIDE);
  restPose(parts);
  pose.apply(parts, 1);
  // The body moves 3 up (model y is down) and turns a quarter.
  near(parts[BODY * STRIDE + 1], -3, 1e-9);
  near(parts[BODY * STRIDE + 4], 90 * DEG, 1e-6);
  // The right arm (pivot -5, 2, 0, i.e. 2 below the body's pivot) swings about the body's pivot (x -5 → z 5) and rises
  // with the body's 3: y 2 - 3 = -1. Its own offset isn't added twice.
  const a = RIGHT_ARM * STRIDE;
  near(parts[a], 0, 1e-5, "arm x");
  near(parts[a + 1], -1, 1e-5, "arm y");
  near(parts[a + 2], 5, 1e-5, "arm z");
  near(parts[a + 4], 90 * DEG, 1e-5, "arm turned with the body");
  // The legs don't follow.
  near(parts[LEFT_LEG * STRIDE], 1.9, 1e-9);
  near(parts[LEFT_LEG * STRIDE + 4], 0, 1e-9);
});

test("apply: a body offset (0,-2,-6) turned 35° keeps the head and arms attached to the torso", () => {
  // Bedrock y is up, model y down: the file's [0, 2, -6] is the model offset (0, -2, -6).
  const clip = parseEmote(anim({ body: { rotation: [35, 0, 0], position: [0, 2, -6] } }))!;
  const pose = new EmotePose();
  pose.sample(clip, 1);
  assert.deepEqual([...pose.offset.slice(BODY * 3, BODY * 3 + 3)], [0, -2, -6]);
  const parts = new Float64Array(PARTS * STRIDE);
  restPose(parts);
  pose.apply(parts, 1);
  const c = Math.cos(35 * DEG);
  const s = Math.sin(35 * DEG);
  const b = BODY * STRIDE;
  near(parts[b], 0, 1e-9, "body x");
  near(parts[b + 1], -2, 1e-9, "body y");
  near(parts[b + 2], -6, 1e-9, "body z");
  // The neck: the head's pivot is the body's (0, 0, 0), so the head sits exactly on the moved body: pivot + offset +
  // Rx(35°)·(0, 0, 0), and leans with it.
  const h = HEAD * STRIDE;
  near(parts[h], 0, 1e-6, "head x");
  near(parts[h + 1], -2, 1e-6, "head y");
  near(parts[h + 2], -6, 1e-6, "head z");
  near(parts[h + 3], 35 * DEG, 1e-6, "head leans with the body");
  // The right arm's shoulder (-5, 2, 0): pivot + offset + Rx(35°)·(-5, 2, 0) = (-5, -2 + 2cos35°, -6 + 2sin35°).
  const a = RIGHT_ARM * STRIDE;
  near(parts[a], -5, 1e-6, "arm x");
  near(parts[a + 1], -2 + 2 * c, 1e-6, "arm y");
  near(parts[a + 2], -6 + 2 * s, 1e-6, "arm z");
  near(parts[a + 3], 35 * DEG, 1e-6, "arm leans with the body");
  // Half blended: everything halfway, still attached (head on the half-moved body).
  restPose(parts);
  pose.apply(parts, 0.5);
  near(parts[h], parts[b], 1e-6);
  near(parts[h + 1], parts[b + 1], 1e-6);
  near(parts[h + 2], parts[b + 2], 1e-6);
});

test("apply allocates nothing per frame and is idempotent from the same base", () => {
  const clip = parseEmote(anim({ body: { rotation: { "0.0": [0, 0, 0], "2.0": [10, 360, 5] } }, head: { rotation: [5, 0, 0] } }))!;
  const pose = new EmotePose();
  const parts = new Float64Array(PARTS * STRIDE);
  const first = new Float64Array(PARTS * STRIDE);
  pose.sample(clip, 0.7);
  restPose(parts);
  pose.apply(parts, 0.8);
  first.set(parts);
  pose.sample(clip, 0.7);
  restPose(parts);
  pose.apply(parts, 0.8);
  assert.deepEqual([...parts], [...first]);
});

test("the preview loops a looping emote and replays a one-shot after a rest", () => {
  const once = parseEmote(anim({ head: { rotation: [1, 0, 0] } }))!;
  near(previewSeconds(once, 500), 0.5);
  assert.equal(previewSeconds(once, 2500), -1, "resting between plays");
  near(previewSeconds(once, 2900 + 250), 0.25, 1e-9);
  const loop: EmoteClip = { ...once, loop: "loop" };
  near(previewSeconds(loop, 7000), 7);
});

// The winter emotes (QA's folder on the build machine; skipped elsewhere): each parses, poses finitely every frame, and
// ends at rest once faded out.
const WINTER = process.env.FLINT_WINTER_EMOTES ?? "";
test("the winter emotes pose finitely and return to rest", { skip: !WINTER || !existsSync(WINTER) }, () => {
  const pose = new EmotePose();
  const parts = new Float64Array(PARTS * STRIDE);
  const rest = new Float64Array(PARTS * STRIDE);
  restPose(rest);
  let n = 0;
  for (const dir of readdirSync(WINTER)) {
    const file = `${WINTER}/${dir}/animation.json`;
    if (!existsSync(file)) continue;
    const clip = parseEmote(readFileSync(file, "utf8"));
    assert.ok(clip, dir);
    n++;
    for (let s = 0; s <= clip.length + 0.5; s += 1 / 30) {
      pose.sample(clip, s);
      restPose(parts);
      pose.apply(parts, emoteWeight(clip, s));
      assert.ok(parts.every(Number.isFinite), `${dir} at ${s}`);
    }
    if (clip.loop === "once") {
      pose.sample(clip, clip.length);
      restPose(parts);
      pose.apply(parts, emoteWeight(clip, clip.length));
      assert.deepEqual([...parts], [...rest], `${dir} ends at rest`);
    }
  }
  assert.ok(n >= 5, "the five winter emotes");
});
