/**
 * Puts an {@link EmotePose} pose (the game's Java model space) on skinview3d's player, every frame without allocating.
 * Java model space is y down with the front at -z; skinview3d's skin space is y up with the front at +z, so a point maps
 * through C = diag(1, -1, -1) and a turn R = Rz(c)·Ry(b)·Rx(a) to C·R·C = Rz(-c)·Ry(-b)·Rx(a): three's "ZYX" Euler
 * (a, -b, -c). Each skinview3d part is a group whose origin sits off the game's pivot (the body's centre is 6 below its
 * pivot, the legs 0.1 behind), so the group is put at the pivot plus its offset turned with it. The cape and elytra hang
 * from the body: while an emote plays they turn and move with it, as in game.
 */
import { Euler, Quaternion, Vector3, type Object3D } from "three";
import type { PlayerObject } from "skinview3d";
import { BODY, MODEL_PIVOTS, PARTS, STRIDE } from "./emotePose.ts";

/** skinview3d's standing pose (SkinObject.resetJoints), in skin space. */
const SKIN_REST: readonly (readonly [number, number, number])[] = [
  [0, 0, 0],
  [0, -6, 0],
  [-5, -2, 0],
  [5, -2, 0],
  [-1.9, -12, -0.1],
  [1.9, -12, -0.1],
];
/** Where the skin group sits in the player (skinview3d: 8 up). */
const SKIN_Y = 8;

export class EmoteRig {
  private readonly groups: Object3D[];
  private readonly hanging: Object3D[];
  private readonly hangingPos: Vector3[];
  private readonly hangingQuat: Quaternion[];
  private readonly euler = new Euler(0, 0, 0, "ZYX");
  private readonly quat = new Quaternion();
  private readonly v = new Vector3();
  private active = false;
  private readonly player: PlayerObject;

  constructor(player: PlayerObject) {
    this.player = player;
    const s = player.skin;
    this.groups = [s.head, s.body, s.rightArm, s.leftArm, s.rightLeg, s.leftLeg];
    this.hanging = [player.cape, player.elytra];
    this.hangingPos = this.hanging.map(() => new Vector3());
    this.hangingQuat = this.hanging.map(() => new Quaternion());
  }

  /** Whether a pose is on the player (until {@link rest}). */
  get posing(): boolean {
    return this.active;
  }

  /** Lays `parts` (PARTS × STRIDE, Java model space: pixels and radians) on the player. */
  pose(parts: Float64Array): void {
    if (!this.active) {
      // The cape's and elytra's own pose, kept to hang them from the turned body and to give back after.
      this.hanging.forEach((o, i) => {
        this.hangingPos[i].copy(o.position);
        this.hangingQuat[i].copy(o.quaternion);
      });
      this.active = true;
    }
    for (let p = 0; p < PARTS; p++) {
      const o = p * STRIDE;
      const g = this.groups[p];
      this.euler.set(parts[o + 3], -parts[o + 4], -parts[o + 5], "ZYX");
      g.rotation.copy(this.euler);
      // The group's offset from the game's pivot, turned with it, from the pivot's new place.
      this.v.set(SKIN_REST[p][0] - MODEL_PIVOTS[p][0], SKIN_REST[p][1] + MODEL_PIVOTS[p][1], SKIN_REST[p][2] + MODEL_PIVOTS[p][2]).applyEuler(this.euler);
      g.position.set(parts[o] + this.v.x, -parts[o + 1] + this.v.y, -parts[o + 2] + this.v.z);
    }
    // The cape and elytra: the body's move from its standing pose, in the player's space (the skin sits SKIN_Y up).
    const b = BODY * STRIDE;
    this.euler.set(parts[b + 3], -parts[b + 4], -parts[b + 5], "ZYX");
    this.quat.setFromEuler(this.euler);
    this.hanging.forEach((o, i) => {
      // Relative to the body's pivot (skin space origin + the pivot), turned, then back at the pivot's new place.
      this.v.set(this.hangingPos[i].x - MODEL_PIVOTS[BODY][0], this.hangingPos[i].y - SKIN_Y + MODEL_PIVOTS[BODY][1], this.hangingPos[i].z + MODEL_PIVOTS[BODY][2]).applyQuaternion(this.quat);
      o.position.set(parts[b] + this.v.x, SKIN_Y - parts[b + 1] + this.v.y, -parts[b + 2] + this.v.z);
      o.quaternion.multiplyQuaternions(this.quat, this.hangingQuat[i]);
    });
  }

  /** Back to the standing pose (and the cape's own). */
  rest(): void {
    if (!this.active) return;
    this.active = false;
    this.player.skin.resetJoints();
    this.hanging.forEach((o, i) => {
      o.position.copy(this.hangingPos[i]);
      o.quaternion.copy(this.hangingQuat[i]);
    });
  }
}
