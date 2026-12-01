// Run with `npm test`. A pet's own Bedrock idle animation, as the production red panda's is written.
import assert from "node:assert/strict";
import { test } from "node:test";
import { parseAnimation, poseAt } from "./bedrockAnimation.ts";

const file = JSON.stringify({
  format_version: "1.8.0",
  animations: {
    "animation.flint.pet.idle": {
      loop: true,
      animation_length: 4,
      bones: {
        tail0: { rotation: { "0.0": [0, -14, 0], "2.0": [0, 14, 0], "4.0": [0, -14, 0] } },
        body: { scale: { "0.0": [1, 1, 1], "1.0": [1, 1.035, 1], "2.0": [1, 1, 1] } },
        head: { rotation: [5, 0, 0] },
        ear: { rotation: { "0.0": { post: [10, 0, 0] }, "1.0": "math.sin(query.anim_time * 90) * 5" } },
        molang: { rotation: { "0.0": ["query.x", 0, 0] } },
      },
    },
  },
});

test("keyframes are read and played linearly, looped on the clock", () => {
  const anim = parseAnimation(file)!;
  assert.equal(anim.length, 4);
  assert.equal(anim.loop, true);
  assert.deepEqual(poseAt(anim, 0).get("tail0")!.rotation, [0, -14, 0]);
  assert.deepEqual(poseAt(anim, 1000).get("tail0")!.rotation, [0, 0, 0]);
  assert.deepEqual(poseAt(anim, 2000).get("tail0")!.rotation, [0, 14, 0]);
  // Looped: 5 s is 1 s.
  assert.deepEqual(poseAt(anim, 5000).get("tail0")!.rotation, [0, 0, 0]);
  const s = poseAt(anim, 500).get("body")!.scale!;
  assert.ok(Math.abs(s[1] - 1.0175) < 1e-9);
  // A constant, and a {post} keyframe.
  assert.deepEqual(poseAt(anim, 3000).get("head")!.rotation, [5, 0, 0]);
  assert.deepEqual(poseAt(anim, 3000).get("ear")!.rotation, [10, 0, 0]);
  // A bone written only in Molang holds its rest pose.
  assert.equal(anim.bones.has("molang"), false);
});

test("anything that isn't an animation is none", () => {
  assert.equal(parseAnimation("not json"), null);
  assert.equal(parseAnimation(JSON.stringify({ animations: {} })), null);
  assert.equal(parseAnimation(JSON.stringify({ geometry: [] })), null);
});

test("the clip named idle plays; without one, the first that moves", () => {
  const two = (names: string[]) =>
    JSON.stringify({ animations: Object.fromEntries(names.map((n, i) => [n, { loop: true, animation_length: 1, bones: { b: { rotation: { "0.0": [i, 0, 0] } } } }])) });
  assert.deepEqual(poseAt(parseAnimation(two(["animation.pet.walk", "animation.pet.idle"]))!, 0).get("b")!.rotation, [1, 0, 0]);
  assert.deepEqual(poseAt(parseAnimation(two(["animation.pet.walk", "animation.pet.sit"]))!, 0).get("b")!.rotation, [0, 0, 0]);
  const still = JSON.stringify({ animations: { "animation.pet.blank": { bones: {} }, "animation.pet.wave": { animation_length: 1, bones: { b: { rotation: [3, 0, 0] } } } } });
  assert.deepEqual(poseAt(parseAnimation(still)!, 0).get("b")!.rotation, [3, 0, 0]);
});
