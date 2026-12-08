// Run with `npm test`. The emote preview's last step: the game's pose put on skinview3d's player parts.
import assert from "node:assert/strict";
import { test } from "node:test";
import { Group, Vector3 } from "three";
import type { PlayerObject } from "skinview3d";
import { BODY, EmotePose, PARTS, STRIDE, parseEmote, restPose } from "./emotePose.ts";
import { EmoteRig } from "./emoteRig.ts";

/** skinview3d's player, as far as the rig touches it: six part groups at their standing pose, a cape and elytra. */
function player() {
  const g = (x: number, y: number, z: number) => {
    const o = new Group();
    o.position.set(x, y, z);
    return o;
  };
  const skin = { head: g(0, 0, 0), body: g(0, -6, 0), rightArm: g(-5, -2, 0), leftArm: g(5, -2, 0), rightLeg: g(-1.9, -12, -0.1), leftLeg: g(1.9, -12, -0.1), resetJoints() {} };
  skin.resetJoints = () => {
    for (const o of [skin.head, skin.body, skin.rightArm, skin.leftArm, skin.rightLeg, skin.leftLeg]) o.rotation.set(0, 0, 0);
    skin.head.position.set(0, 0, 0);
    skin.body.position.set(0, -6, 0);
    skin.rightArm.position.set(-5, -2, 0);
    skin.leftArm.position.set(5, -2, 0);
    skin.rightLeg.position.set(-1.9, -12, -0.1);
    skin.leftLeg.position.set(1.9, -12, -0.1);
  };
  const cape = g(0, 8, -2);
  cape.rotation.set(0.2, Math.PI, 0);
  return { skin, cape, elytra: g(0, 8, -2) } as unknown as PlayerObject & { skin: typeof skin };
}
const near = (a: Vector3, b: [number, number, number], what: string) => assert.ok(a.distanceTo(new Vector3(...b)) < 1e-6, `${what}: ${a.toArray()} != ${b}`);

test("the rest pose puts every part where skinview3d stands it", () => {
  const p = player();
  const rig = new EmoteRig(p);
  const parts = new Float64Array(PARTS * STRIDE);
  restPose(parts);
  rig.pose(parts);
  near(p.skin.body.position, [0, -6, 0], "body");
  near(p.skin.rightArm.position, [-5, -2, 0], "right arm");
  near(p.skin.leftLeg.position, [1.9, -12, -0.1], "left leg");
  near(p.cape.position, [0, 8, -2], "cape");
});

test("a body bow turns the arms and cape about the neck, the legs stay; rest gives everything back", () => {
  const p = player();
  const rig = new EmoteRig(p);
  const capeRot = p.cape.quaternion.clone();
  const clip = parseEmote(JSON.stringify({ animations: { bow: { animation_length: 1, loop: true, bones: { body: { rotation: [90, 0, 0] } } } } }))!;
  const pose = new EmotePose();
  pose.sample(clip, 0.5);
  const parts = new Float64Array(PARTS * STRIDE);
  restPose(parts);
  pose.apply(parts, 1);
  rig.pose(parts);
  // A quarter turn about x at the neck: the neck stays, the body's centre (6 below it) swings level with it, 6 out.
  assert.ok(Math.abs(p.skin.body.position.y) < 1e-6 && Math.abs(Math.abs(p.skin.body.position.z) - 6) < 1e-6, `body ${p.skin.body.position.toArray()}`);
  // The arm's shoulder (2 below the neck) swings the same way, a third as far; its x stays.
  const arm = p.skin.rightArm.position;
  assert.ok(Math.abs(arm.x + 5) < 1e-6 && Math.abs(arm.y) < 1e-6 && Math.abs(Math.abs(arm.z) - 2) < 1e-6, `arm ${arm.toArray()}`);
  assert.equal(Math.sign(arm.z), Math.sign(p.skin.body.position.z), "the arm goes with the body");
  assert.ok(Math.abs(p.skin.rightArm.rotation.x - p.skin.body.rotation.x) < 1e-6, "turned as the body is");
  near(p.skin.rightLeg.position, [-1.9, -12, -0.1], "legs don't follow");
  assert.ok(Math.abs(p.cape.position.y - 8) > 1, "the cape hangs from the turned body");
  rig.rest();
  near(p.skin.body.position, [0, -6, 0], "body back");
  near(p.cape.position, [0, 8, -2], "cape back");
  assert.ok(p.cape.quaternion.equals(capeRot));
  assert.ok(parts[BODY * STRIDE + 3] > 0);
});
